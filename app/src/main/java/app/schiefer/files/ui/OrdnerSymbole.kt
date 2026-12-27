package app.schiefer.files.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.schiefer.files.data.Speicher

/** Auswahl an Symbolen für Ordner. */
val ordnerSymbole: List<Pair<String, ImageVector>> = listOf(
    "ordner" to Icons.Outlined.Folder,
    "dokument" to Icons.Outlined.Description,
    "schreiben" to Icons.Outlined.EditNote,
    "aufnahme" to Icons.Outlined.Mic,
    "foto" to Icons.Outlined.PhotoCamera,
    "bild" to Icons.Outlined.Image,
    "video" to Icons.Outlined.Movie,
    "musik" to Icons.Outlined.MusicNote,
    "buch" to Icons.AutoMirrored.Outlined.MenuBook,
    "schule" to Icons.Outlined.School,
    "arbeit" to Icons.Outlined.Work,
    "haus" to Icons.Outlined.Home,
    "geld" to Icons.Outlined.Euro,
    "rechnung" to Icons.Outlined.Receipt,
    "reise" to Icons.Outlined.Flight,
    "essen" to Icons.Outlined.Restaurant,
    "herz" to Icons.Outlined.FavoriteBorder,
    "stern" to Icons.Outlined.StarOutline,
    "familie" to Icons.Outlined.People,
    "gesundheit" to Icons.Outlined.LocalHospital,
    "auto" to Icons.Outlined.DirectionsCar,
    "tier" to Icons.Outlined.Pets,
    "garten" to Icons.Outlined.LocalFlorist,
    "schloss" to Icons.Outlined.Lock,
)

val ordnerFarben: List<Color> get() = listOf(
    Farbe.Petrol, Farbe.FederGruen, Farbe.FederHimbeere, Farbe.Ocker, Color(0xFF1E2D4A), Color(0xFF4A6274),
)

fun ordnerSymbol(eintrag: Pair<String, Int>?): Pair<ImageVector, Color> {
    val icon = ordnerSymbole.firstOrNull { it.first == eintrag?.first }?.second ?: Icons.Outlined.Folder
    val farbe = ordnerFarben.getOrElse(eintrag?.second ?: 5) { Color(0xFF4A6274) }
    return icon to farbe
}

/** Unteres Fenster zum Anpassen eines HiDrive-Ordners auf der Startseite. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun OrdnerAnpassen(name: String, schliessen: () -> Unit) {
    val sp = Speicher.von(LocalContext.current)
    val symbole by sp.symbole.collectAsState()
    val ausgeblendet by sp.ausgeblendet.collectAsState()
    val abgleich by sp.abgleich.collectAsState()
    val aktuell = symbole[name] ?: ("ordner" to 5)
    ModalBottomSheet(onDismissRequest = schliessen, containerColor = Farbe.Flaeche) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val (i, f) = ordnerSymbol(aktuell)
                Box(Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(f.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
                    Icon(i, null, tint = f, modifier = Modifier.size(26.dp))
                }
                Spacer(Modifier.width(12.dp))
                Text(name, fontWeight = FontWeight.Bold, fontSize = 17.sp, modifier = Modifier.weight(1f))
            }
            // Nicht ausgewählte Ordner stehen ohnehin nicht auf der Startseite.
            if (name in abgleich) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Farbe.Hintergrund).padding(horizontal = 14.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text("Auf der Startseite zeigen", fontSize = 14.5.sp, modifier = Modifier.weight(1f))
                Switch(name !in ausgeblendet, { sp.startseiteSetzen(name, it) },
                    colors = SwitchDefaults.colors(checkedTrackColor = Farbe.Schiefer2, checkedThumbColor = Color.White))
            }
            Text("Symbol", fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = Farbe.Gedaempft)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ordnerSymbole.forEach { (k, icon) ->
                    val an = k == aktuell.first
                    Box(Modifier.size(46.dp).clip(RoundedCornerShape(12.dp))
                        .background(if (an) ordnerFarben.getOrElse(aktuell.second) { ordnerFarben.last() }.copy(alpha = 0.15f) else Farbe.Hintergrund)
                        .then(if (an) Modifier.border(2.dp, ordnerFarben.getOrElse(aktuell.second) { ordnerFarben.last() }, RoundedCornerShape(12.dp)) else Modifier)
                        .clickable { sp.symbolSetzen(name, k, aktuell.second) }, contentAlignment = Alignment.Center) {
                        Icon(icon, null, tint = if (an) ordnerFarben.getOrElse(aktuell.second) { ordnerFarben.last() } else Farbe.Text2, modifier = Modifier.size(24.dp))
                    }
                }
            }
            Text("Farbe", fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = Farbe.Gedaempft)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ordnerFarben.forEachIndexed { n, c ->
                    val an = n == aktuell.second
                    Box(Modifier.size(34.dp).clip(CircleShape).background(c)
                        .then(if (an) Modifier.border(3.dp, Color.White, CircleShape).border(5.dp, c.copy(alpha = 0.4f), CircleShape) else Modifier)
                        .clickable { sp.symbolSetzen(name, aktuell.first, n) }, contentAlignment = Alignment.Center) {
                        if (an) Icon(Icons.Outlined.Check, null, tint = Color.White, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}
