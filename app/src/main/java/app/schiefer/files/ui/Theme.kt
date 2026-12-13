package app.schiefer.files.ui

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import app.schiefer.files.data.Speicher

/** Farben der App. Sie wechseln automatisch zwischen hell und dunkel. */
object Farbe {
    var dunkel by mutableStateOf(false)
    private fun w(hell: Long, dunkelWert: Long) = Color(if (dunkel) dunkelWert else hell)

    val Schiefer get() = w(0xFF4A6274, 0xFF3A4E5C)
    val Schiefer2 get() = w(0xFF56707F, 0xFF445B6A)
    /** Schiefer als Akzent für Symbole und Text (im Dunkeln heller, damit lesbar). */
    val Akzent get() = w(0xFF4A6274, 0xFF9DB7C7)
    val Hell get() = w(0xFFE3EAEE, 0xFF1C252B)
    val Hintergrund get() = w(0xFFF4F6F7, 0xFF101518)
    val Flaeche get() = w(0xFFFFFFFF, 0xFF1A2126)
    /** Kästen im Inhalt: im Dunkeln ohne eigene Farbe. */
    val Karte get() = w(0xFFFFFFFF, 0xFF101518)
    /** Eingabefelder wie die Suche. */
    val Feld get() = w(0xFFFFFFFF, 0xFF26323A)
    val Text get() = w(0xFF1C2A2C, 0xFFE6ECEE)
    val Text2 get() = w(0xFF2F3F41, 0xFFC9D3D7)
    val Gedaempft get() = w(0xFF5D6F71, 0xFF9AA9AD)
    val Linie get() = w(0xFFD5DFDF, 0xFF27323A)
    val Rot get() = w(0xFFC0392B, 0xFFEF7A6D)
    val Gruen get() = w(0xFF1D7A5F, 0xFF4FBF9C)
    val Blau get() = w(0xFF2F6FD0, 0xFF7AA9F0)
    val Orange get() = w(0xFFD9822B, 0xFFF0A860)
    val Lila get() = w(0xFF8E44AD, 0xFFC08AD8)
    val Himbeere get() = w(0xFFA8324F, 0xFFE07A93)
    /** Kopf wie bei Feder: Petrol, Grün, Himbeere, Ocker. */
    val Kopf get() = androidx.compose.ui.graphics.Brush.horizontalGradient(
        0f to Color(0xFF1B8C92), 0.36f to Color(0xFF23916A), 0.72f to Color(0xFFC2405F), 1f to Color(0xFFB58416))
    val Knopf get() = androidx.compose.ui.graphics.Brush.linearGradient(listOf(Color(0xFFC2405F), Color(0xFFB58416)))
}

@Composable
fun FilesTheme(inhalt: @Composable () -> Unit) {
    val ctx = LocalContext.current
    val wahl by Speicher.von(ctx).design.collectAsState()
    val dunkel = when (wahl) { "hell" -> false; "dunkel" -> true; else -> isSystemInDarkTheme() }
    Farbe.dunkel = dunkel
    val farben = if (dunkel) darkColorScheme(
        primary = Farbe.Akzent, onPrimary = Color(0xFF10202A),
        primaryContainer = Farbe.Hell, onPrimaryContainer = Farbe.Text,
        secondary = Farbe.Akzent, secondaryContainer = Farbe.Hell, onSecondaryContainer = Farbe.Text,
        background = Farbe.Hintergrund, onBackground = Farbe.Text,
        surface = Farbe.Flaeche, onSurface = Farbe.Text,
        surfaceVariant = Farbe.Hell, onSurfaceVariant = Farbe.Gedaempft,
        surfaceContainer = Farbe.Flaeche, surfaceContainerLow = Farbe.Flaeche, surfaceContainerHigh = Farbe.Flaeche,
        surfaceContainerHighest = Farbe.Hell, surfaceContainerLowest = Farbe.Hintergrund,
        outline = Farbe.Linie, outlineVariant = Farbe.Linie, error = Farbe.Rot,
    ) else lightColorScheme(
        primary = Farbe.Schiefer, onPrimary = Color.White,
        primaryContainer = Farbe.Hell, onPrimaryContainer = Farbe.Text,
        secondary = Farbe.Schiefer2,
        background = Farbe.Hintergrund, onBackground = Farbe.Text,
        surface = Farbe.Flaeche, onSurface = Farbe.Text,
        surfaceVariant = Farbe.Hell, onSurfaceVariant = Farbe.Gedaempft,
        surfaceContainer = Farbe.Flaeche, surfaceContainerLow = Farbe.Flaeche, surfaceContainerHigh = Farbe.Flaeche,
        outline = Farbe.Linie, error = Farbe.Rot,
    )
    val ansicht = LocalView.current
    SideEffect {
        (ctx as? Activity)?.window?.let { f ->
            val c = WindowCompat.getInsetsController(f, ansicht)
            @Suppress("DEPRECATION")
            f.statusBarColor = android.graphics.Color.TRANSPARENT
            @Suppress("DEPRECATION")
            f.navigationBarColor = if (dunkel) android.graphics.Color.rgb(0x10, 0x15, 0x18) else android.graphics.Color.rgb(0xF4, 0xF6, 0xF7)
            c.isAppearanceLightStatusBars = false
            c.isAppearanceLightNavigationBars = !dunkel
        }
    }
    MaterialTheme(colorScheme = farben, content = inhalt)
}
