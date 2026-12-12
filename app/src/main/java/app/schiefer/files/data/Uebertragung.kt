package app.schiefer.files.data

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.widget.Toast
import app.schiefer.files.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Kopieren, Verschieben und Hochladen im Hintergrund: läuft weiter, wenn man den
 * Bildschirm oder die App verlässt, und zeigt den Fortschritt (auch als Benachrichtigung).
 */
object Uebertragung {
    data class Stand(val text: String, val anteil: Float)

    private val _stand = MutableStateFlow<Stand?>(null)
    val stand: StateFlow<Stand?> = _stand
    private val _fertig = MutableStateFlow(0)
    /** Zählt hoch, wenn eine Übertragung endet (Bildschirme laden dann neu). */
    val fertig: StateFlow<Int> = _fertig

    private val bereich = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val reihe = Mutex()
    private var wartend = 0

    /**
     * Hält Files wach, solange block läuft (z. B. während der Anmeldung im Browser).
     * Ohne das friert Android die App im Hintergrund ein und sie kann nicht antworten.
     */
    suspend fun <T> wach(ctx: Context, text: String, block: suspend () -> T): T {
        val app = ctx.applicationContext
        wartend++
        if (_stand.value == null) _stand.value = Stand(text, -1f)
        runCatching { app.startForegroundService(Intent(app, UebertragungDienst::class.java)) }
        try { return block() } finally {
            kotlinx.coroutines.withContext(Dispatchers.Main + kotlinx.coroutines.NonCancellable) {
                wartend--
                if (wartend <= 0) { wartend = 0; _stand.value = null }
            }
        }
    }

    /** block bekommt eine Funktion für den Fortschritt (0..1) und liefert die Abschlussmeldung. */
    fun starten(ctx: Context, text: String, block: suspend ((Float) -> Unit) -> String) {
        val app = ctx.applicationContext
        wartend++
        if (_stand.value == null) _stand.value = Stand(text, -1f)
        runCatching { app.startForegroundService(Intent(app, UebertragungDienst::class.java)) }
        bereich.launch {
            reihe.withLock {
                _stand.value = Stand(text, -1f)
                var letzte = 0L
                val meldung = try {
                    block { a ->
                        val jetzt = System.currentTimeMillis()
                        if (jetzt - letzte > 200 || a >= 1f) { letzte = jetzt; _stand.value = Stand(text, a) }
                    }
                } catch (e: Exception) { fehlerText(e) }
                wartend--
                if (wartend <= 0) { wartend = 0; _stand.value = null }
                _fertig.value++
                Toast.makeText(app, meldung, Toast.LENGTH_LONG).show()
            }
        }
    }
}

class UebertragungDienst : Service() {
    private val bereich = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val kanal = "uebertragung"

    override fun onBind(intent: Intent?): IBinder? = null

    private fun hinweis(s: Uebertragung.Stand?): Notification {
        val b = Notification.Builder(this, kanal)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(s?.text ?: "Files")
            .setOngoing(true).setOnlyAlertOnce(true)
        if (s != null) {
            if (s.anteil >= 0f) b.setProgress(100, (s.anteil * 100).toInt(), false).setContentText("${(s.anteil * 100).toInt()} %")
            else b.setProgress(0, 0, true)
        }
        return b.build()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(kanal, "Übertragungen", NotificationManager.IMPORTANCE_LOW))
        val erste = hinweis(Uebertragung.stand.value)
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, erste, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else startForeground(1, erste)
        if (!laeuft) {
            laeuft = true
            bereich.launch {
                Uebertragung.stand.collect { s ->
                    if (s == null) { laeuft = false; stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() }
                    else nm.notify(1, hinweis(s))
                }
            }
        }
        return START_NOT_STICKY
    }

    private var laeuft = false

    override fun onDestroy() { bereich.coroutineContext[kotlinx.coroutines.Job]?.cancel(); super.onDestroy() }
}
