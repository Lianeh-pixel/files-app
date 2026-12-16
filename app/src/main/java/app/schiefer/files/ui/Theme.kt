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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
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
    val Hell get() = w(0xFFE3EAEE, 0xFF263437)
    val Hintergrund get() = w(0xFFF4F6F7, 0xFF1F2B2D)
    val Flaeche get() = w(0xFFFFFFFF, 0xFF263437)
    /** Kästen im Inhalt: im Dunkeln durchsichtig, damit der Schimmer nicht hart abgeschnitten wird. */
    val Karte get() = w(0xFFFFFFFF, 0x001F2B2D)
    /** Eingabefelder wie die Suche. */
    val Feld get() = w(0xFFFFFFFF, 0xFF2F3F42)
    val Text get() = w(0xFF1C2A2C, 0xFFE6ECEE)
    val Text2 get() = w(0xFF2F3F41, 0xFFC9D3D7)
    val Gedaempft get() = w(0xFF5D6F71, 0xFF9AA9AD)
    val Linie get() = w(0xFFD5DFDF, 0xFF3B4C4F)
    val Rot get() = w(0xFFC0392B, 0xFFEF7A6D)
    val Gruen get() = w(0xFF1D7A5F, 0xFF4FBF9C)
    val Blau get() = w(0xFF2F6FD0, 0xFF7AA9F0)
    val Orange get() = w(0xFFD9822B, 0xFFF0A860)
    val Lila get() = w(0xFF8E44AD, 0xFFC08AD8)
    val Himbeere get() = w(0xFFA8324F, 0xFFE07A93)
    // Feder-Farben
    val Petrol = Color(0xFF1B8C91)
    val FederGruen = Color(0xFF23916A)
    val FederHimbeere = Color(0xFFBE425F)
    val Ocker = Color(0xFFB58118)
    /** Ordnerfarbe in Listen: Petrol, Grün, Himbeere, Ocker im Wechsel (im Dunkeln heller). */
    fun ordnerBunt(nr: Int): Color = when (nr % 4) {
        0 -> w(0xFF1B8C91, 0xFF45C3C8)
        1 -> w(0xFF23916A, 0xFF52CC9C)
        2 -> w(0xFFBE425F, 0xFFF08AA4)
        else -> w(0xFFB58118, 0xFFE9B949)
    }
    /** Symbolfarbe auf einem durchscheinenden Farbfeld (im Dunkeln aufgehellt, damit sie lesbar bleibt). */
    fun aufFeld(c: Color): Color = if (dunkel) androidx.compose.ui.graphics.lerp(c, Color.White, 0.5f) else c
    val Knopf get() = androidx.compose.ui.graphics.SolidColor(Petrol)
    /** Grund unter dem Schimmer im Kopf der Unterseiten (hell: Schiefer, damit die weiße Schrift lesbar bleibt). */
    val KopfGrund get() = w(0xFF4A6274, 0xFF1F2B2D)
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
            f.navigationBarColor = if (dunkel) android.graphics.Color.rgb(0x1F, 0x2B, 0x2D) else android.graphics.Color.rgb(0xF4, 0xF6, 0xF7)
            c.isAppearanceLightStatusBars = false
            c.isAppearanceLightNavigationBars = !dunkel
        }
    }
    MaterialTheme(colorScheme = farben, content = inhalt)
}

/** Feder-Schimmer: vier weiche Farbflecken oben, laufen nach unten in den Hintergrund aus. */
fun androidx.compose.ui.Modifier.federSchimmer(hoehe: androidx.compose.ui.unit.Dp = 640.dp) = this.drawBehind {
    val h = hoehe.toPx(); val w = size.width
    // Im hellen Design etwas kräftiger, damit die weiße Schrift oben lesbar bleibt.
    val k = if (Farbe.dunkel) 1f else 1.1f
    fun fleck(x: Float, y: Float, r: Float, c: Color, a: Float) =
        drawRect(androidx.compose.ui.graphics.Brush.radialGradient(0f to c.copy(alpha = (a * k).coerceAtMost(1f)), 0.64f to Color.Transparent,
            center = androidx.compose.ui.geometry.Offset(x, y), radius = r), size = androidx.compose.ui.geometry.Size(w, h))
    fleck(0f, 0f, w * 1.1f, Farbe.Petrol, .90f)
    fleck(w * .45f, 0f, w * .75f, Farbe.FederGruen, .55f)
    fleck(w, 0f, w * .95f, Farbe.FederHimbeere, .75f)
    fleck(w * .75f, 0f, w * .6f, Farbe.Ocker, .45f)
}
