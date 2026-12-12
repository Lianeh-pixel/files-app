package app.schiefer.files.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.schiefer.files.data.Eintrag
import app.schiefer.files.data.Format
import app.schiefer.files.data.Handy
import app.schiefer.files.data.Kategorie
import app.schiefer.files.data.Papierkorb
import app.schiefer.files.data.Speicher
import app.schiefer.files.sync.Abgleich
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class Ziel(
    val kategorie: (Kategorie) -> Unit,
    val ordner: (Eintrag) -> Unit,
    val suche: () -> Unit,
    val einstellungen: () -> Unit,
    val aufraeumen: () -> Unit,
    val papierkorb: () -> Unit,
)

@Composable
fun StartBildschirm(ziel: Ziel, aufruf: Int) {
    val ctx = LocalContext.current
    val sp = remember { Speicher.von(ctx) }
    val h by sp.hidrive.collectAsState()
    val abgleich by sp.abgleich.collectAsState()
    val favoriten by sp.favoriten.collectAsState()
    val laeuft by Abgleich.laeuft.collectAsState()
    val ausgeblendet by sp.ausgeblendet.collectAsState()
    val symbole by sp.symbole.collectAsState()
    var anpassen by remember { mutableStateOf<String?>(null) }

    var musikDa by remember { mutableStateOf(false) }
    var hidriveOrdner by remember { mutableStateOf<List<Eintrag>?>(null) }
    var hidriveFehler by remember { mutableStateOf<String?>(null) }
    var downloads by remember { mutableIntStateOf(0) }
    var frei by remember { mutableLongStateOf(0L) }
    var aufraeumbar by remember { mutableLongStateOf(-1L) }
    var imKorb by remember { mutableIntStateOf(0) }

    LaunchedEffect(aufruf) {
        withContext(Dispatchers.IO) {
            musikDa = runCatching { Handy.musik(ctx).isNotEmpty() }.getOrDefault(false)
            downloads = Handy.anzahlDateien(Handy.downloads)
            frei = Handy.freierSpeicher()
            imKorb = Papierkorb.von(ctx).alle().size
            aufraeumbar = runCatching {
                val cache = Handy.groesseRekursiv(ctx.cacheDir)
                val grenze = System.currentTimeMillis() - 90L * 24 * 3600 * 1000
                val alt = Handy.downloads.walkTopDown().filter { it.isFile && it.lastModified() < grenze }.sumOf { it.length() }
                cache + alt
            }.getOrDefault(0L)
        }
    }
    LaunchedEffect(h, aufruf) {
        val hd = h ?: run { hidriveOrdner = null; return@LaunchedEffect }
        hidriveFehler = null
        try {
            hidriveOrdner = withContext(Dispatchers.IO) { hd.liste("/").filter { it.ordner } }
            hidriveFehler = null
            sp.hidriveOrdnerNamen = hidriveOrdner!!.map { it.name }
        }
        catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; hidriveFehler = app.schiefer.files.data.fehlerText(e) }
    }

    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().background(Farbe.Hintergrund).verticalScroll(rememberScrollState())) {
        // Farbiger Kopf mit Suchfeld
        Box {
            Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Farbe.Schiefer2, Farbe.Schiefer)))
                .statusBarsPadding().padding(start = 18.dp, end = 8.dp, top = 8.dp, bottom = 46.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(Color.White.copy(alpha = 0.18f)),
                        contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.Folder, null, tint = Color.White, modifier = Modifier.size(22.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    Text("Files", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    IconButton(onClick = ziel.einstellungen) { Icon(Icons.Outlined.Settings, "Einstellungen", tint = Color.White) }
                }
            }
        }
        Row(Modifier.padding(horizontal = 16.dp).offset(y = (-28).dp).fillMaxWidth()
            .shadow(4.dp, RoundedCornerShape(14.dp)).clip(RoundedCornerShape(14.dp)).background(Farbe.Feld)
            .clickable(onClick = ziel.suche).padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Search, null, tint = Farbe.Gedaempft, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Text(if (h != null) "Suchen auf Handy und HiDrive" else "Suchen auf dem Handy", color = Farbe.Gedaempft, fontSize = 15.sp)
        }

        Column(Modifier.padding(horizontal = 16.dp).offset(y = (-14).dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            // Zeile 1: Handy-Kategorien
            Abschnitt(Icons.Outlined.PhoneAndroid, "Handy")
            val handyKacheln = buildList {
                add(Triple(Icons.Outlined.Description, "Dokumente", Farbe.Blau) to Kategorie.DOKUMENTE)
                add(Triple(Icons.Outlined.Image, "Bilder", Farbe.Orange) to Kategorie.BILDER)
                add(Triple(Icons.Outlined.Videocam, "Videos", Farbe.Rot) to Kategorie.VIDEOS)
                if (musikDa) add(Triple(Icons.Outlined.MusicNote, "Musik", Farbe.Lila) to Kategorie.MUSIK)
            }
            handyKacheln.chunked(3).forEach { reihe ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    reihe.forEach { (t, k) -> KategorieKachel(t.first, t.second, t.third) { ziel.kategorie(k) } }
                    repeat(3 - reihe.size) { Spacer(Modifier.weight(1f)) }
                }
            }

            if (favoriten.isNotEmpty()) {
                Abschnitt(Icons.Outlined.StarOutline, "Favoriten")
                sp.favoritenEintraege().forEach { f ->
                    Zeile(f, false, false, tippen = { ziel.ordner(f) }, lange = {}, menue = null,
                        zusatz = if (f.quelle == app.schiefer.files.data.Quelle.HIDRIVE) "HiDrive" else "Handy")
                }
            }

            // Zeile 2: HiDrive
            Abschnitt(Icons.Outlined.Cloud, "HiDrive")
            when {
                h == null -> Karte(Icons.Outlined.CloudQueue, "HiDrive verbinden", "Deine HiDrive-Ordner hier anzeigen", ziel.einstellungen)
                hidriveFehler != null -> Karte(Icons.Outlined.CloudOff, "HiDrive nicht erreichbar", hidriveFehler!!, ziel.einstellungen)
                hidriveOrdner == null -> Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(26.dp), color = Farbe.Akzent, strokeWidth = 2.5.dp)
                }
                else -> {
                    hidriveOrdner!!.filter { it.name !in ausgeblendet }.chunked(3).forEach { paar ->
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            paar.forEach { o -> HiDriveOrdner(o, o.name in abgleich, symbole[o.name], Modifier.weight(1f),
                                lange = { anpassen = o.name }) { ziel.ordner(o) } }
                            repeat(3 - paar.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }

            // Zeile 3: Handy
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OrtKachel(Icons.Outlined.Download, "Downloads", Format.anzahl(downloads, "Datei", "Dateien"), Modifier.weight(1f)) {
                    ziel.ordner(Handy.eintrag(Handy.downloads))
                }
                OrtKachel(Icons.Outlined.PhoneAndroid, "Handy-Speicher", "${Format.groesse(frei)} frei", Modifier.weight(1f)) {
                    ziel.ordner(Handy.eintrag(Handy.wurzel))
                }
            }
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Farbe.Karte).clickable(onClick = ziel.aufraeumen).padding(12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(40.dp).clip(RoundedCornerShape(11.dp)).background(Farbe.Schiefer), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.CleaningServices, null, tint = Color.White, modifier = Modifier.size(22.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Aufräumen", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Text(if (aufraeumbar > 0) "${Format.groesse(aufraeumbar)} lassen sich freigeben" else "Speicher freigeben",
                        fontSize = 12.sp, color = Farbe.Gedaempft)
                }
                Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = Farbe.Gedaempft)
            }
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(onClick = ziel.papierkorb).padding(horizontal = 6.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Delete, null, tint = Farbe.Gedaempft, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Text("Papierkorb", color = Farbe.Gedaempft, fontSize = 14.sp, modifier = Modifier.weight(1f))
                Text(Format.anzahl(imKorb, "Eintrag", "Einträge"), color = Farbe.Gedaempft, fontSize = 12.sp)
            }
            Spacer(Modifier.navigationBarsPadding().height(88.dp))
        }
    }
    ScanKnopf(null, Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(18.dp)) { m ->
        android.widget.Toast.makeText(ctx, m, android.widget.Toast.LENGTH_LONG).show()
    }
    }
    anpassen?.let { OrdnerAnpassen(it) { anpassen = null } }
}

@Composable
private fun RowScope.KategorieKachel(icon: ImageVector, text: String, farbe: Color, klick: () -> Unit) {
    Column(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(Farbe.Karte).clickable(onClick = klick)
        .padding(top = 16.dp, bottom = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(60.dp).clip(RoundedCornerShape(16.dp)).background(farbe.copy(alpha = 0.10f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = farbe, modifier = Modifier.size(34.dp))
        }
        Spacer(Modifier.height(8.dp))
        Text(text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun HiDriveOrdner(o: Eintrag, abgleich: Boolean, symbol: Pair<String, Int>?, modifier: Modifier, lange: () -> Unit, klick: () -> Unit) {
    val (icon, farbe) = ordnerSymbol(symbol)
    Box(modifier.clip(RoundedCornerShape(14.dp)).background(Farbe.Karte).combinedClickable(onClick = klick, onLongClick = lange)) {
        Column(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 12.dp, start = 4.dp, end = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(60.dp).clip(RoundedCornerShape(16.dp)).background(farbe.copy(alpha = 0.10f)), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = farbe, modifier = Modifier.size(34.dp))
            }
            Spacer(Modifier.height(8.dp))
            Text(o.name, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (abgleich) Icon(Icons.Outlined.Sync, "abgeglichen", tint = Farbe.Akzent,
            modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).size(16.dp))
    }
}

@Composable
private fun OrtKachel(icon: ImageVector, titel: String, unter: String, modifier: Modifier, klick: () -> Unit) {
    Row(modifier.clip(RoundedCornerShape(14.dp)).background(Farbe.Hell).clickable(onClick = klick).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = Farbe.Akzent, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(10.dp))
        Column {
            Text(titel, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
            Text(unter, fontSize = 11.5.sp, color = Farbe.Gedaempft)
        }
    }
}

@Composable
private fun Karte(icon: ImageVector, titel: String, unter: String, klick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Farbe.Karte).clickable(onClick = klick).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = Farbe.Akzent, modifier = Modifier.size(28.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(titel, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            Text(unter, fontSize = 12.sp, color = Farbe.Gedaempft, maxLines = 2)
        }
        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = Farbe.Gedaempft)
    }
}
