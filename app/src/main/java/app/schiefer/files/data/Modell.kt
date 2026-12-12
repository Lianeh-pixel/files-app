package app.schiefer.files.data

import android.webkit.MimeTypeMap
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class Quelle { HANDY, HIDRIVE }

/**
 * Eine Datei oder ein Ordner.
 * pfad: auf dem Handy der absolute Pfad, auf HiDrive der Pfad unterhalb des
 * eigenen Benutzerbereichs (z. B. "/Dokumente/Brief.pdf").
 */
data class Eintrag(
    val name: String,
    val pfad: String,
    val quelle: Quelle,
    val ordner: Boolean,
    val groesse: Long = 0,
    val geaendert: Long = 0,
    val kennung: String = "",
) {
    val schluessel: String get() = "${quelle.name}|$pfad"
    val endung: String get() = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
    val mime: String
        get() = if (ordner) "inode/directory"
        else MimeTypeMap.getSingleton().getMimeTypeFromExtension(endung) ?: "application/octet-stream"
    val art: Art get() = if (ordner) Art.ORDNER else Art.von(endung)
}

enum class Art { ORDNER, BILD, VIDEO, MUSIK, PDF, TEXT, TABELLE, FOLIE, ARCHIV, APP, SONSTIGES;
    companion object {
        fun von(endung: String): Art = when (endung) {
            "jpg", "jpeg", "png", "gif", "webp", "heic", "heif", "bmp", "svg", "avif" -> BILD
            "mp4", "mkv", "webm", "mov", "3gp", "avi", "m4v" -> VIDEO
            "mp3", "m4a", "aac", "ogg", "opus", "flac", "wav", "wma" -> MUSIK
            "pdf" -> PDF
            "doc", "docx", "odt", "rtf", "txt", "md" -> TEXT
            "xls", "xlsx", "ods", "csv" -> TABELLE
            "ppt", "pptx", "odp" -> FOLIE
            "zip", "rar", "7z", "tar", "gz" -> ARCHIV
            "apk" -> APP
            else -> SONSTIGES
        }
    }
}

object Format {
    private val datum = SimpleDateFormat("dd.MM.yyyy", Locale.GERMANY)
    private val zeit = SimpleDateFormat("dd.MM.yyyy, HH:mm 'Uhr'", Locale.GERMANY)
    fun datum(ms: Long): String = if (ms <= 0) "" else datum.format(Date(ms))
    fun zeit(ms: Long): String = if (ms <= 0) "" else zeit.format(Date(ms))
    fun groesse(b: Long): String {
        if (b < 1024) return "$b B"
        val kb = b / 1024.0
        if (kb < 1024) return String.format(Locale.GERMANY, "%.0f KB", kb)
        val mb = kb / 1024
        if (mb < 1024) return String.format(Locale.GERMANY, "%.1f MB", mb)
        return String.format(Locale.GERMANY, "%.1f GB", mb / 1024)
    }
    fun anzahl(n: Int, eins: String, viele: String) = if (n == 1) "1 $eins" else "$n $viele"
}

/** Was in der App nie angezeigt wird: Systemordner, Alarme, Klingeltöne, versteckte Dateien. */
object Ausblenden {
    private val ordnerNamen = setOf(
        "android", "alarms", "ringtones", "notifications", "lost.dir",
    )
    fun name(name: String) = name.startsWith(".") || name.lowercase(Locale.ROOT) in ordnerNamen

    /** true, wenn irgendein Teil des Pfades ausgeblendet ist. */
    fun pfad(pfad: String): Boolean =
        pfad.split('/').any { it.isNotEmpty() && name(it) }
}

/** Verständliche deutsche Fehlermeldung statt technischer (englischer) Texte. */
fun fehlerText(e: Throwable): String = when (e) {
    is HiDriveFehler -> e.message ?: "HiDrive meldet einen Fehler."
    is java.net.UnknownHostException, is java.net.ConnectException -> "Keine Internetverbindung (${e.javaClass.simpleName}: ${e.message ?: ""})."
    is java.net.SocketTimeoutException -> "HiDrive antwortet gerade nicht. Bitte später erneut versuchen."
    is javax.net.ssl.SSLException -> "Die sichere Verbindung zu HiDrive ist fehlgeschlagen."
    else -> "HiDrive ist gerade nicht erreichbar."
}
