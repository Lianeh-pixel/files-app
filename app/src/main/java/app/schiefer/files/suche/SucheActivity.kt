package app.schiefer.files.suche

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.FrameLayout
import app.schiefer.files.R

/**
 * Ersatz, solange „Über anderen Apps einblenden“ nicht erlaubt ist. Zeigt unter dem Suchfeld
 * einen Hinweis, über den man die Erlaubnis gibt.
 */
class SucheActivity : Activity() {
    private lateinit var suche: Suchfeld
    private lateinit var hinweis: View

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        ohneAnimation()
        setContentView(R.layout.suche_feld)
        window.setDecorFitsSystemWindows(false)
        suche = Suchfeld(this, findViewById(R.id.hintergrund), intent.sourceBounds) { finish() }
        hinweis = findViewById(R.id.hinweis)
        // Hinweis unter das Suchfeld, damit die Tastatur ihn nicht verdeckt.
        val abstand = (8 * resources.displayMetrics.density).toInt()
        findViewById<View>(R.id.balken).addOnLayoutChangeListener { _, _, _, _, unten, _, _, _, _ ->
            val p = hinweis.layoutParams as FrameLayout.LayoutParams
            if (p.topMargin != unten + abstand) {
                p.topMargin = unten + abstand
                hinweis.post { hinweis.layoutParams = p }
            }
        }
        hinweis.setOnClickListener {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
    }

    override fun onResume() {
        super.onResume()
        hinweis.visibility = if (Settings.canDrawOverlays(this)) View.GONE else View.VISIBLE
        // Nach dem Erlauben: Widget auf die Einblendung umstellen.
        val m = AppWidgetManager.getInstance(this)
        SuchleisteWidget().onUpdate(this, m, m.getAppWidgetIds(ComponentName(this, SuchleisteWidget::class.java)))
    }

    override fun onWindowFocusChanged(fokus: Boolean) {
        super.onWindowFocusChanged(fokus)
        if (fokus) suche.tastatur()
    }

    override fun finish() {
        super.finish()
        @Suppress("DEPRECATION")
        if (Build.VERSION.SDK_INT < 34) overridePendingTransition(0, 0)
    }

    private fun ohneAnimation() {
        if (Build.VERSION.SDK_INT >= 34) {
            overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, 0, 0)
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        } else {
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        }
    }
}
