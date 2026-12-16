package app.schiefer.files.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.schiefer.files.data.Art
import app.schiefer.files.data.Eintrag
import app.schiefer.files.data.Format
import app.schiefer.files.data.Quelle
import app.schiefer.files.data.Speicher
import coil.compose.AsyncImage
import coil.decode.VideoFrameDecoder
import coil.request.ImageRequest
import java.io.File

fun symbol(art: Art): Pair<ImageVector, Color> = when (art) {
    Art.ORDNER -> Icons.Outlined.Folder to Farbe.Akzent
    Art.BILD -> Icons.Outlined.Image to Farbe.Orange
    Art.VIDEO -> Icons.Outlined.Videocam to Farbe.Rot
    Art.MUSIK -> Icons.Outlined.MusicNote to Farbe.Lila
    Art.PDF -> Icons.Outlined.PictureAsPdf to Farbe.Rot
    Art.TEXT -> Icons.Outlined.Description to Farbe.Blau
    Art.TABELLE -> Icons.Outlined.TableChart to Farbe.Gruen
    Art.FOLIE -> Icons.Outlined.Slideshow to Farbe.Himbeere
    Art.ARCHIV -> Icons.Outlined.FolderZip to Farbe.Gedaempft
    Art.APP -> Icons.Outlined.Android to Farbe.Gruen
    Art.SONSTIGES -> Icons.AutoMirrored.Outlined.InsertDriveFile to Farbe.Gedaempft
}

fun untertitel(e: Eintrag): String =
    if (e.ordner) Format.zeit(e.geaendert)
    else listOf(Format.zeit(e.geaendert), Format.groesse(e.groesse)).filter { it.isNotEmpty() }.joinToString(" · ")

/**
 * Hintergrund der Unterseiten: Anthrazit mit Feder-Schimmer, der wie auf der Startseite
 * weich nach unten ausläuft (keine harte Kante unter dem Kopf).
 */
@Composable
fun SchimmerGrund(inhalt: @Composable BoxScope.() -> Unit) {
    // Im hellen Design liegt oben Schiefer unter dem Schimmer, damit die weiße Schrift lesbar bleibt.
    val grundHoehe = with(androidx.compose.ui.platform.LocalDensity.current) { 300.dp.toPx() }
    val grund = if (Farbe.dunkel) Modifier else Modifier.background(androidx.compose.ui.graphics.Brush.verticalGradient(
        0f to Farbe.KopfGrund, 0.55f to Farbe.KopfGrund, 1f to Farbe.KopfGrund.copy(alpha = 0f), startY = 0f, endY = grundHoehe))
    Box(Modifier.fillMaxSize().background(Farbe.Hintergrund).then(grund).federSchimmer(360.dp), content = inhalt)
}

/** Kopfleiste ohne eigene Fläche mit Zurück-Pfeil. Liegt immer auf [SchimmerGrund]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Kopf(titel: String, zurueck: (() -> Unit)?, aktionen: @Composable RowScope.() -> Unit = {}) {
    Box { TopAppBar(
        title = { Text(titel, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        navigationIcon = {
            if (zurueck != null) IconButton(onClick = zurueck) {
                Icon(Icons.Outlined.ArrowBackIosNew, "Zurück", modifier = Modifier.size(20.dp))
            }
        },
        actions = aktionen,
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = Color.Transparent, scrolledContainerColor = Color.Transparent, titleContentColor = Color.White,
            navigationIconContentColor = Color.White, actionIconContentColor = Color.White,
        ),
    ) }
}

@Composable
fun Vorschau(e: Eintrag, groesse: Int, modifier: Modifier = Modifier, ordnerNr: Int = -1) {
    val ctx = LocalContext.current
    val (icon, grund) = symbol(e.art)
    // Ordner in einer Liste wechseln durch die vier Feder-Farben.
    val bunt = e.ordner && ordnerNr >= 0
    val farbe = if (bunt) Farbe.ordnerBunt(ordnerNr) else grund
    val zeigeBild = (e.art == Art.BILD || e.art == Art.VIDEO) &&
        (e.quelle == Quelle.HANDY || (e.art == Art.BILD && e.groesse < 15L * 1024 * 1024))
    Box(modifier.size(groesse.dp).clip(RoundedCornerShape(10.dp)).background(farbe.copy(alpha = if (bunt) 0.18f else 0.10f)),
        contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = farbe, modifier = Modifier.size((groesse * 0.55f).dp))
        if (zeigeBild) {
            val anfrage = remember(e.schluessel) {
                val b = ImageRequest.Builder(ctx).crossfade(true).size(groesse * 3)
                if (e.quelle == Quelle.HANDY) {
                    b.data(File(e.pfad))
                    if (e.art == Art.VIDEO) b.decoderFactory(VideoFrameDecoder.Factory())
                } else {
                    val h = Speicher.von(ctx).hidrive.value
                    if (h != null) {
                        val (adresse, kopf) = h.vorschau(e.pfad, groesse * 3)
                        b.data(adresse)
                        kopf.forEach { (k, v) -> b.addHeader(k, v) }
                    }
                }
                b.build()
            }
            AsyncImage(anfrage, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Zeile(
    e: Eintrag, ausgewaehlt: Boolean, auswahlModus: Boolean,
    tippen: () -> Unit, lange: () -> Unit, menue: (() -> Unit)?, zusatz: String? = null, ordnerNr: Int = -1,
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 3.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (ausgewaehlt) Farbe.Hell else if (Farbe.dunkel) Color.Transparent else Farbe.Karte)
            .combinedClickable(onClick = tippen, onLongClick = lange)
            .padding(start = 10.dp, top = 8.dp, bottom = 8.dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            Vorschau(e, 40, ordnerNr = ordnerNr)
            if (ausgewaehlt) Haken(Modifier.align(Alignment.BottomEnd).offset(4.dp, 4.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(e.name, fontWeight = FontWeight.SemiBold, fontSize = 14.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val u = zusatz ?: untertitel(e)
            if (u.isNotEmpty()) Text(u, fontSize = 12.sp, color = Farbe.Gedaempft, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (menue != null && !auswahlModus) IconButton(onClick = menue) {
            Icon(Icons.Outlined.MoreVert, "Mehr", tint = Farbe.Gedaempft)
        } else Spacer(Modifier.width(12.dp))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Kachel(e: Eintrag, ausgewaehlt: Boolean, tippen: () -> Unit, lange: () -> Unit) {
    Box(Modifier.aspectRatio(1f).padding(1.5.dp).clip(RoundedCornerShape(4.dp))
        .then(if (ausgewaehlt) Modifier.border(3.dp, Farbe.Akzent, RoundedCornerShape(4.dp)) else Modifier)
        .combinedClickable(onClick = tippen, onLongClick = lange)) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            Vorschau(e, maxWidth.value.toInt(), Modifier.fillMaxSize())
        }
        if (e.art != Art.BILD && e.art != Art.VIDEO) {
            Text(e.name, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth()
                    .background(Farbe.Flaeche.copy(alpha = 0.85f)).padding(4.dp))
        }
        if (e.art == Art.VIDEO) Icon(Icons.Outlined.PlayCircle, null, tint = Color.White,
            modifier = Modifier.align(Alignment.Center).size(30.dp))
        if (ausgewaehlt) Haken(Modifier.align(Alignment.TopEnd).padding(6.dp))
    }
}

@Composable
fun Haken(modifier: Modifier = Modifier) {
    Box(modifier.size(22.dp).clip(CircleShape).background(Farbe.Schiefer).border(2.dp, Color.White, CircleShape),
        contentAlignment = Alignment.Center) {
        Icon(Icons.Outlined.Check, null, tint = Color.White, modifier = Modifier.size(14.dp))
    }
}

@Composable
fun Abschnitt(icon: ImageVector, titel: String, rechts: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 8.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = Farbe.Akzent, modifier = Modifier.size(19.dp))
        Spacer(Modifier.width(7.dp))
        Text(titel, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = Farbe.Text2, modifier = Modifier.weight(1f))
        rechts()
    }
}

@Composable
fun Leer(text: String, icon: ImageVector = Icons.Outlined.FolderOpen) {
    Column(Modifier.fillMaxWidth().padding(top = 80.dp, start = 32.dp, end = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, tint = Farbe.Linie, modifier = Modifier.size(64.dp))
        Spacer(Modifier.height(12.dp))
        Text(text, color = Farbe.Gedaempft, fontSize = 15.sp)
    }
}

@Composable
fun Laden() {
    Box(Modifier.fillMaxWidth().padding(top = 80.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(color = Farbe.Akzent)
    }
}

@Composable
fun FehlerKarte(text: String, nochmal: (() -> Unit)? = null) {
    Column(Modifier.fillMaxWidth().padding(24.dp).clip(RoundedCornerShape(14.dp)).background(Farbe.Karte).padding(18.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(Icons.Outlined.CloudOff, null, tint = Farbe.Gedaempft, modifier = Modifier.size(40.dp))
        Spacer(Modifier.height(8.dp))
        Text(text, color = Farbe.Text, fontSize = 14.sp)
        if (nochmal != null) TextButton(onClick = nochmal) { Text("Nochmal versuchen") }
    }
}

@Composable
fun TextDialog(titel: String, start: String, knopf: String, ok: (String) -> Unit, abbrechen: () -> Unit) {
    var text by remember { mutableStateOf(start) }
    AlertDialog(
        onDismissRequest = abbrechen,
        title = { Text(titel) },
        text = { OutlinedTextField(text, { text = it }, singleLine = true, modifier = Modifier.fillMaxWidth()) },
        confirmButton = { TextButton(onClick = { ok(text.trim()) }, enabled = text.isNotBlank()) { Text(knopf) } },
        dismissButton = { TextButton(onClick = abbrechen) { Text("Abbrechen") } },
        containerColor = Farbe.Flaeche,
    )
}

/** Lässt einen Dialog wirklich den ganzen Bildschirm füllen (sonst rutscht er unter den Rand). */
@Composable
fun GanzerBildschirm() {
    val fenster = (androidx.compose.ui.platform.LocalView.current.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
    SideEffect {
        fenster?.setLayout(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT)
        fenster?.setGravity(android.view.Gravity.TOP)
        fenster?.setDimAmount(0f)
    }
}

/** Ganzseitige Ansichten über der App, im selben Fenster (Dialogfenster sitzen auf manchen Handys zu tief). */
object Schichten {
    class Schicht(val inhalt: @Composable () -> Unit, val zurueck: () -> Unit)
    val liste = mutableStateListOf<Schicht>()
}

@Composable
fun Vollbild(zurueck: () -> Unit, inhalt: @Composable () -> Unit) {
    val aktuell by rememberUpdatedState(inhalt)
    val weg by rememberUpdatedState(zurueck)
    DisposableEffect(Unit) {
        val s = Schichten.Schicht({ aktuell() }, { weg() })
        Schichten.liste.add(s)
        onDispose { Schichten.liste.remove(s) }
    }
}

@Composable
fun SchichtenAnzeige() {
    Schichten.liste.forEach { s ->
        key(s) {
            androidx.activity.compose.BackHandler { s.zurueck() }
            Box(Modifier.fillMaxSize()) { s.inhalt() }
        }
    }
}
