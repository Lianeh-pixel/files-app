package app.schiefer.files.data

import android.content.Context
import app.schiefer.files.sync.Abgleich
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Datei-Aktionen über Handy und HiDrive hinweg. */
class Aktionen(private val ctx: Context) {
    private val sp = Speicher.von(ctx)
    private val h: HiDrive? get() = sp.hidrive.value
    private fun hd(): HiDrive = h ?: error("Nicht bei HiDrive angemeldet")

    private var abgleichNoetig = false
    private fun merke(e: Eintrag) {
        if (e.quelle == Quelle.HANDY && Abgleich.betrifft(ctx, e.pfad)) abgleichNoetig = true
        if (e.quelle == Quelle.HIDRIVE && Abgleich.lokalerPfad(ctx, e.pfad) != null) abgleichNoetig = true
    }
    private fun merkeZiel(quelle: Quelle, pfad: String) = merke(Eintrag("", pfad, quelle, true))
    private fun fertig() { if (abgleichNoetig) { abgleichNoetig = false; Abgleich.jetzt(ctx) } }

    suspend fun liste(quelle: Quelle, pfad: String): List<Eintrag> = withContext(Dispatchers.IO) {
        when (quelle) {
            Quelle.HANDY -> Handy.liste(pfad)
            Quelle.HIDRIVE -> hd().liste(pfad)
        }
    }

    suspend fun loeschen(liste: List<Eintrag>): List<Geloescht> = withContext(Dispatchers.IO) {
        val korb = Papierkorb.von(ctx)
        val r = liste.map { merke(it); korb.hinein(it, h) }
        fertig(); r
    }

    suspend fun zurueckholen(liste: List<Geloescht>) = withContext(Dispatchers.IO) {
        val korb = Papierkorb.von(ctx)
        liste.forEach { korb.zurueck(it, h); merke(Eintrag(it.name, it.original, it.quelle, it.ordner)) }
        fertig()
    }

    suspend fun umbenennen(e: Eintrag, neu: String) = withContext(Dispatchers.IO) {
        require(neu.isNotBlank() && !neu.contains('/')) { "Ungültiger Name" }
        merke(e)
        when (e.quelle) {
            Quelle.HANDY -> {
                val ziel = File(File(e.pfad).parentFile, neu)
                require(!ziel.exists()) { "Es gibt schon eine Datei mit diesem Namen." }
                check(File(e.pfad).renameTo(ziel)) { "Umbenennen hat nicht geklappt." }
                Handy.melden(ctx, e.pfad, ziel.absolutePath)
            }
            Quelle.HIDRIVE -> hd().verschieben(e.pfad, e.pfad.substringBeforeLast('/') + "/" + neu, e.ordner)
        }
        fertig()
    }

    suspend fun ordnerAnlegen(quelle: Quelle, eltern: String, name: String) = withContext(Dispatchers.IO) {
        require(name.isNotBlank() && !name.contains('/')) { "Ungültiger Name" }
        merkeZiel(quelle, eltern)
        when (quelle) {
            Quelle.HANDY -> check(File(eltern, name).mkdirs()) { "Ordner konnte nicht angelegt werden." }
            Quelle.HIDRIVE -> hd().ordnerAnlegen(eltern.trimEnd('/') + "/" + name)
        }
        fertig()
    }

    /** Kopiert oder verschiebt Einträge in einen Zielordner. */
    suspend fun uebertragen(liste: List<Eintrag>, zielQuelle: Quelle, zielOrdner: String, verschieben: Boolean,
                            fortschritt: (Float) -> Unit = {}) =
        withContext(Dispatchers.IO) {
            merkeZiel(zielQuelle, zielOrdner)
            gesamt = liste.sumOf { if (it.quelle == Quelle.HANDY) Handy.groesseRekursiv(File(it.pfad)) else it.groesse }
            erledigt = 0; melder = fortschritt
            for (e in liste) {
                merke(e)
                val zielPfad = freierZielPfad(zielQuelle, zielOrdner, e.name)
                if (e.quelle == zielQuelle && zielPfad.startsWith(e.pfad.trimEnd('/') + "/"))
                    error("Ein Ordner kann nicht in sich selbst kopiert werden.")
                when {
                    e.quelle == Quelle.HANDY && zielQuelle == Quelle.HANDY -> {
                        val q = File(e.pfad); val z = File(zielPfad)
                        if (verschieben && q.renameTo(z)) { /* schnell verschoben */ }
                        else {
                            q.copyRecursively(z, overwrite = false)
                            if (verschieben) q.deleteRecursively()
                        }
                        Handy.melden(ctx, e.pfad, zielPfad)
                    }
                    e.quelle == Quelle.HIDRIVE && zielQuelle == Quelle.HIDRIVE ->
                        if (verschieben) hd().verschieben(e.pfad, zielPfad, e.ordner)
                        else hd().kopieren(e.pfad, zielPfad, e.ordner)
                    e.quelle == Quelle.HANDY -> {
                        hochladenRekursiv(File(e.pfad), zielPfad)
                        if (verschieben) { File(e.pfad).deleteRecursively(); Handy.melden(ctx, e.pfad) }
                    }
                    else -> {
                        herunterladenRekursiv(e, File(zielPfad))
                        if (verschieben) hd().loeschen(e.pfad, e.ordner)
                    }
                }
            }
            fertig()
        }

    private fun freierZielPfad(q: Quelle, ordner: String, name: String): String {
        val basis = ordner.trimEnd('/')
        return when (q) {
            Quelle.HANDY -> {
                val f = File(basis, name)
                if (f.exists()) freierName(f).absolutePath else f.absolutePath
            }
            Quelle.HIDRIVE -> {
                val vorhanden = runCatching { hd().liste(basis.ifEmpty { "/" }).map { it.name }.toSet() }.getOrDefault(emptySet())
                if (name !in vorhanden) return "$basis/$name"
                val stamm = name.substringBeforeLast('.', name)
                val endung = if (name.contains('.')) "." + name.substringAfterLast('.') else ""
                var i = 2
                while ("$stamm ($i)$endung" in vorhanden) i++
                "$basis/$stamm ($i)$endung"
            }
        }
    }

    private var gesamt = 0L
    private var erledigt = 0L
    private var melder: (Float) -> Unit = {}
    private fun teil(a: Long) { if (gesamt > 0) melder(((erledigt + a).toFloat() / gesamt).coerceIn(0f, 1f)) }

    private fun hochladenRekursiv(f: File, ziel: String) {
        if (f.isDirectory) {
            hd().ordnerAnlegen(ziel)
            f.listFiles()?.forEach { hochladenRekursiv(it, "$ziel/${it.name}") }
        } else {
            hd().hochladen(f, ziel) { a, _ -> teil(a) }
            erledigt += f.length()
        }
    }

    private fun herunterladenRekursiv(e: Eintrag, ziel: File) {
        if (e.ordner) {
            ziel.mkdirs()
            hd().liste(e.pfad).forEach { herunterladenRekursiv(it, File(ziel, it.name)) }
        } else {
            hd().herunterladen(e.pfad, ziel) { a, _ -> teil(a) }
            erledigt += e.groesse
            if (e.geaendert > 0) ziel.setLastModified(e.geaendert)
            Handy.melden(ctx, ziel.absolutePath)
        }
    }

    /**
     * Liefert eine Datei auf dem Handy, die man öffnen oder teilen kann.
     * HiDrive-Dateien aus abgeglichenen Ordnern liegen schon auf dem Handy,
     * andere werden in den Zwischenspeicher geladen.
     */
    suspend fun lokaleDatei(e: Eintrag, fortschritt: (Float) -> Unit = {}): File = withContext(Dispatchers.IO) {
        when (e.quelle) {
            Quelle.HANDY -> File(e.pfad)
            Quelle.HIDRIVE -> {
                Abgleich.lokalerPfad(ctx, e.pfad)?.takeIf { it.isFile && it.length() == e.groesse }?.let { return@withContext it }
                val ziel = File(File(ctx.cacheDir, "offen/" + e.pfad.hashCode().toUInt().toString(16)), e.name)
                if (!(ziel.isFile && ziel.length() == e.groesse && ziel.lastModified() == e.geaendert)) {
                    hd().herunterladen(e.pfad, ziel) { a, g -> if (g > 0) fortschritt(a.toFloat() / g) }
                    if (e.geaendert > 0) ziel.setLastModified(e.geaendert)
                }
                ziel
            }
        }
    }
}
