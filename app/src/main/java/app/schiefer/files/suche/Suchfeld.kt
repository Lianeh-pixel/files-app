package app.schiefer.files.suche

import android.animation.ValueAnimator
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.net.Uri
import android.util.Patterns
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import app.schiefer.files.R

/**
 * Das Suchfeld. Läuft als Einblendung über dem Startbildschirm (ohne App-Start) oder, ohne
 * Erlaubnis, in der [SucheActivity]. Enter öffnet die Google-Ergebnisse direkt in Firefox.
 * Bewusst keine Vorschläge und kein Verlauf.
 */
internal class Suchfeld(
    private val ctx: Context,
    private val root: View,
    private val quelle: Rect?,
    private val schliessen: () -> Unit,
) {
    private val feld: EditText = root.findViewById(R.id.feld)
    private var zu = false

    init {
        anordnen()
        // Abdunkeln unmerklich einblenden, das Suchfeld selbst ist sofort da.
        root.background.alpha = 0
        ValueAnimator.ofInt(0, 255).setDuration(260).apply {
            addUpdateListener { root.background.alpha = it.animatedValue as Int }
            start()
        }
        root.setOnClickListener { zu() }
        feld.setOnEditorActionListener { _, aktion, ev ->
            val enter = aktion == EditorInfo.IME_ACTION_SEARCH || aktion == EditorInfo.IME_ACTION_GO ||
                (ev != null && ev.keyCode == KeyEvent.KEYCODE_ENTER && ev.action == KeyEvent.ACTION_DOWN)
            if (enter) suchen(feld.text.toString().trim())
            enter
        }
    }

    /** Suchfeld genau auf das Widget legen. */
    private fun anordnen() {
        val balken = root.findViewById<View>(R.id.balken)
        val masse = ctx.resources.displayMetrics
        fun dp(n: Int) = (n * masse.density).toInt()
        val hoehe = dp(56)
        val abstand = dp(8)
        root.setOnApplyWindowInsetsListener { v, insets ->
            val rand = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            val tastatur = maxOf(rand.bottom, insets.getInsets(WindowInsets.Type.ime()).bottom)
            val bildschirm = if (v.height > 0) v.height else masse.heightPixels
            val links = quelle?.left ?: dp(16)
            val breite = quelle?.width() ?: (masse.widthPixels - 2 * links)
            var oben = if (quelle != null) quelle.top + (quelle.height() - hoehe) / 2 else rand.top + dp(24)
            // Würde die Tastatur das Feld verdecken, rückt es gerade so weit hoch.
            val frei = bildschirm - tastatur - abstand
            if (oben + hoehe > frei) oben = maxOf(rand.top + abstand, frei - hoehe)
            balken.layoutParams = FrameLayout.LayoutParams(breite, hoehe, Gravity.TOP or Gravity.START).apply {
                leftMargin = links
                topMargin = oben
            }
            insets
        }
    }

    /** Tastatur zeigen, sobald das Feld im Fenster steht: dann gleitet sie von unten herein. */
    fun tastatur() {
        feld.requestFocus()
        feld.windowInsetsController?.show(WindowInsets.Type.ime())
    }

    fun zu() {
        if (zu) return
        zu = true
        schliessen()
    }

    private fun suchen(text: String) {
        if (text.isEmpty()) return
        // Direkt die Ergebnisseite öffnen; der Such-Weg von Firefox baut erst dessen Suchseite auf.
        val url = when {
            !istAdresse(text) -> SUCHE + Uri.encode(text)
            text.matches(MIT_SCHEMA) -> text
            else -> "https://$text"
        }
        val i = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            ctx.startActivity(Intent(i).setPackage(FIREFOX))
        } catch (_: ActivityNotFoundException) {
            // Firefox nicht installiert: dann mit dem Standard-Browser.
            runCatching { ctx.startActivity(i) }
        }
        zu()
    }

    private fun istAdresse(t: String): Boolean =
        !t.contains(' ') &&
            (t.matches(WEBADRESSE) || (t.contains('.') && Patterns.WEB_URL.matcher(t).matches()))

    private companion object {
        const val FIREFOX = "org.mozilla.firefox"
        const val SUCHE = "https://www.google.com/search?q="
        val MIT_SCHEMA = Regex("(?i)^[a-z][a-z0-9+.-]*://.*")
        val WEBADRESSE = Regex("(?i)^https?://.*")
    }
}
