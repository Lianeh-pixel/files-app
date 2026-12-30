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
import app.schiefer.files.data.Handy
import app.schiefer.files.data.Quelle
import app.schiefer.files.data.Speicher
import app.schiefer.files.data.fehlerText
import app.schiefer.files.sync.Abgleich
import app.schiefer.files.sync.Rueckschreiben
import kotlinx.coroutines.runBlocking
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
        /** Adresse, über die andere Apps eine HiDrive-Datei lesen und wieder speichern können. */
        fun adresse(ctx: Context, pfad: String): android.net.Uri = DocumentsContract.buildDocumentUri(authority(ctx), pfad)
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
            val lokal = kopie(id)
            if (lokal != null) { lokal.parentFile?.mkdirs(); lokal.createNewFile(); Abgleich.jetzt(ctx()) }
            else {
                val leer = cacheDatei(id, name).apply { parentFile?.mkdirs(); writeBytes(ByteArray(0)) }
                try { h.hochladen(leer, id) } catch (e: Exception) { throw FileNotFoundException(e.message) }
            }
        }
        bekannt[id] = Eintrag(name, id, Quelle.HIDRIVE, ordner, 0, System.currentTimeMillis())
        return id
    }

    /** Handy-Kopie in einem abgeglichenen Ordner; null ohne die Berechtigung „Alle Dateien“. */
    private fun kopie(id: String): File? = Abgleich.lokalerPfad(ctx(), id)?.takeIf { Handy.zugriffErlaubt() }

    /** Kennung der HiDrive-Fassung, die eine App zuletzt gelesen hat. */
    private val gelesen = ConcurrentHashMap<String, String>()

    override fun openDocument(documentId: String, mode: String, signal: CancellationSignal?): ParcelFileDescriptor {
        val e = eintrag(documentId)
        if (e.ordner) throw FileNotFoundException("Ist ein Ordner")
        val lokal = kopie(documentId)
        if (!mode.contains('w')) return zumLesen(e, lokal, signal)
        val modus = ParcelFileDescriptor.parseMode(mode)
        val brauchtInhalt = mode.contains('r') || mode.contains('a')

        // Abgeglichener Ordner: direkt in die Handy-Kopie und diese gleich hochladen.
        if (lokal != null) {
            if (brauchtInhalt && !lokal.isFile) zumLesen(e, lokal, signal).use { alt ->
                lokal.parentFile?.mkdirs()
                ParcelFileDescriptor.AutoCloseInputStream(alt).use { ein -> lokal.outputStream().use { ein.copyTo(it) } }
            }
            lokal.parentFile?.mkdirs()
            return ParcelFileDescriptor.open(lokal, modus, haupt) {
                bekannt[documentId] = e.copy(groesse = lokal.length(), geaendert = lokal.lastModified(), kennung = "")
                Abgleich.bald(ctx())
                Thread {
                    val oben = runCatching { runBlocking { Abgleich.einzeln(ctx(), documentId, gelesen[documentId]) } }.getOrDefault(false)
                    if (oben) Abgleich.baldUnnoetig(ctx())
                }.start()
            }
        }

        // Nicht abgeglichen: in einen Entwurf schreiben, nach dem Schließen auf HiDrive hochladen.
        if (sp().hidrive.value == null) throw FileNotFoundException("Nicht bei HiDrive angemeldet")
        val entwurf = Rueckschreiben.entwurf(ctx())
        try {
            if (brauchtInhalt) ParcelFileDescriptor.AutoCloseInputStream(zumLesen(e, null, signal)).use { ein ->
                entwurf.outputStream().use { ein.copyTo(it) }
            }
            // Merkmal, an dem man erkennt, ob die App wirklich etwas geschrieben hat.
            entwurf.setLastModified(1_000_000_000_000L)
            val vorher = entwurf.lastModified(); val laenge = entwurf.length()
            return ParcelFileDescriptor.open(entwurf, modus, haupt) { fehler ->
                val unveraendert = brauchtInhalt && entwurf.lastModified() == vorher && entwurf.length() == laenge
                if (fehler != null || unveraendert) { entwurf.delete(); return@open }
                bekannt[documentId] = e.copy(groesse = entwurf.length(), geaendert = entwurf.lastModified(), kennung = "")
                try { Rueckschreiben.abgeben(ctx(), documentId, entwurf) } catch (x: Exception) {
                    hinweis("„${e.name}“ konnte nicht gespeichert werden: ${x.message}"); return@open
                }
                Thread {
                    val x = Rueckschreiben.senden(ctx())
                    if (x == null) gewarnt = false
                    else if (!gewarnt) {
                        gewarnt = true
                        hinweis("„${e.name}“ ist noch nicht auf HiDrive, Files versucht es weiter. ${fehlerText(x)}")
                    }
                }.start()
            }
        } catch (x: Exception) { entwurf.delete(); throw x }
    }

    /** Beim automatischen Speichern ohne Internet nicht bei jedem Mal warnen. */
    @Volatile private var gewarnt = false

    private fun zumLesen(bekannter: Eintrag, lokal: File?, signal: CancellationSignal?): ParcelFileDescriptor {
        val id = bekannter.pfad
        Rueckschreiben.oeffnen(ctx(), id)?.let { return it }
        if (lokal != null && Abgleich.kopieAktuell(ctx(), bekannter, lokal))
            return ParcelFileDescriptor.open(lokal, ParcelFileDescriptor.MODE_READ_ONLY)

        val h = sp().hidrive.value ?: throw FileNotFoundException("Nicht bei HiDrive angemeldet")
        // Gemerkte Angaben können veraltet sein: vor dem Laden nachsehen, was auf HiDrive liegt.
        val e = runCatching { h.liste(id.trimEnd('/').substringBeforeLast('/')).firstOrNull { it.pfad == id } }.getOrNull()
            ?.also { bekannt[id] = it } ?: bekannter
        if (lokal != null && Abgleich.kopieAktuell(ctx(), e, lokal))
            return ParcelFileDescriptor.open(lokal, ParcelFileDescriptor.MODE_READ_ONLY)
        val ziel = cacheDatei(id, e.name)
        if (!(ziel.isFile && ziel.length() == e.groesse && e.geaendert > 0 && ziel.lastModified() == e.geaendert)) {
            try {
                ziel.parentFile?.mkdirs()
                if (e.groesse == 0L && e.kennung.isNotEmpty()) ziel.writeBytes(ByteArray(0))
                else h.herunterladen(id, ziel) { _, _ -> signal?.throwIfCanceled() }
                if (e.geaendert > 0) ziel.setLastModified(e.geaendert)
            } catch (x: Exception) { ziel.delete(); throw FileNotFoundException(x.message ?: "Download fehlgeschlagen") }
        }
        if (e.kennung.isNotEmpty()) gelesen[id] = e.kennung
        return ParcelFileDescriptor.open(ziel, ParcelFileDescriptor.MODE_READ_ONLY)
    }
}
