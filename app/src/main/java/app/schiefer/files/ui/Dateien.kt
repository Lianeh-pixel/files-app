package app.schiefer.files.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.automirrored.outlined.Sort
import app.schiefer.files.data.Uebertragung
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import app.schiefer.files.auswahl.HiDriveAuswahl
import app.schiefer.files.data.Aktionen
import app.schiefer.files.data.Art
import app.schiefer.files.data.Eintrag
import app.schiefer.files.data.Handy
import app.schiefer.files.data.Quelle
import app.schiefer.files.data.Speicher
import app.schiefer.files.sync.Abgleich
import kotlinx.coroutines.launch
import java.io.File

private fun uriFuer(ctx: Context, f: File): Uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.dateien", f)

/**
 * Gemeinsamer Bildschirm für Ordner, Kategorien und Suche:
 * Liste oder Raster, Auswahl durch langes Drücken, Drei-Punkte-Menü, Aktionen.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateiBildschirm(
    titel: String,
    zurueck: () -> Unit,
    ladeSchluessel: Any,
    laden: suspend () -> List<Eintrag>,
    ordnerOeffnen: (Eintrag) -> Unit,
    neuerOrdnerIn: Pair<Quelle, String>? = null,
    oben: @Composable () -> Unit = {},
    /** Leiste am unteren Rand (z. B. die Pfadzeile), über der Navigationsleiste. */
    unten: @Composable () -> Unit = {},
    leerText: String = "Dieser Ordner ist leer",
    zusatz: (Eintrag) -> String? = { null },
    aktiv: Boolean = true,
    scanZiel: Pair<Quelle, String>? = null,
    sortierbar: Boolean = false,
) {
    val ctx = LocalContext.current
    val aktionen = remember { Aktionen(ctx) }
    val sp = remember { Speicher.von(ctx) }
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    var eintraege by remember { mutableStateOf<List<Eintrag>?>(null) }
    var fehler by remember { mutableStateOf<String?>(null) }
    var neu by remember { mutableIntStateOf(0) }
    val auswahl = remember { mutableStateListOf<String>() }
    // Auswahl über den Download-Knopf oben: bleibt an, auch wenn noch nichts gewählt ist.
    var ladeModus by remember { mutableStateOf(false) }
    val imAuswahl = auswahl.isNotEmpty() || ladeModus
    fun auswahlEnde() { auswahl.clear(); ladeModus = false }
    var menueFuer by remember { mutableStateOf<Eintrag?>(null) }
    var umbenennen by remember { mutableStateOf<Eintrag?>(null) }
    var neuerOrdner by remember { mutableStateOf(false) }
    var zielFuer by remember { mutableStateOf<Pair<List<Eintrag>, Boolean>?>(null) }
    var arbeit by remember { mutableStateOf<String?>(null) }
    var fortschritt by remember { mutableFloatStateOf(-1f) }
    var rasterWahl by remember { mutableStateOf<Boolean?>(null) }
    var teilbar by remember { mutableStateOf<Teilbar?>(null) }
    var teilEintraege by remember { mutableStateOf<List<Eintrag>>(emptyList()) }
    var nachHiDrive by remember { mutableStateOf<List<Eintrag>?>(null) }

    LaunchedEffect(ladeSchluessel, neu, aktiv) {
        if (!aktiv) return@LaunchedEffect
        fehler = null
        try { eintraege = laden() } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e;
            eintraege = emptyList(); fehler = e.message ?: "Konnte nicht geladen werden."
        }
        auswahl.retainAll(eintraege!!.map { it.schluessel }.toSet())
    }

    val sortierung by sp.sortierung.collectAsState()
    var sortMenue by remember { mutableStateOf(false) }
    var bildAn by remember { mutableStateOf<Eintrag?>(null) }
    val uebertragung by Uebertragung.stand.collectAsState()
    val uebertragen by Uebertragung.fertig.collectAsState()
    LaunchedEffect(uebertragen) { if (uebertragen > 0) neu++ }
    val hinweisErlaubnis = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}

    val roh = eintraege ?: emptyList()
    val liste = if (!sortierbar) roh else when (sortierung) {
        "datum" -> roh.sortedWith(compareBy<Eintrag> { !it.ordner }.thenByDescending { it.geaendert })
        "groesse" -> roh.sortedWith(compareBy<Eintrag> { !it.ordner }.thenByDescending { it.groesse })
        else -> roh.sortedWith(compareBy<Eintrag>({ !it.ordner }, { it.name.lowercase() }))
    }
    val ausgewaehlt = liste.filter { it.schluessel in auswahl }
    val dateien = liste.filter { !it.ordner }
    val autoRaster = dateien.isNotEmpty() && dateien.count { it.art == Art.BILD || it.art == Art.VIDEO } * 10 >= dateien.size * 6
    val raster = rasterWahl ?: autoRaster

    BackHandler(enabled = imAuswahl) { auswahlEnde() }

    fun ausfuehren(text: String, block: suspend () -> Unit) {
        scope.launch {
            arbeit = text; fortschritt = -1f
            try { block() } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; snackbar.showSnackbar(e.message ?: "Das hat nicht geklappt.") }
            arbeit = null; neu++
        }
    }

    /** Pfad auf HiDrive, auch für die Handy-Kopie einer abgeglichenen Datei; null bei reinen Handy-Dateien. */
    fun hidrivePfad(e: Eintrag): String? = when {
        e.quelle == Quelle.HIDRIVE -> e.pfad
        Abgleich.betrifft(ctx, e.pfad) -> e.pfad.removePrefix(Handy.hidriveSpiegel.absolutePath)
        else -> null
    }

    fun oeffnen(e: Eintrag, extern: Boolean = false) {
        if (e.ordner) { ordnerOeffnen(e); return }
        if (e.art == Art.BILD && !extern && e.endung != "svg") { bildAn = e; return }
        scope.launch {
            try {
                if (e.quelle == Quelle.HIDRIVE) { arbeit = "Wird von HiDrive geladen …"; fortschritt = 0f }
                val f = aktionen.lokaleDatei(e) { fortschritt = it }
                arbeit = null
                if (e.art == Art.APP && !ctx.packageManager.canRequestPackageInstalls()) {
                    arbeit = null
                    ctx.startActivity(Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    snackbar.showSnackbar("Erlaube Files einmal, Apps zu installieren, und tippe die Datei dann erneut an.")
                    return@launch
                }
                val mime = if (e.art == Art.APP) "application/vnd.android.package-archive" else e.mime
                // Dokumente darf die andere App auch speichern. HiDrive-Dateien laufen dafür über
                // HiDriveAuswahl, damit das Gespeicherte wieder auf HiDrive landet.
                val bearbeitbar = e.art in setOf(Art.TEXT, Art.TABELLE, Art.FOLIE, Art.PDF, Art.SONSTIGES)
                val uri = hidrivePfad(e)?.takeIf { bearbeitbar }?.let { HiDriveAuswahl.adresse(ctx, it) } ?: uriFuer(ctx, f)
                val i = Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                if (bearbeitbar) i.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
                ctx.startActivity(i)
            } catch (_: ActivityNotFoundException) {
                arbeit = null; snackbar.showSnackbar("Keine App gefunden, die diese Datei öffnen kann.")
            } catch (x: Exception) { if (x is kotlinx.coroutines.CancellationException) throw x;
                arbeit = null; snackbar.showSnackbar(x.message ?: "Öffnen hat nicht geklappt.")
            }
        }
    }

    fun teilen(l: List<Eintrag>) {
        val nurDateien = l.filter { !it.ordner }
        if (nurDateien.isEmpty()) { scope.launch { snackbar.showSnackbar("Ordner können nicht geteilt werden.") }; return }
        scope.launch {
            try {
                arbeit = "Wird vorbereitet …"
                val files = nurDateien.map { aktionen.lokaleDatei(it) }
                arbeit = null
                val mime = if (nurDateien.size == 1) nurDateien[0].mime else "*/*"
                teilbar = Teilbar(files.map { uriFuer(ctx, it) }, files, mime)
                teilEintraege = nurDateien
            } catch (x: Exception) { if (x is kotlinx.coroutines.CancellationException) throw x; arbeit = null; snackbar.showSnackbar(x.message ?: "Teilen hat nicht geklappt.") }
        }
    }

    /** HiDrive-Dateien (auch mehrere) in den Download-Ordner des Handys laden. */
    fun herunterladen(l: List<Eintrag>) {
        auswahlEnde()
        if (android.os.Build.VERSION.SDK_INT >= 33) hinweisErlaubnis.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        val arbeiter = Aktionen(ctx.applicationContext)
        Uebertragung.starten(ctx, if (l.size == 1) "Wird gespeichert …" else "${l.size} Einträge werden gespeichert …") { fort ->
            arbeiter.uebertragen(l, Quelle.HANDY, app.schiefer.files.data.Handy.downloads.absolutePath, false, fort)
            "In Downloads gespeichert"
        }
    }

    fun loeschen(l: List<Eintrag>) {
        scope.launch {
            arbeit = "Wird gelöscht …"
            try {
                val weg = aktionen.loeschen(l)
                arbeit = null; auswahlEnde(); neu++
                val r = snackbar.showSnackbar(
                    if (weg.size == 1) "In den Papierkorb verschoben" else "${weg.size} Einträge in den Papierkorb verschoben",
                    actionLabel = "Rückgängig", duration = SnackbarDuration.Long)
                if (r == SnackbarResult.ActionPerformed) {
                    aktionen.zurueckholen(weg); neu++
                }
            } catch (x: Exception) { if (x is kotlinx.coroutines.CancellationException) throw x; arbeit = null; neu++; snackbar.showSnackbar(x.message ?: "Löschen hat nicht geklappt.") }
        }
    }

    val ordnerNr = remember(liste) { liste.filter { it.ordner }.mapIndexed { i, e -> e.schluessel to i }.toMap() }
    SchimmerGrund {
    Scaffold(
        containerColor = Color.Transparent,
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            if (scanZiel != null && !imAuswahl) ScanKnopf(scanZiel) { m -> neu++; scope.launch { snackbar.showSnackbar(m) } }
        },
        topBar = {
            if (imAuswahl) {
                Box { TopAppBar(
                    title = { Text(if (auswahl.isEmpty()) "Dateien wählen" else "${auswahl.size} ausgewählt", fontWeight = FontWeight.Bold) },
                    navigationIcon = { IconButton(onClick = { auswahlEnde() }) { Icon(Icons.Outlined.Close, "Auswahl beenden") } },
                    actions = {
                        val laden = ausgewaehlt.filter { it.quelle == Quelle.HIDRIVE }
                        if (laden.isNotEmpty()) IconButton(onClick = { herunterladen(laden) }) { Icon(Icons.Outlined.Download, "Herunterladen") }
                        TextButton(onClick = { auswahl.clear(); auswahl.addAll(liste.map { it.schluessel }) }) { Text("Alle", color = Color.White) }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent, scrolledContainerColor = Color.Transparent, titleContentColor = Color.White, navigationIconContentColor = Color.White, actionIconContentColor = Color.White),
                ) }
            } else Kopf(titel, zurueck) {
                // Herunterladen ohne Umweg über die Vorschau: öffnet die Auswahl, oben dann der Download-Knopf.
                if (dateien.any { it.quelle == Quelle.HIDRIVE }) IconButton(onClick = {
                    ladeModus = true
                    scope.launch { snackbar.showSnackbar("Dateien antippen, dann oben auf Herunterladen") }
                }) { Icon(Icons.Outlined.Download, "Herunterladen") }
                if (dateien.isNotEmpty()) IconButton(onClick = { rasterWahl = !raster }) {
                    Icon(if (raster) Icons.AutoMirrored.Outlined.ViewList else Icons.Outlined.GridView, if (raster) "Als Liste" else "Als Raster")
                }
                if (sortierbar) Box {
                    IconButton(onClick = { sortMenue = true }) { Icon(Icons.AutoMirrored.Outlined.Sort, "Sortieren") }
                    DropdownMenu(sortMenue, { sortMenue = false }, containerColor = Farbe.Flaeche) {
                        listOf("name" to "Name", "datum" to "Datum", "groesse" to "Größe").forEach { (k, t) ->
                            DropdownMenuItem(text = { Text(t, fontWeight = if (sortierung == k) FontWeight.Bold else FontWeight.Normal) },
                                leadingIcon = { if (sortierung == k) Icon(Icons.Outlined.Check, null, tint = Farbe.Akzent) },
                                onClick = { sp.sortierungSetzen(k); sortMenue = false })
                        }
                    }
                }
                if (neuerOrdnerIn != null) IconButton(onClick = { neuerOrdner = true }) {
                    Icon(Icons.Outlined.CreateNewFolder, "Neuer Ordner")
                }
            }
        },
        bottomBar = {
            if (auswahl.isNotEmpty()) Auswahlleiste(
                teilen = { teilen(ausgewaehlt) },
                kopieren = { zielFuer = ausgewaehlt to false },
                verschieben = { zielFuer = ausgewaehlt to true },
                loeschen = { loeschen(ausgewaehlt) },
            ) else {
                val u = uebertragung
                if (u != null) Surface(color = Farbe.Flaeche, shadowElevation = 8.dp) {
                    Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp)) {
                        Text(u.text + if (u.anteil >= 0f) " ${(u.anteil * 100).toInt()} %" else "", fontSize = 13.sp, color = Farbe.Text)
                        Spacer(Modifier.height(6.dp))
                        if (u.anteil >= 0f) LinearProgressIndicator(progress = { u.anteil }, Modifier.fillMaxWidth(), color = Farbe.Akzent)
                        else LinearProgressIndicator(Modifier.fillMaxWidth(), color = Farbe.Akzent)
                    }
                } else Box(Modifier.navigationBarsPadding()) { unten() }
            }
        },
    ) { innen ->
        Column(Modifier.padding(innen).fillMaxSize()) {
            oben()
            when {
                eintraege == null -> Laden()
                fehler != null -> FehlerKarte(fehler!!) { neu++ }
                liste.isEmpty() -> Leer(leerText)
                raster -> LazyVerticalGrid(GridCells.Fixed(3), Modifier.fillMaxSize().padding(horizontal = 2.dp),
                    contentPadding = PaddingValues(bottom = 24.dp)) {
                    items(liste, key = { it.schluessel }) { e ->
                        val an = e.schluessel in auswahl
                        Kachel(e, an,
                            tippen = { if (imAuswahl) { if (an) auswahl.remove(e.schluessel) else auswahl.add(e.schluessel) } else oeffnen(e) },
                            lange = { if (!an) auswahl.add(e.schluessel) })
                    }
                }
                else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 6.dp, bottom = 24.dp)) {
                    items(liste, key = { it.schluessel }) { e ->
                        val an = e.schluessel in auswahl
                        Zeile(e, an, imAuswahl,
                            tippen = { if (imAuswahl) { if (an) auswahl.remove(e.schluessel) else auswahl.add(e.schluessel) } else oeffnen(e) },
                            lange = { if (!an) auswahl.add(e.schluessel) },
                            menue = { menueFuer = e }, zusatz = zusatz(e), ordnerNr = ordnerNr[e.schluessel] ?: -1)
                    }
                }
            }
        }
    }
    }

    menueFuer?.let { e ->
        val fav = sp.istFavorit(e)
        ModalBottomSheet(onDismissRequest = { menueFuer = null }, containerColor = Farbe.Flaeche) {
            Row(Modifier.padding(horizontal = 20.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Vorschau(e, 34); Spacer(Modifier.width(12.dp))
                Text(e.name, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 2)
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp), color = Farbe.Linie)
            fun schliessen(a: () -> Unit) = { menueFuer = null; a() }
            if (!e.ordner) MenuePunkt(Icons.Outlined.Share, "Teilen", schliessen { teilen(listOf(e)) })
            if (e.quelle == Quelle.HIDRIVE && app.schiefer.files.sync.Abgleich.lokalerPfad(ctx, e.pfad) == null)
                MenuePunkt(Icons.Outlined.Download, "Auf Handy speichern", schliessen {
                    if (android.os.Build.VERSION.SDK_INT >= 33) hinweisErlaubnis.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                    val arbeiter = Aktionen(ctx.applicationContext)
                    Uebertragung.starten(ctx, "Wird gespeichert …") { fort ->
                        arbeiter.uebertragen(listOf(e), Quelle.HANDY, app.schiefer.files.data.Handy.downloads.absolutePath, false, fort)
                        "In Downloads gespeichert"
                    }
                })
            MenuePunkt(Icons.Outlined.ContentCopy, "Kopieren nach …", schliessen { zielFuer = listOf(e) to false })
            MenuePunkt(Icons.AutoMirrored.Outlined.DriveFileMove, "Verschieben nach …", schliessen { zielFuer = listOf(e) to true })
            MenuePunkt(Icons.Outlined.Edit, "Umbenennen", schliessen { umbenennen = e })
            MenuePunkt(if (fav) Icons.Outlined.StarOutline else Icons.Outlined.Star,
                if (fav) "Aus Favoriten entfernen" else "Zu Favoriten", schliessen { sp.favoritUmschalten(e) })
            MenuePunkt(Icons.Outlined.Delete, "Löschen", schliessen { loeschen(listOf(e)) }, Farbe.Rot)
            Spacer(Modifier.height(24.dp))
        }
    }

    umbenennen?.let { e ->
        TextDialog("Umbenennen", e.name, "Umbenennen", ok = { n ->
            umbenennen = null
            if (n != e.name) ausfuehren("Wird umbenannt …") { aktionen.umbenennen(e, n) }
        }, abbrechen = { umbenennen = null })
    }

    if (neuerOrdner && neuerOrdnerIn != null) {
        TextDialog("Neuer Ordner", "", "Anlegen", ok = { n ->
            neuerOrdner = false
            ausfuehren("Ordner wird angelegt …") { aktionen.ordnerAnlegen(neuerOrdnerIn.first, neuerOrdnerIn.second, n) }
        }, abbrechen = { neuerOrdner = false })
    }

    zielFuer?.let { (l, verschieben) ->
        ZielWahl(verschieben, abbrechen = { zielFuer = null }) { q, pfad ->
            zielFuer = null
            auswahlEnde()
            if (android.os.Build.VERSION.SDK_INT >= 33) hinweisErlaubnis.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            val arbeiter = Aktionen(ctx.applicationContext)
            Uebertragung.starten(ctx, if (verschieben) "Wird verschoben …" else "Wird kopiert …") { fort ->
                arbeiter.uebertragen(l, q, pfad, verschieben, fort)
                if (verschieben) "Verschoben" else "Kopiert"
            }
        }
    }

    bildAn?.let { b ->
        val bilder = liste.filter { it.art == Art.BILD && it.endung != "svg" }
        BildBetrachter(bilder, bilder.indexOfFirst { it.schluessel == b.schluessel }.coerceAtLeast(0),
            schliessen = { bildAn = null }, teilen = { teilen(listOf(it)) }, extern = { oeffnen(it, extern = true) },
            speichern = { e ->
                val ziel = app.schiefer.files.data.Handy.downloads.absolutePath
                if (e.quelle == Quelle.HANDY && java.io.File(e.pfad).parent == ziel)
                    android.widget.Toast.makeText(ctx, "Liegt schon in Downloads", android.widget.Toast.LENGTH_SHORT).show()
                else {
                    val arbeiter = Aktionen(ctx.applicationContext)
                    Uebertragung.starten(ctx, "Wird gespeichert …") { fort ->
                        arbeiter.uebertragen(listOf(e), Quelle.HANDY, ziel, false, fort)
                        "In Downloads gespeichert"
                    }
                }
            })
    }

    // Die Bildansicht ist ein eigenes Fenster; sie wird geschlossen, damit die HiDrive-Ordnerwahl vorne erscheint.
    teilbar?.let { t ->
        val hd = sp.hidrive.collectAsState().value != null
        TeilenBlatt(t, inHiDrive = if (hd) ({ bildAn = null; nachHiDrive = teilEintraege }) else null) { teilbar = null }
    }

    // „HiDrive“ im Teilen-Fenster: direkt einen HiDrive-Ordner wählen und dorthin kopieren.
    nachHiDrive?.let { l ->
        ZielWahl(false, abbrechen = { nachHiDrive = null }, titel = "Nach HiDrive kopieren", start = Quelle.HIDRIVE) { q, pfad ->
            nachHiDrive = null
            if (android.os.Build.VERSION.SDK_INT >= 33) hinweisErlaubnis.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            val arbeiter = Aktionen(ctx.applicationContext)
            Uebertragung.starten(ctx, "Wird nach HiDrive kopiert …") { fort ->
                arbeiter.uebertragen(l, q, pfad, false, fort)
                "Nach HiDrive kopiert"
            }
        }
    }

    arbeit?.let { text ->
        AlertDialog(onDismissRequest = {}, confirmButton = {}, containerColor = Farbe.Flaeche, text = {
            Column {
                Text(text, fontSize = 15.sp)
                Spacer(Modifier.height(14.dp))
                if (fortschritt >= 0f) LinearProgressIndicator(progress = { fortschritt }, Modifier.fillMaxWidth(), color = Farbe.Akzent)
                else LinearProgressIndicator(Modifier.fillMaxWidth(), color = Farbe.Akzent)
            }
        })
    }
}

@Composable
fun MenuePunkt(icon: ImageVector, text: String, klick: () -> Unit, farbe: Color = Farbe.Text) {
    Row(Modifier.fillMaxWidth().clickable(onClick = klick).padding(horizontal = 22.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = if (farbe == Farbe.Text) Farbe.Text2 else farbe, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(18.dp))
        Text(text, fontSize = 15.5.sp, color = farbe)
    }
}

@Composable
private fun Auswahlleiste(teilen: () -> Unit, kopieren: () -> Unit, verschieben: () -> Unit, loeschen: () -> Unit) {
    Surface(color = Farbe.Flaeche, shadowElevation = 8.dp) {
        Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(vertical = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            LeistenKnopf(Icons.Outlined.Share, "Teilen", teilen)
            LeistenKnopf(Icons.Outlined.ContentCopy, "Kopieren", kopieren)
            LeistenKnopf(Icons.AutoMirrored.Outlined.DriveFileMove, "Verschieben", verschieben)
            LeistenKnopf(Icons.Outlined.Delete, "Löschen", loeschen)
        }
    }
}

@Composable
private fun LeistenKnopf(icon: ImageVector, text: String, klick: () -> Unit) {
    Column(Modifier.clickable(onClick = klick).padding(horizontal = 12.dp, vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, text, tint = Farbe.Text2)
        Text(text, fontSize = 12.sp, color = Farbe.Text2)
    }
}
