package app.schiefer.files.sync

import android.content.Context
import android.os.ParcelFileDescriptor
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.schiefer.files.data.Speicher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * Dateien aus nicht abgeglichenen HiDrive-Ordnern, die eine andere App (z. B. Feder)
 * gespeichert hat. Sie bleiben hier liegen, bis sie sicher auf HiDrive sind, auch wenn
 * gerade kein Internet da ist oder Android die App beendet.
 */
object Rueckschreiben {
    private const val ARBEIT = "rueckschreiben"
    private val dateiSperre = Any()
    private val sendeSperre = Any()

    private fun ordner(ctx: Context) = File(ctx.filesDir, "ausstehend").apply { mkdirs() }

    private fun schluessel(id: String): String =
        MessageDigest.getInstance("SHA-256").digest(id.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun neu(ctx: Context, k: String) = File(ordner(ctx), "$k.inhalt")
    private fun unterwegs(ctx: Context, k: String) = File(ordner(ctx), "$k.sendet")
    private fun angaben(ctx: Context, k: String) = File(ordner(ctx), "$k.json")

    /** Leere Datei, in die die andere App schreibt. Erst nach dem Schließen zählt der Inhalt. */
    fun entwurf(ctx: Context): File = File.createTempFile("entwurf-", ".tmp", ordner(ctx))

    /** Noch nicht hochgeladene Fassung zum Lesen, sonst null. */
    fun oeffnen(ctx: Context, id: String): ParcelFileDescriptor? = synchronized(dateiSperre) {
        val k = schluessel(id)
        listOf(neu(ctx, k), unterwegs(ctx, k)).firstOrNull { it.isFile }
            ?.let { ParcelFileDescriptor.open(it, ParcelFileDescriptor.MODE_READ_ONLY) }
    }

    /** Fertig geschriebene Fassung übernehmen; eine ältere wartende wird ersetzt. */
    fun abgeben(ctx: Context, id: String, entwurf: File) {
        val k = schluessel(id)
        synchronized(dateiSperre) {
            angaben(ctx, k).writeText(JSONObject().put("id", id)
                .put("benutzer", Speicher.von(ctx).hidrive.value?.benutzer ?: "").toString())
            check(entwurf.renameTo(neu(ctx, k))) { "Zwischenspeichern hat nicht geklappt." }
        }
        planen(ctx)
    }

    /** Lädt alles Wartende hoch. Gibt den letzten Fehler zurück oder null, wenn alles oben ist. */
    fun senden(ctx: Context): Exception? {
        synchronized(sendeSperre) {
            var fehler: Exception? = null
            val h = Speicher.von(ctx).hidrive.value ?: return null
            val alle = ordner(ctx).listFiles()?.filter { it.extension == "json" } ?: emptyList()
            for (a in alle) {
                val k = a.nameWithoutExtension
                val o = runCatching { JSONObject(a.readText()) }.getOrNull() ?: continue
                if (o.optString("benutzer") != h.benutzer) continue
                val n = neu(ctx, k); val u = unterwegs(ctx, k)
                val da = synchronized(dateiSperre) {
                    if (n.exists()) n.renameTo(u)
                    u.exists().also { if (!it) a.delete() }
                }
                if (!da) continue
                try {
                    h.hochladen(u, o.getString("id"))
                    synchronized(dateiSperre) { u.delete(); if (!n.exists()) a.delete() }
                } catch (e: Exception) {
                    fehler = e
                    // Zurücklegen, außer es wurde inzwischen schon etwas Neueres gespeichert.
                    synchronized(dateiSperre) { if (n.exists()) u.delete() else u.renameTo(n) }
                }
            }
            if (fehler == null && ordner(ctx).listFiles()?.none { it.extension == "json" } != false)
                WorkManager.getInstance(ctx).cancelUniqueWork(ARBEIT)
            return fehler
        }
    }

    /** Zweiter Versuch im Hintergrund, falls das sofortige Hochladen nicht durchkommt. */
    private fun planen(ctx: Context) {
        val req = OneTimeWorkRequestBuilder<RueckschreibenArbeit>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setInitialDelay(20, TimeUnit.SECONDS)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS).build()
        WorkManager.getInstance(ctx).enqueueUniqueWork(ARBEIT, ExistingWorkPolicy.REPLACE, req)
    }

    /** Beim Start der App: liegen gebliebene Dateien wieder anstoßen, alte Reste entfernen. */
    fun nachholen(ctx: Context) {
        val alt = System.currentTimeMillis() - 24L * 3600 * 1000
        val l = ordner(ctx).listFiles() ?: return
        l.filter { it.extension == "tmp" && it.lastModified() < alt }.forEach { it.delete() }
        if (l.any { it.extension == "json" }) planen(ctx)
    }
}

class RueckschreibenArbeit(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        when {
            Rueckschreiben.senden(applicationContext) == null -> Result.success()
            runAttemptCount < 15 -> Result.retry()
            else -> Result.failure()
        }
    }
}
