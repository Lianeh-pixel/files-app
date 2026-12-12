package app.schiefer.files.data

import android.content.Context
import android.provider.MediaStore
import java.io.File
import java.security.MessageDigest

enum class Fund(val titel: String, val vorausgewaehlt: Boolean) {
    ZWISCHENSPEICHER("Zwischenspeicher von Files", true),
    ALTE_DOWNLOADS("Alte Downloads", true),
    APKS("Installationsdateien (APK)", true),
    DOPPELTE("Doppelte Dateien", false),
    GROSSE("Große Dateien", false),
    LEERE_ORDNER("Leere Ordner", true),
}

data class Fundgruppe(val art: Fund, val dateien: List<File>, val groesse: Long, val beschreibung: String)

/** Sucht nach Dingen, die sich löschen lassen. Abgeglichene HiDrive-Ordner bleiben außen vor. */
object Aufraeumen {
    private const val TAG = 24L * 3600 * 1000
    private const val GROSS = 100L * 1024 * 1024

    private fun geschuetzt(f: File): Boolean =
        f.absolutePath.startsWith(Handy.hidriveSpiegel.absolutePath + "/") || Ausblenden.pfad(f.absolutePath)

    fun suchen(ctx: Context): List<Fundgruppe> {
        val l = ArrayList<Fundgruppe>()
        val cache = ctx.cacheDir.listFiles()?.toList() ?: emptyList()
        l += Fundgruppe(Fund.ZWISCHENSPEICHER, cache, cache.sumOf { Handy.groesseRekursiv(it) }, "Vorschaubilder, geöffnete HiDrive-Dateien")

        val grenze = System.currentTimeMillis() - 90 * TAG
        val alt = Handy.downloads.walkTopDown().filter { it.isFile && it.lastModified() < grenze && !geschuetzt(it) }.toList()
        l += Fundgruppe(Fund.ALTE_DOWNLOADS, alt, alt.sumOf { it.length() }, "älter als 90 Tage, ${Format.anzahl(alt.size, "Datei", "Dateien")}")

        val apks = abfrage(ctx, "${MediaStore.Files.FileColumns.DATA} LIKE ?", arrayOf("%.apk"))
        l += Fundgruppe(Fund.APKS, apks, apks.sumOf { it.length() }, Format.anzahl(apks.size, "Datei", "Dateien"))

        val doppelt = doppelte(ctx)
        l += Fundgruppe(Fund.DOPPELTE, doppelt, doppelt.sumOf { it.length() }, Format.anzahl(doppelt.size, "Datei doppelt", "Dateien doppelt"))

        val gross = abfrage(ctx, "${MediaStore.Files.FileColumns.SIZE} > ?", arrayOf(GROSS.toString()))
        l += Fundgruppe(Fund.GROSSE, gross, gross.sumOf { it.length() }, "über 100 MB, ${Format.anzahl(gross.size, "Datei", "Dateien")}")

        val leer = leereOrdner()
        l += Fundgruppe(Fund.LEERE_ORDNER, leer, 0, Format.anzahl(leer.size, "Ordner", "Ordner"))
        return l
    }

    private fun abfrage(ctx: Context, sel: String, args: Array<String>): List<File> {
        val r = ArrayList<File>()
        ctx.contentResolver.query(MediaStore.Files.getContentUri("external"),
            arrayOf(MediaStore.Files.FileColumns.DATA), sel, args, null)?.use { c ->
            while (c.moveToNext()) {
                val f = File(c.getString(0) ?: continue)
                if (f.isFile && !geschuetzt(f)) r += f
            }
        }
        return r
    }

    /** Doppelte Dateien: gleiche Größe und gleicher Inhalt. Die älteste bleibt jeweils erhalten. */
    private fun doppelte(ctx: Context): List<File> {
        val alle = abfrage(ctx, "${MediaStore.Files.FileColumns.SIZE} > ?", arrayOf("51200"))
        val ergebnis = ArrayList<File>()
        var gelesen = 0L
        for ((_, gruppe) in alle.groupBy { it.length() }) {
            if (gruppe.size < 2) continue
            if (gelesen > 3L * 1024 * 1024 * 1024) break
            val nachInhalt = gruppe.groupBy { f -> gelesen += f.length(); pruefsumme(f) }
            for ((summe, gleiche) in nachInhalt) {
                if (summe.isEmpty() || gleiche.size < 2) continue
                ergebnis += gleiche.sortedBy { it.lastModified() }.drop(1)
            }
        }
        return ergebnis
    }

    private fun pruefsumme(f: File): String = try {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { ein ->
            val p = ByteArray(256 * 1024)
            while (true) { val n = ein.read(p); if (n < 0) break; md.update(p, 0, n) }
        }
        md.digest().joinToString("") { "%02x".format(it) }
    } catch (_: Exception) { "" }

    private fun leereOrdner(): List<File> {
        val r = ArrayList<File>()
        fun lauf(d: File, tiefe: Int) {
            if (tiefe > 12) return
            val kinder = d.listFiles() ?: return
            for (k in kinder) if (k.isDirectory && !Ausblenden.name(k.name) && !geschuetzt(k)) lauf(k, tiefe + 1)
            if (tiefe > 0 && d.listFiles()?.isEmpty() == true) r += d
        }
        lauf(Handy.wurzel, 0)
        // Standardordner von Android nicht anbieten
        val standard = setOf("DCIM", "Pictures", "Download", "Documents", "Music", "Movies", "Podcasts", "Audiobooks", "HiDrive")
        return r.filter { !(it.parentFile == Handy.wurzel && it.name in standard) }
    }

    /** Führt das Aufräumen aus. Dateien kommen in den Papierkorb, der Zwischenspeicher wird direkt geleert. */
    fun ausfuehren(ctx: Context, gruppen: List<Fundgruppe>): Long {
        var frei = 0L
        val korb = Papierkorb.von(ctx)
        for (g in gruppen) when (g.art) {
            Fund.ZWISCHENSPEICHER -> { g.dateien.forEach { it.deleteRecursively() }; frei += g.groesse }
            Fund.LEERE_ORDNER -> g.dateien.forEach { it.delete() }
            else -> g.dateien.forEach {
                if (it.exists()) { val n = it.length(); if (runCatching { korb.hinein(Handy.eintrag(it), null) }.isSuccess) frei += n }
            }
        }
        return frei
    }
}
