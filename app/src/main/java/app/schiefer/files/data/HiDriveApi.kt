package app.schiefer.files.data

import android.net.Uri
import app.schiefer.files.BuildConfig
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.Response
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Zugangsschlüssel der offiziellen HiDrive-Anmeldung (bleiben verschlüsselt im Speicher). */
data class HiDriveSchluessel(
    val zugang: String,
    val ablauf: Long,
    val erneuerung: String,
    val benutzer: String,
    val heim: String,
)

/**
 * Offizielle HiDrive-Schnittstelle (OAuth2). Funktioniert auch mit Zwei-Faktor-Schutz,
 * weil die Anmeldung auf Stratos eigener Seite passiert. Pfade sind relativ zum
 * eigenen Benutzerbereich (z. B. "/Dokumente/Brief.pdf").
 */
class HiDriveApi(
    private var schluessel: HiDriveSchluessel,
    private val gespeichert: (HiDriveSchluessel) -> Unit,
) : HiDrive {

    companion object {
        const val BASIS = "https://api.hidrive.strato.com/2.1"
        const val ANMELDEN = "https://my.hidrive.com/client/authorize"
        const val TOKEN = "https://my.hidrive.com/oauth2/token"
        val clientId: String get() = BuildConfig.HIDRIVE_CLIENT_ID
        val verfuegbar: Boolean get() = BuildConfig.HIDRIVE_CLIENT_ID.isNotBlank() && BuildConfig.HIDRIVE_CLIENT_SECRET.isNotBlank()

        private val netz = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS).readTimeout(120, TimeUnit.SECONDS).writeTimeout(120, TimeUnit.SECONDS).build()

        private fun tokenAnfrage(felder: Map<String, String>): JSONObject {
            val f = FormBody.Builder()
            f.add("client_id", BuildConfig.HIDRIVE_CLIENT_ID)
            f.add("client_secret", BuildConfig.HIDRIVE_CLIENT_SECRET)
            felder.forEach { (k, v) -> f.add(k, v) }
            netz.newCall(Request.Builder().url(TOKEN).post(f.build()).build()).execute().use { a ->
                val text = a.body?.string() ?: ""
                if (!a.isSuccessful) throw HiDriveFehler(a.code,
                    if (a.code in 400..401) "HiDrive-Anmeldung abgelaufen. Bitte in den Einstellungen neu bei HiDrive anmelden."
                    else "HiDrive-Anmeldung fehlgeschlagen (Fehler ${a.code}).")
                return JSONObject(text)
            }
        }

        /** Tauscht den Code von Stratos Anmeldeseite gegen Schlüssel und liest den Benutzerbereich. */
        fun mitCode(code: String): HiDriveSchluessel {
            val t = tokenAnfrage(mapOf("grant_type" to "authorization_code", "code" to code))
            val zugang = t.getString("access_token")
            val ablauf = System.currentTimeMillis() + t.optLong("expires_in", 3600) * 1000
            val r = Request.Builder().url("$BASIS/user/me?fields=account,alias,home")
                .header("Authorization", "Bearer $zugang").build()
            val ich = netz.newCall(r).execute().use { a ->
                if (!a.isSuccessful) throw HiDriveFehler(a.code, "HiDrive-Benutzer konnte nicht gelesen werden (Fehler ${a.code}).")
                JSONObject(a.body?.string() ?: "{}")
            }
            val alias = ich.optString("alias").ifEmpty { ich.optString("account") }
            var heim = ich.optString("home")
            heim = if (heim.isNotEmpty()) "/" + heim.removePrefix("root").trim('/') else "/users/$alias"
            return HiDriveSchluessel(zugang, ablauf, t.getString("refresh_token"), alias, heim)
        }
    }

    override val benutzer: String get() = schluessel.benutzer

    private val sperre = Any()

    private fun erneuern() {
        val t = tokenAnfrage(mapOf("grant_type" to "refresh_token", "refresh_token" to schluessel.erneuerung))
        schluessel = schluessel.copy(
            zugang = t.getString("access_token"),
            ablauf = System.currentTimeMillis() + t.optLong("expires_in", 3600) * 1000,
            erneuerung = t.optString("refresh_token").ifEmpty { schluessel.erneuerung },
        )
        gespeichert(schluessel)
    }

    private fun zugang(erzwingen: Boolean = false): String = synchronized(sperre) {
        if (erzwingen || System.currentTimeMillis() > schluessel.ablauf - 60_000) erneuern()
        schluessel.zugang
    }

    private val client: OkHttpClient = netz.newBuilder()
        .addInterceptor { kette ->
            val anfrage = kette.request()
            var a = kette.proceed(anfrage.newBuilder().header("Authorization", "Bearer ${zugang()}").build())
            if (a.code == 401) {
                a.close()
                a = kette.proceed(anfrage.newBuilder().header("Authorization", "Bearer ${zugang(true)}").build())
            }
            a
        }.build()

    private fun voll(pfad: String): String {
        val rel = pfad.trim('/')
        return if (rel.isEmpty()) schluessel.heim else schluessel.heim.trimEnd('/') + "/" + rel
    }

    private fun adresse(weg: String, vararg q: Pair<String, String>): HttpUrl {
        val b = "$BASIS$weg".toHttpUrl().newBuilder()
        q.forEach { (k, v) -> b.addQueryParameter(k, v) }
        return b.build()
    }

    private fun fehler(a: Response): HiDriveFehler {
        val nachricht = runCatching { JSONObject(a.body?.string() ?: "").optString("msg") }.getOrDefault("")
        return HiDriveFehler(a.code, when (a.code) {
            401, 403 -> "HiDrive erlaubt diese Aktion nicht. Eventuell neu anmelden."
            404 -> "Auf HiDrive nicht gefunden."
            409 -> "Am Ziel gibt es schon einen Eintrag mit diesem Namen."
            413, 507 -> "Kein freier Speicherplatz mehr auf HiDrive."
            else -> "HiDrive meldet Fehler ${a.code}" + if (nachricht.isNotEmpty()) ": $nachricht" else "."
        })
    }

    private fun ausfuehren(r: Request, erlaubt: Set<Int> = emptySet()): Int =
        client.newCall(r).execute().use { a ->
            if (!a.isSuccessful && a.code !in erlaubt) throw fehler(a)
            a.code
        }

    override fun liste(pfad: String): List<Eintrag> {
        val basis = "/" + pfad.trim('/')
        val ergebnis = ArrayList<Eintrag>()
        var start = 0
        while (true) {
            val r = Request.Builder().url(adresse("/dir", "path" to voll(pfad), "members" to "all",
                "fields" to "nmembers,members.name,members.type,members.size,members.mtime,members.chash",
                "limit" to "$start,5000")).get().build()
            val json = client.newCall(r).execute().use { a ->
                if (!a.isSuccessful) throw fehler(a)
                JSONObject(a.body?.string() ?: "{}")
            }
            val m = json.optJSONArray("members")
            val n = m?.length() ?: 0
            for (i in 0 until n) {
                val o = m!!.getJSONObject(i)
                val name = Uri.decode(o.optString("name"))
                if (name.isEmpty() || Ausblenden.name(name)) continue
                val ordner = o.optString("type") == "dir"
                val groesse = if (ordner) 0L else o.optLong("size", 0).coerceAtLeast(0)
                val zeit = o.optLong("mtime", 0) * 1000
                val p = (if (basis == "/") "" else basis) + "/" + name
                ergebnis += Eintrag(name, p, Quelle.HIDRIVE, ordner, groesse, zeit,
                    kennung = o.optString("chash").ifEmpty { "$zeit-$groesse" })
            }
            if (n < 5000) break
            start += n
        }
        return ergebnis.sortedWith(compareBy<Eintrag>({ !it.ordner }, { it.name.lowercase() }))
    }

    override fun pruefen() { liste("/") }

    override fun herunterladen(pfad: String, ziel: File, fortschritt: (Long, Long) -> Unit) {
        ziel.parentFile?.mkdirs()
        val tmp = File(ziel.parentFile, ".${ziel.name}.laedt")
        client.newCall(Request.Builder().url(adresse("/file", "path" to voll(pfad))).get().build()).execute().use { a ->
            if (!a.isSuccessful) throw fehler(a)
            val body = a.body ?: throw IOException("Leere Antwort")
            val gesamt = body.contentLength()
            body.byteStream().use { ein ->
                tmp.outputStream().use { aus ->
                    val puffer = ByteArray(64 * 1024)
                    var summe = 0L
                    while (true) {
                        val n = ein.read(puffer)
                        if (n < 0) break
                        aus.write(puffer, 0, n); summe += n
                        fortschritt(summe, gesamt)
                    }
                }
            }
        }
        if (ziel.exists()) ziel.delete()
        if (!tmp.renameTo(ziel)) { tmp.copyTo(ziel, true); tmp.delete() }
    }

    override fun hochladen(datei: File, pfad: String, fortschritt: (Long, Long) -> Unit) {
        val v = voll(pfad)
        val dir = v.substringBeforeLast('/').ifEmpty { "/" }
        val name = v.substringAfterLast('/')
        val zeit = (datei.lastModified() / 1000).toString()
        val koerper = dateiKoerper(datei, fortschritt)
        // PUT überschreibt eine vorhandene Datei; gibt es sie noch nicht, legt POST sie an.
        val code = ausfuehren(Request.Builder().url(adresse("/file", "dir" to dir, "name" to name, "mtime" to zeit)).put(koerper).build(),
            erlaubt = setOf(404))
        if (code == 404) ausfuehren(Request.Builder().url(adresse("/file", "dir" to dir, "name" to name, "mtime" to zeit)).post(koerper).build())
    }

    override fun ordnerAnlegen(pfad: String) {
        ausfuehren(Request.Builder().url(adresse("/dir", "path" to voll(pfad))).post(FormBody.Builder().build()).build(), erlaubt = setOf(409))
    }

    override fun loeschen(pfad: String, ordner: Boolean) {
        val url = if (ordner) adresse("/dir", "path" to voll(pfad), "recursive" to "true") else adresse("/file", "path" to voll(pfad))
        ausfuehren(Request.Builder().url(url).delete().build(), erlaubt = setOf(404))
    }

    private fun bewegen(art: String, von: String, nach: String, ordner: Boolean, ueberschreiben: Boolean) {
        val q = mutableListOf("src" to voll(von), "dst" to voll(nach))
        if (ueberschreiben && !ordner) q += "on_exist" to "overwrite"
        if (art == "copy" && !ordner) q += "preserve_mtime" to "true"
        ausfuehren(Request.Builder().url(adresse(if (ordner) "/dir/$art" else "/file/$art", *q.toTypedArray()))
            .post(FormBody.Builder().build()).build())
    }

    override fun verschieben(von: String, nach: String, ordner: Boolean, ueberschreiben: Boolean) = bewegen("move", von, nach, ordner, ueberschreiben)
    override fun kopieren(von: String, nach: String, ordner: Boolean, ueberschreiben: Boolean) = bewegen("copy", von, nach, ordner, ueberschreiben)

    override fun vorschau(pfad: String, groesse: Int): Pair<String, Map<String, String>> {
        val token = runCatching { zugang() }.getOrDefault(schluessel.zugang)
        return adresse("/file/thumbnail", "path" to voll(pfad), "width" to "$groesse", "height" to "$groesse").toString() to
            mapOf("Authorization" to "Bearer $token")
    }
}
