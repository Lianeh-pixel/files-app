package app.schiefer.files.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.schiefer.files.data.Aktionen
import app.schiefer.files.data.Eintrag
import app.schiefer.files.data.Handy
import app.schiefer.files.data.Quelle
import app.schiefer.files.data.Speicher
import kotlinx.coroutines.launch

/** Auswahl eines Zielordners auf dem Handy oder auf HiDrive. */
@Composable
fun ZielWahl(verschieben: Boolean, abbrechen: () -> Unit, titel: String? = null, knopf: String? = null, gewaehlt: (Quelle, String) -> Unit) {
    val ctx = LocalContext.current
    val aktionen = remember { Aktionen(ctx) }
    val angemeldet = Speicher.von(ctx).hidrive.collectAsState().value != null
    var quelle by remember { mutableStateOf<Quelle?>(null) }
    var pfad by remember { mutableStateOf("") }
    var ordner by remember { mutableStateOf<List<Eintrag>?>(null) }
    var fehler by remember { mutableStateOf<String?>(null) }
    var neu by remember { mutableIntStateOf(0) }
    var neuerOrdner by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(quelle, pfad, neu) {
        val q = quelle ?: return@LaunchedEffect
        ordner = null; fehler = null
        try { ordner = aktionen.liste(q, pfad).filter { it.ordner } } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; fehler = e.message; ordner = emptyList() }
    }

    fun hoch() {
        val q = quelle ?: return abbrechen()
        val wurzel = if (q == Quelle.HANDY) Handy.wurzel.absolutePath else "/"
        if (pfad == wurzel) { quelle = null; return }
        pfad = pfad.substringBeforeLast('/').ifEmpty { "/" }
    }

    // Zurück geht erst eine Ebene hoch und schließt die Auswahl nur ganz oben.
    Vollbild(zurueck = { if (quelle == null) abbrechen() else hoch() }) {
        Surface(Modifier.fillMaxSize(), color = Farbe.Hintergrund) {
            Column {
                Kopf(titel ?: if (verschieben) "Verschieben nach" else "Kopieren nach", { if (quelle == null) abbrechen() else hoch() }) {
                    if (quelle != null) IconButton(onClick = { neuerOrdner = true }) { Icon(Icons.Outlined.CreateNewFolder, "Neuer Ordner") }
                }
                if (quelle == null) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Ort(Icons.Outlined.PhoneAndroid, "Handy-Speicher") { quelle = Quelle.HANDY; pfad = Handy.wurzel.absolutePath }
                        if (angemeldet) Ort(Icons.Outlined.Cloud, "HiDrive") { quelle = Quelle.HIDRIVE; pfad = "/" }
                    }
                } else {
                    val anzeige = if (quelle == Quelle.HANDY) "Handy" + pfad.removePrefix(Handy.wurzel.absolutePath) else "HiDrive$pfad"
                    Text(anzeige.trimEnd('/').replace("/", " › "), fontSize = 12.5.sp, color = Farbe.Gedaempft,
                        modifier = Modifier.fillMaxWidth().background(Farbe.Hell).padding(horizontal = 16.dp, vertical = 10.dp))
                    Box(Modifier.weight(1f)) {
                        // Feste Kopien: die Liste darf sich nicht unter der Anzeige wegändern.
                        val o = ordner
                        val f = fehler
                        when {
                            o == null -> Laden()
                            f != null -> FehlerKarte(f) { neu++ }
                            o.isEmpty() -> Leer("Keine Unterordner")
                            else -> LazyColumn(contentPadding = PaddingValues(vertical = 6.dp)) {
                                items(o, key = { it.pfad }) { e ->
                                    Zeile(e, false, false, tippen = { pfad = e.pfad }, lange = {}, menue = null)
                                }
                            }
                        }
                    }
                    Surface(color = Farbe.Flaeche, shadowElevation = 8.dp) {
                        Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            OutlinedButton(onClick = abbrechen, Modifier.weight(1f)) { Text("Abbrechen") }
                            Button(onClick = { gewaehlt(quelle!!, pfad) }, Modifier.weight(1f),
                                colors = ButtonDefaults.buttonColors(containerColor = Farbe.Schiefer, contentColor = Color.White)) {
                                Text(knopf ?: if (verschieben) "Hierher verschieben" else "Hierher kopieren")
                            }
                        }
                    }
                }
            }
        }
    }

    if (neuerOrdner) TextDialog("Neuer Ordner", "", "Anlegen", ok = { n ->
        neuerOrdner = false
        scope.launch {
            runCatching { aktionen.ordnerAnlegen(quelle!!, pfad, n) }
            neu++
        }
    }, abbrechen = { neuerOrdner = false })
}

@Composable
private fun Ort(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, klick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Farbe.Karte).clickable(onClick = klick).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = Farbe.Akzent)
        Spacer(Modifier.width(14.dp))
        Text(text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
    }
}
