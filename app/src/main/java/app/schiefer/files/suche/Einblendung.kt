package app.schiefer.files.suche

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PixelFormat
import android.graphics.Rect
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import androidx.core.content.ContextCompat
import app.schiefer.files.R

/** Suchfeld als Einblendung direkt über dem Startbildschirm: kein App-Start, der Startbildschirm bleibt, wie er ist. */
@SuppressLint("StaticFieldLeak") // wird beim Schließen geleert, hängt nur am Application-Context
internal object Einblendung {
    private var offen: View? = null

    fun zeigen(app: Context, quelle: Rect?) {
        if (offen != null) return
        val wm = app.getSystemService(WindowManager::class.java)
        val root = LayoutInflater.from(app).inflate(R.layout.suche_feld, null) as Huelle
        var empfaenger: BroadcastReceiver? = null
        val suche = Suchfeld(app, root, quelle) {
            if (offen != null) {
                runCatching { app.unregisterReceiver(empfaenger) }
                runCatching { wm.removeViewImmediate(root) }
                offen = null
            }
        }
        root.beiZurueck = suche::zu
        // Tastatur erst, wenn das Fenster Fokus hat: sie gleitet dann von unten herein.
        root.beiFokus = suche::tastatur

        val p = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_INSET_DECOR,
            PixelFormat.TRANSLUCENT
        )
        p.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING or
            WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
        p.windowAnimations = 0
        p.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        p.fitInsetsTypes = 0
        wm.addView(root, p)
        offen = root

        // Home-Taste, App-Wechsel oder Bildschirm aus: Einblendung schließen.
        val schliesser = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) = suche.zu()
        }
        empfaenger = schliesser
        @Suppress("DEPRECATION")
        val f = IntentFilter(Intent.ACTION_CLOSE_SYSTEM_DIALOGS).apply { addAction(Intent.ACTION_SCREEN_OFF) }
        ContextCompat.registerReceiver(app, schliesser, f, ContextCompat.RECEIVER_EXPORTED)
    }
}
