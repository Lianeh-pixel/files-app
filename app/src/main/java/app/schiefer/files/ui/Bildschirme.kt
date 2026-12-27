package app.schiefer.files.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.schiefer.files.data.*
import app.schiefer.files.sync.Abgleich
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// ---------- Ordner ----------

@Composable
fun OrdnerBildschirm(quelle: Quelle, pfad: String, zurueck: () -> Unit, oeffnen: (Eintrag) -> Unit) {
    val ctx = LocalContext.current
    val aktionen = remember { Aktionen(ctx) }
    val titel = when {
        quelle == Quelle.HANDY && pfad == Handy.wurzel.absolutePath -> "Handy-Speicher"
        quelle == Quelle.HIDRIVE && pfad == "/" -> "HiDrive"
        else -> pfad.trimEnd('/').substringAfterLast('/')
    }
    val abgeglichen = quelle == Quelle.HIDRIVE && Abgleich.lokalerPfad(ctx, pfad) != null
    DateiBildschirm(
        titel = titel, zurueck = zurueck, ladeSchluessel = "$quelle|$pfad",
        laden = { aktionen.liste(quelle, pfad) },
        ordnerOeffnen = oeffnen,
        neuerOrdnerIn = quelle to pfad,
        sortierbar = true,
        // Pfadzeile unten am Bildschirmrand (Lias Wunsch 16.12.), im Dunkeln milchig, im Hellen auf hellem Grau.
        unten = {
            val anzeige = if (quelle == Quelle.HANDY) "Handy" + pfad.removePrefix(Handy.wurzel.absolutePath) else "HiDrive" + pfad
            val schrift = if (Farbe.dunkel) Color.White else Farbe.Text2
            Row(Modifier.padding(horizontal = 12.dp).padding(top = 4.dp, bottom = 8.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp))
                .background(if (Farbe.dunkel) Color.White.copy(alpha = 0.10f) else Farbe.Hell).padding(horizontal = 14.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(if (quelle == Quelle.HIDRIVE) Icons.Outlined.Cloud else Icons.Outlined.PhoneAndroid, null,
                    tint = schrift, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                Text(anzeige.trimEnd('/').replace("/", " › "), fontSize = 12.5.sp, color = schrift, maxLines = 1, modifier = Modifier.weight(1f))
                if (abgeglichen) {
                    Icon(Icons.Outlined.Sync, null, tint = schrift.copy(alpha = 0.85f), modifier = Modifier.size(14.dp))
                    Text(" abgeglichen", fontSize = 12.5.sp, color = schrift.copy(alpha = 0.85f))
                }
            }
        },
    )
}

// ---------- Kategorie ----------

@Composable
fun KategorieBildschirm(k: Kategorie, zurueck: () -> Unit, oeffnen: (Eintrag) -> Unit) {
    val ctx = LocalContext.current
    DateiBildschirm(
        titel = k.titel, zurueck = zurueck, ladeSchluessel = k,
        laden = { withContext(Dispatchers.IO) { Handy.kategorie(ctx, k) } },
        ordnerOeffnen = oeffnen,
        leerText = "Keine ${k.titel} gefunden",
        zusatz = { e -> listOf(Format.zeit(e.geaendert), Format.groesse(e.groesse), e.pfad.substringBeforeLast('/').substringAfterLast('/'))
            .filter { it.isNotEmpty() }.joinToString(" · ") },
    )
}

// ---------- Suche ----------

@Composable
fun SucheBildschirm(zurueck: () -> Unit, oeffnen: (Eintrag) -> Unit) {
    val ctx = LocalContext.current
    val sp = remember { Speicher.von(ctx) }
    var text by remember { mutableStateOf("") }
    var frage by remember { mutableStateOf("") }
    val fokus = remember { FocusRequester() }
    LaunchedEffect(text) { delay(450); frage = text.trim() }
    LaunchedEffect(Unit) { fokus.requestFocus() }
    DateiBildschirm(
        titel = "Suchen", zurueck = zurueck, ladeSchluessel = frage,
        laden = {
            if (frage.length < 2) emptyList() else withContext(Dispatchers.IO) {
                val handy = Handy.suche(ctx, frage)
                val hd = sp.hidrive.value?.let { h -> runCatching { HiDriveSuche.suchen(h, frage) }.getOrDefault(emptyList()) } ?: emptyList()
                hd + handy
            }
        },
        ordnerOeffnen = oeffnen,
        leerText = if (frage.length < 2) "Mindestens 2 Buchstaben eingeben" else "Nichts gefunden",
        zusatz = { e -> (if (e.quelle == Quelle.HIDRIVE) "HiDrive" else "Handy") + " · " +
            (if (e.quelle == Quelle.HIDRIVE) e.pfad.substringBeforeLast('/').ifEmpty { "/" }
             else e.pfad.substringBeforeLast('/').removePrefix(Handy.wurzel.absolutePath).ifEmpty { "/" }) },
        oben = {
            OutlinedTextField(text, { text = it }, singleLine = true,
                placeholder = { Text(if (sp.hidrive.value != null) "Auf Handy und HiDrive suchen" else "Auf dem Handy suchen") },
                leadingIcon = { Icon(Icons.Outlined.Search, null) },
                trailingIcon = { if (text.isNotEmpty()) IconButton(onClick = { text = "" }) { Icon(Icons.Outlined.Close, "Leeren") } },
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(focusedContainerColor = Farbe.Feld, unfocusedContainerColor = Farbe.Feld,
                    focusedBorderColor = Farbe.Akzent),
                modifier = Modifier.fillMaxWidth().padding(12.dp).focusRequester(fokus))
        },
    )
}

/** Sucht auf HiDrive Ordner für Ordner (Ergebnisse werden pro Sitzung zwischengespeichert). */
object HiDriveSuche {
    private val zwischenspeicher = HashMap<String, List<Eintrag>>()
    private var benutzer = ""
    private var zeit = 0L

    fun suchen(h: HiDrive, frage: String): List<Eintrag> {
        if (h.benutzer != benutzer || System.currentTimeMillis() - zeit > 10 * 60 * 1000) {
            zwischenspeicher.clear(); benutzer = h.benutzer; zeit = System.currentTimeMillis()
        }
        val treffer = ArrayList<Eintrag>()
        val offen = ArrayDeque(listOf("/"))
        var abfragen = 0
        while (offen.isNotEmpty() && abfragen < 400 && treffer.size < 200) {
            val p = offen.removeFirst()
            val inhalt = zwischenspeicher[p] ?: h.liste(p).also { zwischenspeicher[p] = it; abfragen++ }
            for (e in inhalt) {
                if (e.name.contains(frage, ignoreCase = true)) treffer += e
                if (e.ordner) offen += e.pfad
            }
        }
        return treffer
    }
}

// ---------- Papierkorb ----------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PapierkorbBildschirm(zurueck: () -> Unit) {
    val ctx = LocalContext.current
    val korb = remember { Papierkorb.von(ctx) }
    val sp = remember { Speicher.von(ctx) }
    val aktionen = remember { Aktionen(ctx) }
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var liste by remember { mutableStateOf<List<Geloescht>?>(null) }
    var neu by remember { mutableIntStateOf(0) }
    var leerenFragen by remember { mutableStateOf(false) }
    var gewaehlt by remember { mutableStateOf<Geloescht?>(null) }

    LaunchedEffect(neu) { liste = withContext(Dispatchers.IO) { korb.aufraeumen(sp.hidrive.value); korb.alle() } }

    SchimmerGrund {
    Scaffold(containerColor = Color.Transparent, snackbarHost = { SnackbarHost(snackbar) }, topBar = {
        Kopf("Papierkorb", zurueck) {
            if (!liste.isNullOrEmpty()) TextButton(onClick = { leerenFragen = true }) { Text("Leeren", color = Color.White) }
        }
    }) { innen ->
        Column(Modifier.padding(innen)) {
            Box(Modifier.weight(1f)) {
                when {
                    liste == null -> Laden()
                    liste!!.isEmpty() -> Leer("Der Papierkorb ist leer", Icons.Outlined.Delete)
                    else -> LazyColumn(contentPadding = PaddingValues(vertical = 6.dp)) {
                        items(liste!!, key = { it.id }) { g ->
                            val e = Eintrag(g.name, g.ablage, g.quelle, g.ordner, g.groesse, g.zeit)
                            val tage = Papierkorb.TAGE - ((System.currentTimeMillis() - g.zeit) / (24L * 3600 * 1000)).toInt()
                            Zeile(e, false, false, tippen = { gewaehlt = g }, lange = { gewaehlt = g }, menue = { gewaehlt = g },
                                zusatz = (if (g.quelle == Quelle.HIDRIVE) "HiDrive" else "Handy") + " · noch $tage Tage")
                        }
                    }
                }
            }
            // Hinweis ganz unten, unauffällig und ohne eigene Fläche.
            Text("Gelöschtes bleibt ${Papierkorb.TAGE} Tage hier und wird danach endgültig entfernt.",
                fontSize = 12.sp, color = Farbe.Gedaempft, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp))
        }
    }
    }

    gewaehlt?.let { g ->
        ModalBottomSheet(onDismissRequest = { gewaehlt = null }, containerColor = Farbe.Flaeche) {
            Text(g.name, fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.padding(horizontal = 22.dp))
            Text("Ursprünglich: " + (if (g.quelle == Quelle.HIDRIVE) "HiDrive" + g.original else g.original.removePrefix(Handy.wurzel.absolutePath)),
                fontSize = 12.sp, color = Farbe.Gedaempft, modifier = Modifier.padding(horizontal = 22.dp, vertical = 4.dp))
            HorizontalDivider(Modifier.padding(vertical = 8.dp), color = Farbe.Linie)
            MenuePunkt(Icons.Outlined.Restore, "Wiederherstellen", {
                gewaehlt = null
                scope.launch {
                    try { aktionen.zurueckholen(listOf(g)); snackbar.showSnackbar("Wiederhergestellt") }
                    catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; snackbar.showSnackbar(e.message ?: "Hat nicht geklappt") }
                    neu++
                }
            })
            MenuePunkt(Icons.Outlined.DeleteForever, "Endgültig löschen", {
                gewaehlt = null
                scope.launch { withContext(Dispatchers.IO) { runCatching { korb.endgueltig(g, sp.hidrive.value) } }; neu++ }
            }, Farbe.Rot)
            Spacer(Modifier.height(24.dp))
        }
    }

    if (leerenFragen) AlertDialog(
        onDismissRequest = { leerenFragen = false },
        title = { Text("Papierkorb leeren?") },
        text = { Text("Alle Einträge werden endgültig gelöscht. Das lässt sich nicht rückgängig machen.") },
        confirmButton = { TextButton(onClick = {
            leerenFragen = false
            scope.launch { withContext(Dispatchers.IO) { korb.leeren(sp.hidrive.value) }; neu++ }
        }) { Text("Endgültig löschen", color = Farbe.Rot) } },
        dismissButton = { TextButton(onClick = { leerenFragen = false }) { Text("Abbrechen") } },
        containerColor = Farbe.Flaeche,
    )
}

// ---------- Aufräumen ----------

@Composable
fun AufraeumenBildschirm(zurueck: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var gruppen by remember { mutableStateOf<List<Fundgruppe>?>(null) }
    val an = remember { mutableStateMapOf<Fund, Boolean>() }
    var offen by remember { mutableStateOf<Fund?>(null) }
    var laeuft by remember { mutableStateOf(false) }
    var ergebnis by remember { mutableStateOf<String?>(null) }
    var neu by remember { mutableIntStateOf(0) }

    LaunchedEffect(neu) {
        gruppen = null
        gruppen = withContext(Dispatchers.IO) { Aufraeumen.suchen(ctx) }
        gruppen!!.forEach { if (it.art !in an) an[it.art] = it.art.vorausgewaehlt }
    }
    val summe = gruppen?.filter { an[it.art] == true }?.sumOf { it.groesse } ?: 0L
    val belegt = Handy.gesamtSpeicher() - Handy.freierSpeicher()

    SchimmerGrund {
    Scaffold(containerColor = Color.Transparent, topBar = { Kopf("Aufräumen", zurueck) }) { innen ->
        Column(Modifier.padding(innen).verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Farbe.Karte).padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Text(if (gruppen == null) "…" else Format.groesse(summe), fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, color = Farbe.Akzent)
                Text("ausgewählt zum Freigeben", fontSize = 12.sp, color = Farbe.Gedaempft)
                Spacer(Modifier.height(10.dp))
                LinearProgressIndicator(progress = { (belegt.toFloat() / Handy.gesamtSpeicher()).coerceIn(0f, 1f) },
                    Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)), color = Farbe.Akzent, trackColor = Farbe.Hell)
                Spacer(Modifier.height(6.dp))
                Text("Handy-Speicher: ${Format.groesse(belegt)} von ${Format.groesse(Handy.gesamtSpeicher())} belegt", fontSize = 12.sp, color = Farbe.Gedaempft)
            }
            if (gruppen == null) {
                Laden()
                Text("Suche nach Dingen, die weg können …", color = Farbe.Gedaempft, fontSize = 13.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
            } else {
                gruppen!!.forEach { g ->
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Farbe.Karte)) {
                        Row(Modifier.fillMaxWidth().clickable { offen = if (offen == g.art) null else g.art }.padding(start = 4.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(an[g.art] == true, { an[g.art] = it }, enabled = g.dateien.isNotEmpty(),
                                colors = CheckboxDefaults.colors(checkedColor = Farbe.Schiefer))
                            Column(Modifier.weight(1f)) {
                                Text(g.art.titel, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                                Text(g.beschreibung, fontSize = 11.5.sp, color = Farbe.Gedaempft)
                            }
                            Text(Format.groesse(g.groesse), fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp)
                        }
                        if (offen == g.art && g.dateien.isNotEmpty() && g.art != Fund.ZWISCHENSPEICHER) {
                            g.dateien.take(100).forEach { f ->
                                Text(f.absolutePath.removePrefix(Handy.wurzel.absolutePath), fontSize = 11.5.sp, color = Farbe.Gedaempft,
                                    maxLines = 1, modifier = Modifier.padding(start = 52.dp, end = 12.dp, bottom = 3.dp))
                            }
                            if (g.dateien.size > 100) Text("… und ${g.dateien.size - 100} weitere", fontSize = 11.5.sp, color = Farbe.Gedaempft,
                                modifier = Modifier.padding(start = 52.dp, bottom = 8.dp))
                        }
                    }
                }
                Button(onClick = {
                    laeuft = true
                    scope.launch {
                        val frei = withContext(Dispatchers.IO) { Aufraeumen.ausfuehren(ctx, gruppen!!.filter { an[it.art] == true }) }
                        laeuft = false
                        ergebnis = "${Format.groesse(frei)} aufgeräumt. Dateien liegen ${Papierkorb.TAGE} Tage im Papierkorb, " +
                            "der Platz wird danach frei (oder sofort, wenn du den Papierkorb leerst)."
                        neu++
                    }
                }, enabled = summe > 0 || (an[Fund.LEERE_ORDNER] == true && gruppen!!.any { it.art == Fund.LEERE_ORDNER && it.dateien.isNotEmpty() }),
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp).height(52.dp), shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Farbe.Schiefer, contentColor = Color.White)) {
                    Text("${Format.groesse(summe)} freigeben", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                }
                Text("Gelöschtes landet ${Papierkorb.TAGE} Tage im Papierkorb.",
                    fontSize = 11.5.sp, color = Farbe.Gedaempft, modifier = Modifier.padding(horizontal = 8.dp))
            }
        }
    }
    }
    if (laeuft) AlertDialog(onDismissRequest = {}, confirmButton = {}, containerColor = Farbe.Flaeche,
        text = { Column { Text("Wird aufgeräumt …"); Spacer(Modifier.height(12.dp)); LinearProgressIndicator(Modifier.fillMaxWidth(), color = Farbe.Akzent) } })
    ergebnis?.let {
        AlertDialog(onDismissRequest = { ergebnis = null }, confirmButton = { TextButton(onClick = { ergebnis = null }) { Text("OK") } },
            title = { Text("Fertig") }, text = { Text(it) }, containerColor = Farbe.Flaeche)
    }
}

// ---------- Einstellungen / HiDrive ----------

@Composable
fun EinstellungenBildschirm(zurueck: () -> Unit) {
    val ctx = LocalContext.current
    val sp = remember { Speicher.von(ctx) }
    val h by sp.hidrive.collectAsState()
    val abgleich by sp.abgleich.collectAsState()
    val status by sp.abgleichStatus.collectAsState()
    val laeuft by Abgleich.laeuft.collectAsState()
    val scope = rememberCoroutineScope()
    var benutzer by remember { mutableStateOf("") }
    var passwort by remember { mutableStateOf("") }
    var pruefen by remember { mutableStateOf(false) }
    var fehler by remember { mutableStateOf<String?>(null) }
    var ordner by remember { mutableStateOf<List<Eintrag>?>(null) }
    var abmeldenFragen by remember { mutableStateOf(false) }
    var mitPasswort by remember { mutableStateOf(false) }
    var umstellen by remember { mutableStateOf(false) }
    var umstellFehler by remember { mutableStateOf<String?>(null) }
    var neu by remember { mutableIntStateOf(0) }
    var anpassen by remember { mutableStateOf<String?>(null) }
    val ausgeblendet by sp.ausgeblendet.collectAsState()
    val symbole by sp.symbole.collectAsState()

    LaunchedEffect(h, neu) {
        val hd = h ?: return@LaunchedEffect
        ordner = runCatching { withContext(Dispatchers.IO) { hd.liste("/").filter { it.ordner } } }.getOrElse { emptyList() }
    }

    SchimmerGrund {
    Scaffold(containerColor = Color.Transparent, topBar = { Kopf("Einstellungen", zurueck) }) { innen ->
        Column(Modifier.padding(innen).verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (h == null) {
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Farbe.Karte).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Cloud, null, tint = Farbe.Akzent, modifier = Modifier.size(28.dp))
                        Spacer(Modifier.width(10.dp))
                        Text("HiDrive verbinden", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    }
                    if (HiDriveApi.verfuegbar && !mitPasswort) {
                        fehler?.let { Text(it, color = Farbe.Rot, fontSize = 13.sp) }
                        Button(onClick = {
                            pruefen = true; fehler = null
                            scope.launch {
                                try { sp.anmeldenOffiziell(HiDriveAnmeldung.anmelden(ctx)) }
                                catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; fehler = fehlerText(e) }
                                pruefen = false
                            }
                        }, enabled = !pruefen, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Farbe.Schiefer, contentColor = Color.White)) {
                            Text(if (pruefen) "Warte auf Anmeldung bei Strato …" else "Bei HiDrive anmelden")
                        }
                        TextButton(onClick = { mitPasswort = true }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                            Text("Stattdessen mit Passwort verbinden", color = Farbe.Gedaempft, fontSize = 12.sp)
                        }
                    } else {
                    Text("Mit deinem HiDrive-Benutzernamen und Passwort. Die Daten bleiben verschlüsselt auf diesem Handy und gehen nur an HiDrive. " +
                        "Mit Zwei-Faktor-Schutz: Passwort:Code eingeben.", fontSize = 12.5.sp, color = Farbe.Gedaempft)
                    OutlinedTextField(benutzer, { benutzer = it.trim() }, label = { Text("Benutzername") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(passwort, { passwort = it }, label = { Text("Passwort") }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth())
                    fehler?.let { Text(it, color = Farbe.Rot, fontSize = 13.sp) }
                    Button(onClick = {
                        pruefen = true; fehler = null
                        scope.launch {
                            try {
                                withContext(Dispatchers.IO) { HiDriveWebDav(benutzer, passwort).pruefen() }
                                sp.anmelden(benutzer, passwort); passwort = ""
                            } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; fehler = e.message ?: "Verbindung fehlgeschlagen" }
                            pruefen = false
                        }
                    }, enabled = !pruefen && benutzer.isNotBlank() && passwort.isNotBlank(), modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = Farbe.Schiefer, contentColor = Color.White)) {
                        Text(if (pruefen) "Wird geprüft …" else "Verbinden")
                    }
                                    }
                }
            } else {
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Farbe.Hell).padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Cloud, null, tint = Farbe.Akzent, modifier = Modifier.size(30.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Verbunden", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Text("Benutzerbereich von ${h!!.benutzer}", fontSize = 12.sp, color = Farbe.Gedaempft)
                    }
                    TextButton(onClick = { abmeldenFragen = true }) { Text("Abmelden", color = Farbe.Akzent) }
                }
                if (h is HiDriveWebDav && HiDriveApi.verfuegbar) {
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Farbe.Karte).padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Neue Anmeldung verfügbar", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Text("Mit der Anmeldung über Strato klappt Zwei-Faktor dauerhaft, ohne Code nach jeder Pause.", fontSize = 12.5.sp, color = Farbe.Gedaempft)
                        umstellFehler?.let { Text(it, color = Farbe.Rot, fontSize = 13.sp) }
                        Button(onClick = {
                            umstellen = true; umstellFehler = null
                            scope.launch {
                                try { sp.anmeldenOffiziell(HiDriveAnmeldung.anmelden(ctx)) }
                                catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; umstellFehler = fehlerText(e) }
                                umstellen = false
                            }
                        }, enabled = !umstellen, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Farbe.Schiefer, contentColor = Color.White)) {
                            Text(if (umstellen) "Warte auf Anmeldung bei Strato …" else "Jetzt umstellen")
                        }
                    }
                }
                Text("Ausgewählte Ordner stehen auf der Startseite und sind auch offline verfügbar.",
                    fontSize = 12.5.sp, color = Farbe.Text2, modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp))
                when (val o = ordner) {
                    null -> Laden()
                    else -> o.forEach { e ->
                        val ein = e.name in abgleich
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Farbe.Karte).padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            val (oi, of) = ordnerSymbol(symbole[e.name])
                            Row(Modifier.weight(1f).clickable { anpassen = e.name }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(oi, null, tint = of)
                                Spacer(Modifier.width(10.dp))
                                Column {
                                    Text(e.name, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                    Text(when {
                                        !ein -> "Symbol anpassen"
                                        e.name in ausgeblendet -> "Auf Startseite ausgeblendet · anpassen"
                                        else -> "Symbol und Startseite anpassen"
                                    },
                                        fontSize = 11.sp, color = Farbe.Gedaempft)
                                }
                            }
                            Switch(ein, { an ->
                                sp.abgleichOrdner = if (an) abgleich + e.name else abgleich - e.name
                                if (an) sp.startseiteSetzen(e.name, true) else Abgleich.vergessen(ctx, e.name)
                                Abgleich.jetzt(ctx)
                            }, colors = SwitchDefaults.colors(checkedTrackColor = Farbe.Schiefer2, checkedThumbColor = Color.White))
                        }
                    }
                }
                if (abgleich.isNotEmpty()) {
                    Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (status.isEmpty()) Icons.Outlined.Check else Icons.Outlined.ErrorOutline, null,
                            tint = if (status.isEmpty()) Farbe.Gruen else Farbe.Rot, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (laeuft) "Wird abgeglichen …" else Abgleich.statusText(ctx), fontSize = 12.5.sp,
                            color = if (status.isEmpty()) Farbe.Gruen else Farbe.Rot, fontWeight = FontWeight.SemiBold)
                    }
                    if (status.isNotEmpty() && !laeuft) Text(status, fontSize = 11.5.sp, color = Farbe.Gedaempft, modifier = Modifier.padding(horizontal = 8.dp))
                    OutlinedButton(onClick = { scope.launch { Abgleich.alle(ctx) } }, enabled = !laeuft, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                        Icon(Icons.Outlined.Sync, null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Jetzt abgleichen")
                    }
                    Text("Bei einem Synchronisationskonflikt bleiben beide Fassungen erhalten.",
                        fontSize = 11.5.sp, color = Farbe.Gedaempft, modifier = Modifier.padding(horizontal = 8.dp))
                }
            }
            val design by sp.design.collectAsState()
            val nurWlan by sp.nurWlan.collectAsState()
            val sperre by sp.sperre.collectAsState()
            val akt = ctx as? androidx.fragment.app.FragmentActivity
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Farbe.Karte).padding(horizontal = 14.dp, vertical = 10.dp)) {
                Text("Design", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Spacer(Modifier.height(6.dp))
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    listOf("system" to "System", "hell" to "Hell", "dunkel" to "Dunkel").forEachIndexed { i, (k, t) ->
                        SegmentedButton(design == k, { sp.designSetzen(k) }, SegmentedButtonDefaults.itemShape(i, 3)) { Text(t, fontSize = 13.sp) }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Abgleich nur im WLAN", fontSize = 14.sp, modifier = Modifier.weight(1f))
                    Switch(nurWlan, { sp.nurWlanSetzen(it); Abgleich.planen(ctx, neu = true); Abgleich.jetzt(ctx) },
                        colors = SwitchDefaults.colors(checkedTrackColor = Farbe.Schiefer2, checkedThumbColor = Color.White))
                }
                if (akt != null && (sperre || Sperre.moeglich(akt))) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("App-Sperre", fontSize = 14.sp, modifier = Modifier.weight(1f))
                    Switch(sperre, { an -> Sperre.fragen(akt) { sp.sperreSetzen(an) } },
                        colors = SwitchDefaults.colors(checkedTrackColor = Farbe.Schiefer2, checkedThumbColor = Color.White))
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
    }

    anpassen?.let { OrdnerAnpassen(it) { anpassen = null } }

    if (abmeldenFragen) AlertDialog(
        onDismissRequest = { abmeldenFragen = false },
        title = { Text("Von HiDrive abmelden?") },
        text = { Text("Der Abgleich wird beendet. Die abgeglichenen Dateien bleiben im Ordner „HiDrive“ auf dem Handy liegen.") },
        confirmButton = { TextButton(onClick = {
            abmeldenFragen = false
            abgleich.forEach { Abgleich.vergessen(ctx, it) }
            sp.abmelden()
        }) { Text("Abmelden") } },
        dismissButton = { TextButton(onClick = { abmeldenFragen = false }) { Text("Abbrechen") } },
        containerColor = Farbe.Flaeche,
    )
}

// ---------- Zugriff ----------

@Composable
fun ZugriffBildschirm() {
    val ctx = LocalContext.current
    Column(Modifier.fillMaxSize().background(Farbe.Hintergrund).statusBarsPadding().padding(28.dp),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(72.dp).clip(RoundedCornerShape(20.dp)).background(Farbe.Schiefer), contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.Folder, null, tint = Color.White, modifier = Modifier.size(40.dp))
        }
        Spacer(Modifier.height(20.dp))
        Text("Willkommen bei Files", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(10.dp))
        Text("Damit Files deine Dateien anzeigen, kopieren und abgleichen kann, braucht die App Zugriff auf den Handy-Speicher. " +
            "Tippe auf den Knopf und schalte bei „Files“ den Zugriff auf alle Dateien ein.",
            fontSize = 14.sp, color = Farbe.Gedaempft)
        Spacer(Modifier.height(24.dp))
        Button(onClick = {
            val i = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${ctx.packageName}"))
            runCatching { ctx.startActivity(i) }.onFailure { ctx.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
        }, colors = ButtonDefaults.buttonColors(containerColor = Farbe.Schiefer, contentColor = Color.White), modifier = Modifier.fillMaxWidth().height(50.dp)) {
            Text("Zugriff erlauben", fontSize = 15.sp)
        }
    }
}
