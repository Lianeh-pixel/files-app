package app.schiefer.files.data

import android.util.Xml
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.IOException
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

class HiDriveFehler(val code: Int, nachricht: String) : IOException(nachricht)

/** Gemeinsame Schnittstelle für HiDrive (WebDAV mit Passwort oder offizielle Schnittstelle mit Anmeldung). */
interface HiDrive {
    val benutzer: String
    fun liste(pfad: String): List<Eintrag>
    fun pruefen()
    fun herunterladen(pfad: String, ziel: File, fortschritt: (Long, Long) -> Unit = { _, _ -> })
    fun hochladen(datei: File, pfad: String, fortschritt: (Long, Long) -> Unit = { _, _ -> })
    fun ordnerAnlegen(pfad: String)
    fun loeschen(pfad: String, ordner: Boolean)
    fun verschieben(von: String, nach: String, ordner: Boolean, ueberschreiben: Boolean = false)
    fun kopieren(von: String, nach: String, ordner: Boolean, ueberschreiben: Boolean = false)
    /** Adresse und Kopfzeilen für ein Vorschaubild. */
    fun vorschau(pfad: String, groesse: Int): Pair<String, Map<String, String>>

    /** Legt alle fehlenden Elternordner an. */
    fun ordnerKette(pfad: String) {
        val teile = pfad.split('/').filter { it.isNotEmpty() }
        var p = ""
        for (t in teile) { p += "/$t"; ordnerAnlegen(p) }
    }

    /** Alle Einträge unterhalb eines Ordners (rekursiv). */
    fun alleUnter(pfad: String): List<Eintrag> {
        val ergebnis = ArrayList<Eintrag>()
        val offen = ArrayDeque(listOf(pfad))
        while (offen.isNotEmpty()) {
            val p = offen.removeFirst()
            for (e in liste(p)) {
                ergebnis += e
                if (e.ordner) offen += e.pfad
            }
        }
        return ergebnis
    }
}

/**
 * HiDrive über WebDAV, nur der eigene Benutzerbereich (/users/<name>).
 * Pfade sind relativ zum Benutzerbereich und beginnen mit "/".
 */
class HiDriveWebDav(override val benutzer: String, passwort: String) : HiDrive {

    private val anmeldung = Credentials.basic(benutzer, passwort, Charsets.UTF_8)
    val kopfzeile: Pair<String, String> get() = "Authorization" to anmeldung

    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .addInterceptor { kette ->
            kette.proceed(kette.request().newBuilder().header("Authorization", anmeldung).build())
        }
        .build()

    private val basis: HttpUrl = "https://webdav.hidrive.strato.com/".toHttpUrl()
        .newBuilder().addPathSegment("users").addPathSegment(benutzer).build()

    fun url(pfad: String): HttpUrl {
        val b = basis.newBuilder()
        pfad.split('/').filter { it.isNotEmpty() }.forEach { b.addPathSegment(it) }
        return b.build()
    }

    private fun ordnerUrl(pfad: String): HttpUrl = url(pfad).newBuilder().addPathSegment("").build()

    private fun ausfuehren(r: Request, erlaubt: Set<Int> = emptySet()): Int {
        client.newCall(r).execute().use { a ->
            if (!a.isSuccessful && a.code !in erlaubt) throw fehler(a.code)
            return a.code
        }
    }

    private fun fehler(code: Int) = HiDriveFehler(code, when (code) {
        401 -> "HiDrive-Anmeldung fehlgeschlagen. Bitte Benutzername und Passwort prüfen. Mit Zwei-Faktor-Schutz: Passwort:Code eingeben (Code läuft nach ca. 1 Stunde Pause ab)."
        403 -> "HiDrive erlaubt diese Aktion nicht."
        404 -> "Auf HiDrive nicht gefunden."
        409 -> "Der Zielordner auf HiDrive fehlt."
        412 -> "Am Ziel gibt es schon eine Datei mit diesem Namen."
        507 -> "Kein freier Speicherplatz mehr auf HiDrive."
        else -> "HiDrive antwortet mit Fehler $code."
    })

    private val propfindKoerper = """<?xml version="1.0" encoding="utf-8"?>
<d:propfind xmlns:d="DAV:"><d:prop><d:resourcetype/><d:getcontentlength/><d:getlastmodified/><d:getetag/></d:prop></d:propfind>"""

    /** Inhalt eines Ordners (ohne versteckte Einträge). */
    override fun liste(pfad: String): List<Eintrag> {
        val r = Request.Builder().url(ordnerUrl(pfad))
            .method("PROPFIND", propfindKoerper.toRequestBody("application/xml; charset=utf-8".toMediaType()))
            .header("Depth", "1").build()
        val text = client.newCall(r).execute().use { a ->
            if (!a.isSuccessful) throw fehler(a.code)
            a.body?.string() ?: ""
        }
        val eigen = pfad.trimEnd('/')
        return auswerten(text)
            .filter { it.pfad.trimEnd('/') != eigen && it.pfad != "/" }
            .filter { !Ausblenden.name(it.name) }
            .sortedWith(compareBy<Eintrag>({ !it.ordner }, { it.name.lowercase() }))
    }

    /** Prüft die Anmeldung. */
    override fun pruefen() { liste("/") }

    private fun relativ(href: String): String {
        val teile = basis.resolve(href)?.pathSegments ?: return "/"
        val rest = teile.drop(2).filter { it.isNotEmpty() }
        return "/" + rest.joinToString("/")
    }

    private fun auswerten(xml: String): List<Eintrag> {
        val p = Xml.newPullParser()
        p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        p.setInput(xml.reader())
        val liste = ArrayList<Eintrag>()
        var href = ""; var ordner = false; var laenge = 0L; var datum = 0L; var etag = ""
        var feld = ""
        while (p.next() != XmlPullParser.END_DOCUMENT) {
            when (p.eventType) {
                XmlPullParser.START_TAG -> {
                    feld = p.name
                    when (p.name) {
                        "response" -> { href = ""; ordner = false; laenge = 0; datum = 0; etag = "" }
                        "collection" -> ordner = true
                    }
                }
                XmlPullParser.TEXT -> {
                    val t = p.text.trim()
                    if (t.isNotEmpty()) when (feld) {
                        "href" -> href += t
                        "getcontentlength" -> laenge = t.toLongOrNull() ?: 0
                        "getlastmodified" -> datum = try {
                            ZonedDateTime.parse(t, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()
                        } catch (_: Exception) { 0L }
                        "getetag" -> etag = t.trim('"')
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (p.name == "response" && href.isNotEmpty()) {
                        val rel = relativ(href)
                        val name = rel.substringAfterLast('/')
                        liste += Eintrag(name, rel, Quelle.HIDRIVE, ordner, laenge, datum,
                            kennung = etag.ifEmpty { "$datum-$laenge" })
                    }
                    feld = ""
                }
            }
        }
        return liste
    }

    override fun herunterladen(pfad: String, ziel: File, fortschritt: (Long, Long) -> Unit) {
        ziel.parentFile?.mkdirs()
        val tmp = File(ziel.parentFile, ".${ziel.name}.laedt")
        val r = Request.Builder().url(url(pfad)).get().build()
        client.newCall(r).execute().use { a ->
            if (!a.isSuccessful) throw fehler(a.code)
            val body = a.body ?: throw IOException("Leere Antwort")
            val gesamt = body.contentLength()
            body.byteStream().use { ein ->
                tmp.outputStream().use { aus ->
                    val puffer = ByteArray(64 * 1024)
                    var summe = 0L
                    while (true) {
                        val n = ein.read(puffer)
                        if (n < 0) break
                        aus.write(puffer, 0, n)
                        summe += n
                        fortschritt(summe, gesamt)
                    }
                }
            }
        }
        if (ziel.exists()) ziel.delete()
        if (!tmp.renameTo(ziel)) { tmp.copyTo(ziel, true); tmp.delete() }
    }

    override fun hochladen(datei: File, pfad: String, fortschritt: (Long, Long) -> Unit) {
        val r = Request.Builder().url(url(pfad))
            .put(dateiKoerper(datei, fortschritt)).build()
        ausfuehren(r)
    }

    override fun ordnerAnlegen(pfad: String) {
        val r = Request.Builder().url(ordnerUrl(pfad)).method("MKCOL", null).build()
        ausfuehren(r, erlaubt = setOf(405)) // 405 = existiert schon
    }

    override fun loeschen(pfad: String, ordner: Boolean) {
        val r = Request.Builder().url(if (ordner) ordnerUrl(pfad) else url(pfad)).delete().build()
        ausfuehren(r, erlaubt = setOf(404))
    }

    override fun verschieben(von: String, nach: String, ordner: Boolean, ueberschreiben: Boolean) =
        kopierenOderVerschieben("MOVE", von, nach, ordner, ueberschreiben)

    override fun kopieren(von: String, nach: String, ordner: Boolean, ueberschreiben: Boolean) =
        kopierenOderVerschieben("COPY", von, nach, ordner, ueberschreiben)

    private fun kopierenOderVerschieben(methode: String, von: String, nach: String, ordner: Boolean, ueberschreiben: Boolean) {
        val ziel = if (ordner) ordnerUrl(nach) else url(nach)
        val r = Request.Builder().url(if (ordner) ordnerUrl(von) else url(von)).method(methode, null)
            .header("Destination", ziel.toString())
            .header("Overwrite", if (ueberschreiben) "T" else "F")
            .header("Depth", "infinity")
            .build()
        ausfuehren(r)
    }

    override fun vorschau(pfad: String, groesse: Int): Pair<String, Map<String, String>> =
        url(pfad).toString() to mapOf(kopfzeile)
}

/** Datei als Anfrage-Körper, der beim Senden den Fortschritt meldet (gesendet, gesamt). */
fun dateiKoerper(datei: File, fortschritt: (Long, Long) -> Unit): okhttp3.RequestBody = object : okhttp3.RequestBody() {
    override fun contentType() = "application/octet-stream".toMediaType()
    override fun contentLength() = datei.length()
    override fun writeTo(sink: okio.BufferedSink) {
        val gesamt = datei.length()
        datei.inputStream().use { ein ->
            val puffer = ByteArray(64 * 1024)
            var summe = 0L
            while (true) {
                val n = ein.read(puffer)
                if (n < 0) break
                sink.write(puffer, 0, n); summe += n
                fortschritt(summe, gesamt)
            }
        }
    }
}
