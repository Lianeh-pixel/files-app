package app.schiefer.files.suche

import android.content.Context
import android.util.AttributeSet
import android.view.KeyEvent
import android.widget.FrameLayout

/** Äußerer Rahmen des Suchfelds: fängt die Zurück-Taste und den ersten Fokus ab. */
class Huelle @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : FrameLayout(ctx, attrs) {
    var beiZurueck: (() -> Unit)? = null
    var beiFokus: (() -> Unit)? = null

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val zurueck = beiZurueck
        if (e.keyCode == KeyEvent.KEYCODE_BACK && zurueck != null) {
            if (e.action == KeyEvent.ACTION_UP) zurueck()
            return true
        }
        return super.dispatchKeyEvent(e)
    }

    override fun onWindowFocusChanged(fokus: Boolean) {
        super.onWindowFocusChanged(fokus)
        if (fokus) {
            val einmal = beiFokus
            beiFokus = null
            einmal?.invoke()
        }
    }
}
