package app.schiefer.files.auswahl

import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.DocumentsContract.Root
import android.provider.DocumentsProvider
import app.schiefer.files.R
import app.schiefer.files.data.Ausblenden
import app.schiefer.files.data.Eintrag
import app.schiefer.files.data.Quelle
import app.schiefer.files.data.Speicher
import app.schiefer.files.sync.Abgleich
import java.io.File
import java.io.FileNotFoundException
import java.util.concurrent.ConcurrentHashMap

/**
 * Zeigt die HiDrive-Ordner der Files-Startseite in der Android-Dateiauswahl
 * („Öffnen aus“), z. B. wenn man in Claude oder WhatsApp eine Datei anhängt.
 * Lesen und speichern (z. B. aus Feder). Abgeglichene Ordner kommen ohne Internet aus der
 * Handy-Kopie; dort Gespeichertes lädt der Abgleich hoch, sonst lädt Files direkt hoch.
 * Dokument-Kennung = HiDrive-Pfad, z. B. "/Dokumente/Brief.pdf".
 */
class HiDriveAuswahl : DocumentsProvider() {

    companion object {
        fun authority(ctx: Context) = ctx.packageName + ".hidrive"
        fun wurzelnGeaendert(ctx: Context) {
            runCatching { ctx.contentResolver.notifyChange(DocumentsContract.buildRootsUri(authority(ctx)), null) }
        }
        private val WURZEL_SPALTEN = arrayOf(Root.COLUMN_ROOT_ID, Root.COLUMN_FLAGS, Root.COLUMN_ICON,
            Root.COLUMN_TITLE, Root.COLUMN_SUMMARY, Root.COLUMN_DOCUMENT_ID)
        private val DOK_SPALTEN = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED, Document.COLUMN_FLAGS)
    }

    private val bekannt = ConcurrentHashMap<String, Eintrag>()

    private fun ctx() = context!!
    private fun sp() = Speicher.von(ctx())

    override fun onCreate(): Boolean = true

    override fun queryRoots(projection: Array<out String>?): Cursor {
        val c = MatrixCursor(projection ?: WURZEL_SPALTEN)
        val sp = sp()
        val h = sp.hidrive.value ?: return c
        var namen = sp.hidriveOrdnerNamen
        if (namen.isEmpty()) namen = runCatching { h.liste("/").filter { it.ordner }.map { it.name } }.getOrDefault(emptyList())
            .also { if (it.isNotEmpty()) sp.hidriveOrdnerNamen = it }
        val aus = sp.ausgeblendet.value
        namen.filter { it !in aus && !Ausblenden.name(it) }.forEach { n ->
            c.newRow().apply {
                add(Root.COLUMN_ROOT_ID, n)
                add(Root.COLUMN_FLAGS, Root.FLAG_SUPPORTS_IS_CHILD or Root.FLAG_SUPPORTS_CREATE)
                add(Root.COLUMN_ICON, R.mipmap.ic_launcher)
                add(Root.COLUMN_TITLE, n)
                add(Root.COLUMN_SUMMARY, "HiDrive")
                add(Root.COLUMN_DOCUMENT_ID, "/$n")
            }
        }
        c.setNotificationUri(ctx().contentResolver, DocumentsContract.buildRootsUri(authority(ctx())))
        return c
    }

    private fun zeile(c: MatrixCursor, e: Eintrag) {
        c.newRow().apply {
            add(Document.COLUMN_DOCUMENT_ID, e.pfad)
            add(Document.COLUMN_DISPLAY_NAME, e.name)
            add(Document.COLUMN_MIME_TYPE, if (e.ordner) Document.MIME_TYPE_DIR else e.mime)
            add(Document.COLUMN_SIZE, if (e.ordner) null else e.groesse)
            add(Document.COLUMN_LAST_MODIFIED, if (e.geaendert > 0) e.geaendert else null)
            add(Document.COLUMN_FLAGS, if (e.ordner) Document.FLAG_DIR_SUPPORTS_CREATE else Document.FLAG_SUPPORTS_WRITE)
        }
    }

    private fun ausDatei(pfad: String, f: File) = Eintrag(f.name, pfad, Quelle.HIDRIVE, f.isDirectory, f.length(), f.lastModified())

    private fun istAbgeglichen(pfad: String): Boolean {
        val oben = pfad.trimStart('/').substringBefore('/')
        return oben in sp().abgleichOrdner
    }

    /** Inhalt eines Ordners: erst HiDrive, ohne Internet die Handy-Kopie abgeglichener Ordner. */
    private fun inhalt(pfad: String): List<Eintrag> {
        val h = sp().hidrive.value ?: throw FileNotFoundException("Nicht bei HiDrive angemeldet")
        val liste = try { h.liste(pfad) } catch (e: Exception) {
            val lokal = Abgleich.lokalerPfad(ctx(), pfad)
            if (istAbgeglichen(pfad) && lokal != null && lokal.isDirectory)
                (lokal.listFiles() ?: emptyArray()).map { ausDatei(pfad.trimEnd('/') + "/" + it.name, it) }
            else throw FileNotFoundException(e.message ?: "HiDrive nicht erreichbar")
        }
        return liste.filter { !Ausblenden.name(it.name) && it.pfad.trimEnd('/') != pfad.trimEnd('/') }
            .onEach { bekannt[it.pfad] = it }
    }

    private fun eintrag(id: String): Eintrag {
        bekannt[id]?.let { return it }
        val name = id.trimEnd('/').substringAfterLast('/')
        val eltern = id.trimEnd('/').substringBeforeLast('/', "")
        if (eltern.isEmpty()) return Eintrag(name, id, Quelle.HIDRIVE, true).also { bekannt[id] = it }
        Abgleich.lokalerPfad(ctx(), id)?.takeIf { it.exists() && istAbgeglichen(id) }?.let { return ausDatei(id, it) }
        return inhalt(eltern.ifEmpty { "/" }).firstOrNull { it.pfad.trimEnd('/') == id.trimEnd('/') }
            ?: throw FileNotFoundException(id)
    }

    override fun queryDocument(documentId: String, projection: Array<out String>?): Cursor =
        MatrixCursor(projection ?: DOK_SPALTEN).also { zeile(it, eintrag(documentId)) }

    override fun queryChildDocuments(parentDocumentId: String, projection: Array<out String>?, sortOrder: String?): Cursor {
        val c = MatrixCursor(projection ?: DOK_SPALTEN)
        inhalt(parentDocumentId).sortedWith(compareBy<Eintrag>({ !it.ordner }, { it.name.lowercase() })).forEach { zeile(c, it) }
        return c
    }

    override fun isChildDocument(parentDocumentId: String, documentId: String): Boolean =
        documentId.startsWith(parentDocumentId.trimEnd('/') + "/")

    override fun getDocumentType(documentId: String): String {
        val e = eintrag(documentId)
        return if (e.ordner) Document.MIME_TYPE_DIR else e.mime
    }

    private val haupt = android.os.Handler(android.os.Looper.getMainLooper())

    private fun hinweis(text: String) = haupt.post {
        android.widget.Toast.makeText(ctx(), text, android.widget.Toast.LENGTH_LONG).show()
    }

    private fun cacheDatei(id: String, name: String) =
        File(File(ctx().cacheDir, "offen/" + id.hashCode().toUInt().toString(16)), name)

    /** Neue Datei oder neuer Ordner, z. B. wenn Feder „Speichern unter“ nutzt. */
    override fun createDocument(parentDocumentId: String, mimeType: String, displayName: String): String {
        val h = sp().hidrive.value ?: throw FileNotFoundException("Nicht bei HiDrive angemeldet")
        val eltern = parentDocumentId.trimEnd('/')
        val sauber = displayName.replace('/', '_').trim().ifEmpty { "Neu" }
        val vorhanden = runCatching { inhalt(eltern).map { it.name }.toSet() }.getOrDefault(emptySet())
        var name = sauber
        var i = 1
        val basis = sauber.substringBeforeLast('.'); val endung = sauber.substringAfterLast('.', "")
        while (name in vorhanden) { name = if (endung.isEmpty() || basis.isEmpty()) "$sauber ($i)" else "$basis ($i).$endung"; i++ }
        val id = "$eltern/$name"
        val ordner = mimeType == Document.MIME_TYPE_DIR
        if (ordner) {
            try { h.ordnerAnlegen(id) } catch (e: Exception) { throw FileNotFoundException(e.message) }
            Abgleich.lokalerPfad(ctx(), id)?.mkdirs()
        } else {
            val lokal = Abgleich.lokalerPfad(ctx(), id)
            if (lokal != null) { lokal.parentFile?.mkdirs(); lokal.createNewFile(); Abgleich.jetzt(ctx()) }
            else {
                val leer = cacheDatei(id, name).apply { parentFile?.mkdirs(); writeBytes(ByteArray(0)) }
                try { h.hochladen(leer, id) } catch (e: Exception) { throw FileNotFoundException(e.message) }
            }
        }
        bekannt[id] = Eintrag(name, id, Quelle.HIDRIVE, ordner, 0, System.currentTimeMillis())
        return id
    }

    override fun openDocument(documentId: String, mode: String, signal: CancellationSignal?): ParcelFileDescriptor {
        val schreiben = mode.contains('w')
        val e = eintrag(documentId)
        if (e.ordner) throw FileNotFoundException("Ist ein Ordner")
        val lokal = Abgleich.lokalerPfad(ctx(), documentId)
        val modus = ParcelFileDescriptor.parseMode(mode)

        // Abgeglichener Ordner: direkt in die Handy-Kopie, der Abgleich lädt hoch.
        if (lokal != null && (schreiben || (lokal.isFile && (e.groesse == 0L || lokal.length() == e.groesse)))) {
            if (schreiben) {
                lokal.parentFile?.mkdirs()
                return ParcelFileDescriptor.open(lokal, modus, haupt) { fehler ->
                    if (fehler == null) {
                        bekannt[documentId] = e.copy(groesse = lokal.length(), geaendert = lokal.lastModified())
                        Abgleich.jetzt(ctx())
                    }
                }
            }
            return ParcelFileDescriptor.open(lokal, ParcelFileDescriptor.MODE_READ_ONLY)
        }

        val h = sp().hidrive.value ?: throw FileNotFoundException("Nicht bei HiDrive angemeldet")
        val ziel = cacheDatei(documentId, e.name)
        val brauchtInhalt = !schreiben || mode.contains('r') || mode.contains('a')
        if (brauchtInhalt && e.groesse > 0 &&
            !(ziel.isFile && ziel.length() == e.groesse && (e.geaendert == 0L || ziel.lastModified() == e.geaendert))) {
            try {
                ziel.parentFile?.mkdirs()
                h.herunterladen(documentId, ziel) { _, _ -> signal?.throwIfCanceled() }
                if (e.geaendert > 0) ziel.setLastModified(e.geaendert)
            } catch (x: Exception) { ziel.delete(); throw FileNotFoundException(x.message ?: "Download fehlgeschlagen") }
        }
        if (!schreiben) return ParcelFileDescriptor.open(ziel, ParcelFileDescriptor.MODE_READ_ONLY)

        // Nicht abgeglichen: erst lokal schreiben, nach dem Schließen auf HiDrive hochladen.
        ziel.parentFile?.mkdirs()
        return ParcelFileDescriptor.open(ziel, modus, haupt) { fehler ->
            if (fehler != null) return@open
            Thread {
                try {
                    h.hochladen(ziel, documentId)
                    bekannt[documentId] = e.copy(groesse = ziel.length(), geaendert = ziel.lastModified())
                } catch (x: Exception) {
                    hinweis("„${e.name}“ konnte nicht auf HiDrive gespeichert werden: ${x.message ?: "keine Verbindung"}")
                }
            }.start()
        }
    }
}
