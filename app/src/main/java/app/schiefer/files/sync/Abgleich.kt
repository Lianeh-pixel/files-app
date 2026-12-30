package app.schiefer.files.sync

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.schiefer.files.data.Ausblenden
import app.schiefer.files.data.Eintrag
import app.schiefer.files.data.Format
import app.schiefer.files.data.Handy
import app.schiefer.files.data.HiDrive
import app.schiefer.files.data.Papierkorb
import app.schiefer.files.data.Speicher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/** Gemerkter Zustand einer Datei beim letzten Abgleich. */
private data class Stand(val ordner: Boolean, val lm: Long, val ls: Long, val rk: String)

/**
 * Gleicht ausgewählte HiDrive-Ordner mit einer Kopie auf dem Handy ab
 * (Handy: /HiDrive/<Ordner>). Bei Konflikten bleiben beide Fassungen erhalten.
 */
object Abgleich {
    private val sperre = Mutex()
    private val _laeuft = MutableStateFlow(false)
    val laeuft: StateFlow<Boolean> = _laeuft

    fun spiegel(name: String) = File(Handy.hidriveSpiegel, name)

    /** Lokaler Pfad zu einem HiDrive-Pfad, falls der Ordner abgeglichen wird. */
    fun lokalerPfad(ctx: Context, hidrivePfad: String): File? {
        val oben = hidrivePfad.trimStart('/').substringBefore('/')
        if (oben.isEmpty() || oben !in Speicher.von(ctx).abgleichOrdner) return null
        return File(Handy.hidriveSpiegel, hidrivePfad.trimStart('/'))
    }

    /** true, wenn eine Handy-Datei in einem abgeglichenen Ordner liegt. */
    fun betrifft(ctx: Context, pfad: String): Boolean {
        val basis = Handy.hidriveSpiegel.absolutePath + "/"
        if (!pfad.startsWith(basis)) return false
        return pfad.removePrefix(basis).substringBefore('/') in Speicher.von(ctx).abgleichOrdner
    }

    suspend fun alle(ctx: Context) = withContext(Dispatchers.IO) {
        val sp = Speicher.von(ctx)
        val h = sp.hidrive.value ?: return@withContext
        sperre.withLock {
            _laeuft.value = true
            try {
                val fehler = ArrayList<String>()
                for (name in sp.abgleichOrdner) {
                    try { ordner(ctx, h, name) } catch (e: Exception) {
                        fehler += "$name: ${e.message ?: e.javaClass.simpleName}"
                    }
                }
                Papierkorb.von(ctx).aufraeumen(h)
                sp.letzterAbgleich = System.currentTimeMillis()
                sp.status(if (fehler.isEmpty()) "" else fehler.joinToString("\n"))
            } finally {
                _laeuft.value = false
            }
        }
    }

    private fun standDatei(ctx: Context, name: String) =
        File(File(ctx.filesDir, "abgleich").apply { mkdirs() }, name.replace('/', '_') + ".json")

    private fun ladeStand(f: File): MutableMap<String, Stand> {
        val m = HashMap<String, Stand>()
        if (!f.exists()) return m
        val o = runCatching { JSONObject(f.readText()) }.getOrNull() ?: return m
        for (k in o.keys()) {
            val s = o.getJSONObject(k)
            m[k] = Stand(s.optBoolean("o"), s.optLong("lm"), s.optLong("ls"), s.optString("rk"))
        }
        return m
    }

    private fun speichereStand(f: File, m: Map<String, Stand>) {
        val o = JSONObject()
        m.forEach { (k, s) -> o.put(k, JSONObject().put("o", s.ordner).put("lm", s.lm).put("ls", s.ls).put("rk", s.rk)) }
        f.writeText(o.toString())
    }

    fun vergessen(ctx: Context, name: String) { standDatei(ctx, name).delete() }

    private fun lokalAlle(wurzel: File): Map<String, File> {
        val m = HashMap<String, File>()
        fun lauf(d: File) {
            for (f in d.listFiles() ?: return) {
                if (Ausblenden.name(f.name)) continue
                m[f.absolutePath.removePrefix(wurzel.absolutePath)] = f
                if (f.isDirectory) lauf(f)
            }
        }
        lauf(wurzel)
        return m
    }

    private fun konfliktName(f: File): File {
        val zeit = SimpleDateFormat("dd.MM.yyyy HH-mm", Locale.GERMANY).format(Date())
        val endung = if (f.extension.isEmpty()) "" else ".${f.extension}"
        return File(f.parentFile, "${f.nameWithoutExtension} (Konflikt $zeit)$endung")
    }

    private fun oben(pfad: String) = pfad.trimStart('/').substringBefore('/')

    /** Gemerkter Stand einer einzelnen Datei (HiDrive-Pfad). */
    private fun standVon(ctx: Context, pfad: String): Stand? =
        ladeStand(standDatei(ctx, oben(pfad)))[pfad.removePrefix("/" + oben(pfad))]

    /**
     * true, wenn die Handy-Kopie die richtige Fassung zum Lesen ist: Sie enthält noch nicht
     * hochgeladene Änderungen oder entspricht dem, was gerade auf HiDrive liegt.
     */
    fun kopieAktuell(ctx: Context, e: Eintrag, kopie: File): Boolean {
        if (!kopie.isFile) return false
        if (e.kennung.isEmpty()) return true
        val s = standVon(ctx, e.pfad) ?: return kopie.length() == e.groesse
        return s.lm != kopie.lastModified() || s.ls != kopie.length() || s.rk == e.kennung
    }

    /**
     * Lädt eine gerade gespeicherte Datei sofort hoch, ohne auf den Abgleich aller Ordner zu warten.
     * gelesen = Kennung der HiDrive-Fassung, die die andere App geöffnet hatte.
     * false: Auf HiDrive liegt etwas anderes als erwartet, dann entscheidet der normale Abgleich.
     */
    suspend fun einzeln(ctx: Context, pfad: String, gelesen: String?): Boolean = withContext(Dispatchers.IO) {
        val h = Speicher.von(ctx).hidrive.value ?: return@withContext false
        sperre.withLock {
            val l = lokalerPfad(ctx, pfad)?.takeIf { it.isFile } ?: return@withLock false
            val standF = standDatei(ctx, oben(pfad))
            val rel = pfad.removePrefix("/" + oben(pfad))
            val s = ladeStand(standF)[rel]
            val lm = l.lastModified(); val ls = l.length()
            if (s != null && s.lm == lm && s.ls == ls) return@withLock true
            fun fern() = h.liste(pfad.substringBeforeLast('/')).firstOrNull { it.pfad == pfad }
            val r = fern()
            val erwartet = if (r == null) s == null
                else r.groesse == 0L || r.kennung == s?.rk || r.kennung == gelesen
            if (!erwartet) return@withLock false
            h.hochladen(l, pfad)
            val kennung = runCatching { fern()?.kennung }.getOrNull() ?: ""
            val stand = ladeStand(standF)
            stand[rel] = Stand(false, lm, ls, kennung)
            speichereStand(standF, stand)
            l.lastModified() == lm && l.length() == ls
        }
    }

    private fun ordner(ctx: Context, h: HiDrive, name: String) {
        val rWurzel = "/$name"
        val lWurzel = spiegel(name)
        val standF = standDatei(ctx, name)
        var stand = ladeStand(standF)
        val warDa = lWurzel.exists()
        lWurzel.mkdirs()
        Handy.spiegelVerstecken(ctx)

        val remote: Map<String, Eintrag> = h.alleUnter(rWurzel).associateBy { it.pfad.removePrefix(rWurzel) }
        val lokal = lokalAlle(lWurzel)

        // Schutz: Fehlt die Handy-Kopie ganz, nichts auf HiDrive löschen, sondern neu herunterladen.
        if ((!warDa || lokal.isEmpty()) && stand.size > 5) stand = HashMap()

        val korb = Papierkorb.von(ctx)
        val gemeldet = ArrayList<String>()
        val hochgeladen = HashSet<String>()
        val erledigtUnter = ArrayList<String>()
        fun unterErledigt(rel: String) = erledigtUnter.any { rel.startsWith("$it/") }

        val schluessel = (remote.keys + lokal.keys + stand.keys).toSortedSet(compareBy<String>({ it.count { c -> c == '/' } }, { it }))

        // 1. Ordner
        for (rel in schluessel) {
            if (unterErledigt(rel)) continue
            val r = remote[rel]; val l = lokal[rel]; val s = stand[rel]
            val istOrdner = (r?.ordner == true) || (l?.isDirectory == true) || (r == null && l == null && s?.ordner == true)
            if (!istOrdner) continue
            when {
                r?.ordner == true && l?.isDirectory == true -> stand[rel] = Stand(true, 0, 0, "")
                r?.ordner == true && l == null -> if (s != null) {
                    h.loeschen(rWurzel + rel, true); stand.remove(rel); erledigtUnter += rel
                } else { File(lWurzel, rel).mkdirs(); stand[rel] = Stand(true, 0, 0, "") }
                l?.isDirectory == true && r == null -> if (s != null) {
                    korb.hinein(Handy.eintrag(l), null); stand.remove(rel); erledigtUnter += rel
                } else { h.ordnerAnlegen(rWurzel + rel); stand[rel] = Stand(true, 0, 0, "") }
                else -> stand.remove(rel)
            }
        }
        stand.keys.removeAll { k -> erledigtUnter.any { k.startsWith("$it/") } }

        // 2. Dateien
        for (rel in schluessel) {
            if (unterErledigt(rel)) continue
            val r = remote[rel]?.takeIf { !it.ordner }
            val l = lokal[rel]?.takeIf { it.isFile }
            val s = stand[rel]?.takeIf { !it.ordner }
            if (remote[rel]?.ordner == true || lokal[rel]?.isDirectory == true) continue
            val ziel = File(lWurzel, rel)
            fun runter() {
                h.herunterladen(rWurzel + rel, ziel)
                if (r!!.geaendert > 0) ziel.setLastModified(r.geaendert)
                stand[rel] = Stand(false, ziel.lastModified(), ziel.length(), r.kennung)
                gemeldet += ziel.absolutePath
            }
            fun hoch(f: File, relPfad: String) {
                // Zustand VOR dem Hochladen merken: Speichert währenddessen eine App in die
                // Datei, gilt sie beim nächsten Abgleich weiter als geändert.
                val lm = f.lastModified(); val ls = f.length()
                h.hochladen(f, rWurzel + relPfad)
                stand[relPfad] = Stand(false, lm, ls, "")
                hochgeladen += relPfad
            }
            when {
                r != null && l != null -> {
                    if (s == null) {
                        if (r.groesse == l.length()) stand[rel] = Stand(false, l.lastModified(), l.length(), r.kennung)
                        else { val k = konfliktName(l); l.renameTo(k); hoch(k, k.absolutePath.removePrefix(lWurzel.absolutePath)); runter() }
                    } else {
                        val lNeu = l.lastModified() != s.lm || l.length() != s.ls
                        val rNeu = r.kennung != s.rk
                        when {
                            lNeu && rNeu -> { val k = konfliktName(l); l.renameTo(k); hoch(k, k.absolutePath.removePrefix(lWurzel.absolutePath)); runter() }
                            lNeu -> hoch(l, rel)
                            rNeu -> runter()
                        }
                    }
                }
                l != null -> if (s != null) { korb.hinein(Handy.eintrag(l), null); stand.remove(rel) } else hoch(l, rel)
                r != null -> if (s != null) { h.loeschen(rWurzel + rel, false); stand.remove(rel) } else runter()
                else -> stand.remove(rel)
            }
        }

        // 3. Kennungen frisch hochgeladener Dateien nachtragen
        if (hochgeladen.isNotEmpty()) {
            val neu = h.alleUnter(rWurzel).associateBy { it.pfad.removePrefix(rWurzel) }
            for (rel in hochgeladen) {
                val s = stand[rel] ?: continue
                neu[rel]?.let { stand[rel] = s.copy(rk = it.kennung) }
            }
        }
        speichereStand(standF, stand)
        if (gemeldet.isNotEmpty()) Handy.melden(ctx, *gemeldet.toTypedArray())
    }

    // --- Planung im Hintergrund ---

    private fun netz(ctx: Context) = Constraints.Builder().setRequiredNetworkType(
        if (Speicher.von(ctx).nurWlan.value) NetworkType.UNMETERED else NetworkType.CONNECTED).build()

    /** Regelmäßig alle 15 Minuten (kürzer erlaubt Android nicht). neu = Einstellungen haben sich geändert. */
    fun planen(ctx: Context, neu: Boolean = false) {
        val req = PeriodicWorkRequestBuilder<AbgleichArbeit>(15, TimeUnit.MINUTES).setConstraints(netz(ctx)).build()
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("abgleich",
            if (neu) ExistingPeriodicWorkPolicy.UPDATE else ExistingPeriodicWorkPolicy.KEEP, req)
        if (neu) WorkManager.getInstance(ctx).cancelUniqueWork("abgleich-jetzt")
    }

    /** Sofort abgleichen (z. B. nach einer Änderung in der App). */
    fun jetzt(ctx: Context) {
        if (Speicher.von(ctx).abgleichOrdner.isEmpty()) return
        val req = OneTimeWorkRequestBuilder<AbgleichArbeit>().setConstraints(netz(ctx)).build()
        WorkManager.getInstance(ctx).enqueueUniqueWork("abgleich-jetzt", ExistingWorkPolicy.APPEND_OR_REPLACE, req)
    }

    /** Abgleich in einer Minute, falls das sofortige Hochladen einer Datei nicht durchkommt. */
    fun bald(ctx: Context) {
        val req = OneTimeWorkRequestBuilder<AbgleichArbeit>().setConstraints(netz(ctx))
            .setInitialDelay(60, TimeUnit.SECONDS).build()
        WorkManager.getInstance(ctx).enqueueUniqueWork("abgleich-bald", ExistingWorkPolicy.REPLACE, req)
    }

    fun baldUnnoetig(ctx: Context) { WorkManager.getInstance(ctx).cancelUniqueWork("abgleich-bald") }

    fun statusText(ctx: Context): String {
        val sp = Speicher.von(ctx)
        if (_laeuft.value) return "Wird abgeglichen …"
        if (sp.abgleichStatus.value.isNotEmpty()) return "Problem beim Abgleich"
        val t = sp.letzterAbgleich
        if (t == 0L) return "Noch nicht abgeglichen"
        val min = (System.currentTimeMillis() - t) / 60000
        return when {
            min < 1 -> "Alles abgeglichen · gerade eben"
            min < 60 -> "Alles abgeglichen · vor $min Minuten"
            else -> "Alles abgeglichen · ${Format.zeit(t)}"
        }
    }
}

class AbgleichArbeit(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
    override suspend fun doWork(): Result {
        return try { Abgleich.alle(applicationContext); Result.success() } catch (_: Exception) { Result.retry() }
    }
}
