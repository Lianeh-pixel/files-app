package app.schiefer.files.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.schiefer.files.data.Aktionen
import app.schiefer.files.data.Eintrag
import app.schiefer.files.data.Format
import coil.compose.AsyncImage
import java.io.File

/** Bilder im Vollbild ansehen: wischen zum nächsten Bild, mit zwei Fingern oder Doppeltipp vergrößern. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun BildBetrachter(bilder: List<Eintrag>, start: Int, schliessen: () -> Unit, teilen: (Eintrag) -> Unit, extern: (Eintrag) -> Unit, speichern: (Eintrag) -> Unit) {
    val seiten = rememberPagerState(initialPage = start.coerceIn(0, bilder.lastIndex)) { bilder.size }
    var gezoomt by remember { mutableStateOf(false) }
    var leiste by remember { mutableStateOf(true) }
    // Im selben Fenster wie die App (kein eigenes Dialogfenster), damit z. B. die HiDrive-Ordnerwahl davor erscheint
    // und der Hintergrund bis hinter Status- und Navigationsleiste reicht.
    Vollbild(zurueck = schliessen) {
        // Kopf oben, Bild in der Mitte, Knöpfe unten: nichts überdeckt das Bild.
        // Antippen blendet Kopf und Knöpfe aus, dann nutzt das Bild den ganzen Bildschirm.
        Column(Modifier.fillMaxSize().background(Color(0xFF1F2B2D)).federSchimmer(360.dp)) {
            val e = bilder[seiten.currentPage]
            if (leiste) Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = schliessen) { Icon(Icons.Outlined.Close, "Schließen", tint = Color.White) }
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(e.name, color = Color.White, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${seiten.currentPage + 1} von ${bilder.size} · ${Format.zeit(e.geaendert)}", color = Color.White.copy(alpha = 0.75f), fontSize = 11.5.sp)
                }
            }
            HorizontalPager(seiten, Modifier.fillMaxWidth().weight(1f).clipToBounds(), userScrollEnabled = !gezoomt, beyondViewportPageCount = 1) { i ->
                Seite(bilder[i], aktiv = seiten.currentPage == i, zoom = { if (seiten.currentPage == i) gezoomt = it }, tipp = { leiste = !leiste })
            }
            if (leiste) Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceEvenly) {
                BildKnopf(Icons.Outlined.Download, "Speichern") { speichern(e) }
                BildKnopf(Icons.Outlined.Share, "Teilen") { teilen(e) }
                BildKnopf(Icons.AutoMirrored.Outlined.OpenInNew, "Öffnen mit") { extern(e) }
            }
        }
    }
}

@Composable
private fun BildKnopf(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, klick: () -> Unit) {
    Column(Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp)).clickable(onClick = klick)
        .padding(horizontal = 16.dp, vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, text, tint = Color.White, modifier = Modifier.size(24.dp))
        Spacer(Modifier.height(4.dp))
        Text(text, color = Color.White, fontSize = 12.sp)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Seite(e: Eintrag, aktiv: Boolean, zoom: (Boolean) -> Unit, tipp: () -> Unit) {
    val ctx = LocalContext.current
    val aktionen = remember { Aktionen(ctx) }
    var datei by remember(e.schluessel) { mutableStateOf<File?>(null) }
    var fehler by remember(e.schluessel) { mutableStateOf<String?>(null) }
    var anteil by remember(e.schluessel) { mutableFloatStateOf(-1f) }
    var mass by remember(e.schluessel) { mutableFloatStateOf(1f) }
    var versatz by remember(e.schluessel) { mutableStateOf(Offset.Zero) }

    LaunchedEffect(e.schluessel) {
        try { datei = aktionen.lokaleDatei(e) { anteil = it } }
        catch (x: Exception) { if (x is kotlinx.coroutines.CancellationException) throw x; fehler = x.message ?: "Bild konnte nicht geladen werden." }
    }
    LaunchedEffect(aktiv) { if (!aktiv) { mass = 1f; versatz = Offset.Zero } }
    LaunchedEffect(mass, aktiv) { if (aktiv) zoom(mass > 1.01f) }

    val zustand = rememberTransformableState { z, verschub, _ ->
        mass = (mass * z).coerceIn(1f, 6f)
        versatz = if (mass <= 1.01f) Offset.Zero else versatz + verschub
    }
    Box(Modifier.fillMaxSize()
        .pointerInput(e.schluessel) {
            detectTapGestures(onTap = { tipp() }, onDoubleTap = {
                if (mass > 1.01f) { mass = 1f; versatz = Offset.Zero } else mass = 2.5f
            })
        }
        .transformable(zustand, canPan = { mass > 1.01f }),
        contentAlignment = Alignment.Center) {
        when {
            fehler != null -> Text(fehler!!, color = Color.White, modifier = Modifier.padding(24.dp))
            datei == null -> if (anteil >= 0f) CircularProgressIndicator(progress = { anteil }, color = Color.White)
                else CircularProgressIndicator(color = Color.White)
            else -> AsyncImage(datei, e.name, contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    scaleX = mass; scaleY = mass; translationX = versatz.x; translationY = versatz.y
                })
        }
    }
}
