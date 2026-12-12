package app.schiefer.files.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class Geloescht(
    val id: String,
    val name: String,
    val quelle: Quelle,
    val original: String,
    val ablage: String,
    val zeit: Long,
    val ordner: Boolean,
    val groesse: Long,
)

/**
 * Papierkorb: Gelöschtes bleibt 30 Tage erhalten.
 * Handy-Dateien liegen in /.files-papierkorb, HiDrive-Dateien im versteckten
 * HiDrive-Ordner /.files-papierkorb. Beides ist in der App unsichtbar.
 */
class Papierkorb private constructor(private val ctx: Context) {

    private val index = File(ctx.filesDir, "papierkorb.json")
    private val handyOrdner get() = File(Handy.wurzel, ".files-papierkorb")
    private val sperre = Any()

    companion object {
        const val TAGE = 30
        const val HIDRIVE_ORDNER = "/.files-papierkorb"
        @Volatile private var instanz: Papierkorb? = null
        fun von(ctx: Context): Papierkorb = instanz ?: synchronized(this) {
            instanz ?: Papierkorb(ctx.applicationContext).also { instanz = it }
        }
    }

    fun alle(): List<Geloescht> = synchronized(sperre) {
        if (!index.exists()) return emptyList()
        val a = runCatching { JSONArray(index.readText()) }.getOrElse { JSONArray() }
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            Geloescht(o.getString("id"), o.getString("name"), Quelle.valueOf(o.getString("quelle")),
                o.getString("original"), o.getString("ablage"), o.getLong("zeit"),
                o.optBoolean("ordner"), o.optLong("groesse"))
        }.sortedByDescending { it.zeit }
    }

    private fun speichern(l: List<Geloescht>) = synchronized(sperre) {
        val a = JSONArray()
        l.forEach {
            a.put(JSONObject().put("id", it.id).put("name", it.name).put("quelle", it.quelle.name)
                .put("original", it.original).put("ablage", it.ablage).put("zeit", it.zeit)
                .put("ordner", it.ordner).put("groesse", it.groesse))
        }
        index.writeText(a.toString())
    }

    /** Verschiebt einen Eintrag in den Papierkorb. */
    fun hinein(e: Eintrag, hidrive: HiDrive?): Geloescht {
        val id = UUID.randomUUID().toString().take(12)
        val ablage: String
        var groesse = e.groesse
        when (e.quelle) {
            Quelle.HANDY -> {
                val quelle = File(e.pfad)
                groesse = Handy.groesseRekursiv(quelle)
                val ziel = File(File(handyOrdner, id), e.name)
                ziel.parentFile!!.mkdirs()
                if (!quelle.renameTo(ziel)) {
                    quelle.copyRecursively(ziel, overwrite = true)
                    quelle.deleteRecursively()
                }
                runCatching { File(handyOrdner, ".nomedia").createNewFile() }
                Handy.melden(ctx, e.pfad, ziel.absolutePath)
                ablage = ziel.absolutePath
            }
            Quelle.HIDRIVE -> {
                val h = hidrive ?: error("Nicht bei HiDrive angemeldet")
                h.ordnerKette("$HIDRIVE_ORDNER/$id")
                ablage = "$HIDRIVE_ORDNER/$id/${e.name}"
                h.verschieben(e.pfad, ablage, e.ordner)
            }
        }
        val g = Geloescht(id, e.name, e.quelle, e.pfad, ablage, System.currentTimeMillis(), e.ordner, groesse)
        speichern(alle() + g)
        return g
    }

    /** Holt einen Eintrag an seinen alten Ort zurück. */
    fun zurueck(g: Geloescht, hidrive: HiDrive?) {
        when (g.quelle) {
            Quelle.HANDY -> {
                var ziel = File(g.original)
                if (ziel.exists()) ziel = freierName(ziel)
                ziel.parentFile?.mkdirs()
                val q = File(g.ablage)
                if (!q.renameTo(ziel)) { q.copyRecursively(ziel, true); q.deleteRecursively() }
                File(handyOrdner, g.id).deleteRecursively()
                Handy.melden(ctx, ziel.absolutePath)
            }
            Quelle.HIDRIVE -> {
                val h = hidrive ?: error("Nicht bei HiDrive angemeldet")
                h.ordnerKette(g.original.substringBeforeLast('/'))
                h.verschieben(g.ablage, g.original, g.ordner)
                h.loeschen("$HIDRIVE_ORDNER/${g.id}", true)
            }
        }
        speichern(alle().filter { it.id != g.id })
    }

    fun endgueltig(g: Geloescht, hidrive: HiDrive?) {
        when (g.quelle) {
            Quelle.HANDY -> File(handyOrdner, g.id).deleteRecursively()
            Quelle.HIDRIVE -> hidrive?.loeschen("$HIDRIVE_ORDNER/${g.id}", true)
        }
        speichern(alle().filter { it.id != g.id })
    }

    /** Löscht alles, was älter als 30 Tage ist. */
    fun aufraeumen(hidrive: HiDrive?) {
        val grenze = System.currentTimeMillis() - TAGE * 24L * 3600 * 1000
        alle().filter { it.zeit < grenze }.forEach {
            runCatching { endgueltig(it, hidrive) }
        }
    }

    fun leeren(hidrive: HiDrive?) = alle().forEach { runCatching { endgueltig(it, hidrive) } }
}

fun freierName(f: File): File {
    val basis = f.nameWithoutExtension
    val endung = if (f.extension.isEmpty()) "" else ".${f.extension}"
    var i = 2
    while (true) {
        val n = File(f.parentFile, "$basis ($i)$endung")
        if (!n.exists()) return n
        i++
    }
}
