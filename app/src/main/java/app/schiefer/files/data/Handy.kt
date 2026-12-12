package app.schiefer.files.data

import android.content.Context
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import java.io.File

enum class Kategorie(val titel: String) {
    DOKUMENTE("Dokumente"), BILDER("Bilder"), VIDEOS("Videos"), SCREENSHOTS("Screenshots"), MUSIK("Musik")
}

/** Zugriff auf den internen Speicher des Handys. */
object Handy {
    val wurzel: File get() = Environment.getExternalStorageDirectory()
    val dokumente: File get() = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)
    val downloads: File get() = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
    /** Hier liegen die abgeglichenen HiDrive-Ordner auf dem Handy. */
    val hidriveSpiegel: File get() = File(wurzel, "HiDrive")

    /**
     * Legt im HiDrive-Spiegel eine ".nomedia"-Datei an. Dann zeigen Android-Auswahl,
     * Galerie & Co. unter Bilder/Videos/Audio/Dokumente nur noch Handy-Dateien.
     */
    fun spiegelVerstecken(ctx: Context) {
        runCatching {
            if (!zugriffErlaubt() || !hidriveSpiegel.isDirectory) return
            val n = File(hidriveSpiegel, ".nomedia")
            if (n.exists()) return
            n.createNewFile()
            android.media.MediaScannerConnection.scanFile(ctx, arrayOf(n.absolutePath, hidriveSpiegel.absolutePath), null, null)
        }
    }

    /** Der Papierkorb soll in Galerie und anderen Apps nicht auftauchen. */
    fun papierkorbVerstecken(ctx: Context) {
        runCatching {
            val korb = File(wurzel, ".files-papierkorb")
            if (!zugriffErlaubt() || !korb.isDirectory) return
            val n = File(korb, ".nomedia")
            if (!n.exists()) n.createNewFile()
            android.media.MediaScannerConnection.scanFile(ctx, arrayOf(n.absolutePath, korb.absolutePath), null, null)
        }
    }

    fun zugriffErlaubt(): Boolean = Environment.isExternalStorageManager()

    fun eintrag(f: File) = Eintrag(
        name = f.name, pfad = f.absolutePath, quelle = Quelle.HANDY, ordner = f.isDirectory,
        groesse = if (f.isDirectory) 0 else f.length(), geaendert = f.lastModified(),
    )

    fun liste(pfad: String): List<Eintrag> {
        val d = File(pfad)
        return (d.listFiles() ?: emptyArray())
            .filter { !Ausblenden.name(it.name) }
            .map { eintrag(it) }
            .sortedWith(compareBy<Eintrag>({ !it.ordner }, { it.name.lowercase() }))
    }

    fun freierSpeicher(): Long = StatFs(wurzel.path).availableBytes
    fun gesamtSpeicher(): Long = StatFs(wurzel.path).totalBytes

    fun anzahlDateien(d: File): Int = (d.listFiles() ?: emptyArray()).count { !Ausblenden.name(it.name) }

    /** Nur interner Speicher, ohne die HiDrive-Kopien (Ordner „HiDrive“). */
    fun nurIntern(pfad: String): Boolean =
        pfad.startsWith(wurzel.absolutePath + "/") && !pfad.startsWith(hidriveSpiegel.absolutePath + "/")

    private fun mediaAbfrage(ctx: Context, auswahl: String, args: Array<String>?, sortierung: String = "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC", grenze: Int = 2000, intern: Boolean = true, whatsapp: Boolean = false): List<Eintrag> {
        val uri = MediaStore.Files.getContentUri("external")
        val spalten = arrayOf(
            MediaStore.Files.FileColumns.DATA,
            MediaStore.Files.FileColumns.SIZE,
            MediaStore.Files.FileColumns.DATE_MODIFIED,
        )
        val liste = ArrayList<Eintrag>()
        ctx.contentResolver.query(uri, spalten, auswahl, args, sortierung)?.use { c ->
            while (c.moveToNext() && liste.size < grenze) {
                val pfad = c.getString(0) ?: continue
                // WhatsApp-Medien liegen im sonst ausgeblendeten Ordner "Android".
                val wa = whatsapp && whatsappPfad(pfad)
                if ((!wa && Ausblenden.pfad(pfad)) || (intern && !nurIntern(pfad))) continue
                val f = File(pfad)
                if (!f.isFile) continue
                liste += Eintrag(f.name, pfad, Quelle.HANDY, false, c.getLong(1), c.getLong(2) * 1000)
            }
        }
        return liste
    }

    private fun whatsappPfad(pfad: String): Boolean {
        val basis = wurzel.absolutePath + "/Android/media/"
        if (!pfad.startsWith(basis)) return false
        val rest = pfad.removePrefix(basis)
        return rest.startsWith("com.whatsapp") && !Ausblenden.pfad(rest)
    }

    private val dokumentEndungen = listOf("pdf", "doc", "docx", "odt", "rtf", "txt", "md", "xls", "xlsx", "ods", "csv", "ppt", "pptx", "odp")

    fun kategorie(ctx: Context, k: Kategorie): List<Eintrag> = when (k) {
        Kategorie.BILDER -> mediaAbfrage(ctx, "${MediaStore.Files.FileColumns.MEDIA_TYPE}=?", arrayOf("${MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE}"), whatsapp = true)
        Kategorie.VIDEOS -> mediaAbfrage(ctx, "${MediaStore.Files.FileColumns.MEDIA_TYPE}=?", arrayOf("${MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO}"), whatsapp = true)
        Kategorie.SCREENSHOTS -> mediaAbfrage(ctx,
            "${MediaStore.Files.FileColumns.MEDIA_TYPE}=? AND ${MediaStore.Files.FileColumns.RELATIVE_PATH} LIKE ?",
            arrayOf("${MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE}", "%Screenshots%"))
        Kategorie.MUSIK -> musik(ctx)
        Kategorie.DOKUMENTE -> {
            val sel = dokumentEndungen.joinToString(" OR ") { "${MediaStore.Files.FileColumns.DATA} LIKE ?" }
            mediaAbfrage(ctx, sel, dokumentEndungen.map { "%.$it" }.toTypedArray())
        }
    }

    /** Nur echte Musik: keine Alarme, Klingeltöne, Benachrichtigungstöne. */
    fun musik(ctx: Context): List<Eintrag> {
        val liste = ArrayList<Eintrag>()
        val spalten = arrayOf(MediaStore.Audio.Media.DATA, MediaStore.Audio.Media.SIZE, MediaStore.Audio.Media.DATE_MODIFIED)
        val sel = "${MediaStore.Audio.Media.IS_MUSIC}=1 AND ${MediaStore.Audio.Media.IS_ALARM}=0 AND " +
            "${MediaStore.Audio.Media.IS_RINGTONE}=0 AND ${MediaStore.Audio.Media.IS_NOTIFICATION}=0"
        ctx.contentResolver.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, spalten, sel, null,
            "${MediaStore.Audio.Media.DATE_MODIFIED} DESC")?.use { c ->
            while (c.moveToNext()) {
                val pfad = c.getString(0) ?: continue
                if (Ausblenden.pfad(pfad) || !nurIntern(pfad)) continue
                val f = File(pfad)
                if (!f.isFile) continue
                liste += Eintrag(f.name, pfad, Quelle.HANDY, false, c.getLong(1), c.getLong(2) * 1000)
            }
        }
        return liste
    }

    fun suche(ctx: Context, text: String): List<Eintrag> {
        val q = text.replace("%", "").replace("_", "")
        if (q.isBlank()) return emptyList()
        return mediaAbfrage(ctx, "${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE ?", arrayOf("%$q%"), grenze = 200, intern = false) +
            ordnerSuche(q)
    }

    private fun ordnerSuche(q: String): List<Eintrag> {
        val treffer = ArrayList<Eintrag>()
        fun lauf(d: File, tiefe: Int) {
            if (tiefe > 6 || treffer.size > 50) return
            for (f in d.listFiles() ?: return) {
                if (!f.isDirectory || Ausblenden.name(f.name)) continue
                if (f.name.contains(q, ignoreCase = true)) treffer += eintrag(f)
                lauf(f, tiefe + 1)
            }
        }
        lauf(wurzel, 0)
        return treffer
    }

    /** Medienliste von Android über Änderungen informieren. */
    fun melden(ctx: Context, vararg pfade: String) {
        android.media.MediaScannerConnection.scanFile(ctx, pfade.toList().toTypedArray(), null, null)
    }

    fun groesseRekursiv(f: File): Long =
        if (f.isFile) f.length() else (f.listFiles() ?: emptyArray()).sumOf { groesseRekursiv(it) }
}
