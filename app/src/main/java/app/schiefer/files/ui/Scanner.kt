package app.schiefer.files.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.schiefer.files.data.Aktionen
import app.schiefer.files.data.Eintrag
import app.schiefer.files.data.Handy
import app.schiefer.files.data.Quelle
import coil.compose.AsyncImage
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun Context.aktivitaet(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) { if (c is Activity) return c; c = c.baseContext }
    return null
}

private data class Scan(val seiten: List<Uri>, val pdf: Uri?)

/**
 * Runder Scan-Knopf. ziel = Ordner, in dem gespeichert wird (null = auf der Startseite fragen).
 * gespeichert bekommt eine kurze Meldung, wenn die Datei abgelegt ist.
 */
@Composable
fun ScanKnopf(ziel: Pair<Quelle, String>?, modifier: Modifier = Modifier, gespeichert: (String) -> Unit) {
    val ctx = LocalContext.current
    var scan by remember { mutableStateOf<Scan?>(null) }
    var fehler by remember { mutableStateOf<String?>(null) }

    val starter = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        if (r.resultCode != Activity.RESULT_OK) return@rememberLauncherForActivityResult
        val e = GmsDocumentScanningResult.fromActivityResultIntent(r.data) ?: return@rememberLauncherForActivityResult
        val seiten = e.pages?.map { it.imageUri } ?: emptyList()
        if (seiten.isNotEmpty()) scan = Scan(seiten, e.pdf?.uri)
    }

    fun starten() {
        val a = ctx.aktivitaet() ?: return
        val optionen = GmsDocumentScannerOptions.Builder()
            .setGalleryImportAllowed(true)
            .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG, GmsDocumentScannerOptions.RESULT_FORMAT_PDF)
            .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
            .build()
        GmsDocumentScanning.getClient(optionen).getStartScanIntent(a)
            .addOnSuccessListener { starter.launch(IntentSenderRequest.Builder(it).build()) }
            .addOnFailureListener { fehler = "Der Scanner konnte nicht starten: ${it.message ?: "Google-Play-Dienste fehlen oder laden noch."}" }
    }

    FloatingActionButton(onClick = { starten() },
        modifier = modifier.shadow(6.dp, RoundedCornerShape(18.dp)).background(Farbe.Knopf, RoundedCornerShape(18.dp)),
        containerColor = Color.Transparent, contentColor = Color.White, shape = RoundedCornerShape(18.dp),
        elevation = FloatingActionButtonDefaults.elevation(0.dp, 0.dp, 0.dp, 0.dp)) {
        Icon(Icons.Outlined.DocumentScanner, "Scannen", modifier = Modifier.size(26.dp))
    }

    scan?.let { s -> ScanSpeichern(s, ziel, abbrechen = { scan = null }, weiter = { scan = null; starten() }) { meldung -> scan = null; gespeichert(meldung) } }
    fehler?.let { f ->
        AlertDialog(onDismissRequest = { fehler = null }, confirmButton = { TextButton(onClick = { fehler = null }) { Text("OK") } },
            text = { Text(f) }, containerColor = Farbe.Flaeche)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ScanSpeichern(s: Scan, festesZiel: Pair<Quelle, String>?, abbrechen: () -> Unit, weiter: () -> Unit, fertig: (String) -> Unit) {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("einstellungen", Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("Scan " + SimpleDateFormat("dd.MM.yyyy HH-mm", Locale.GERMANY).format(Date())) }
    var alsPdf by remember { mutableStateOf(prefs.getBoolean("scanPdf", true) && s.pdf != null) }
    var ziel by remember {
        mutableStateOf(festesZiel ?: prefs.getString("scanZiel", null)?.let { z ->
            val q = runCatching { Quelle.valueOf(z.substringBefore('|')) }.getOrNull()
            q?.let { it to z.substringAfter('|') }
        } ?: (Quelle.HANDY to Handy.dokumente.absolutePath))
    }
    var zielWahl by remember { mutableStateOf(false) }
    var arbeitet by remember { mutableStateOf(false) }
    var fehler by remember { mutableStateOf<String?>(null) }

    // Die Zielauswahl liegt im Hauptfenster, deshalb macht das Blatt so lange Platz.
    if (!zielWahl) ModalBottomSheet(onDismissRequest = { if (!arbeitet) abbrechen() }, containerColor = Farbe.Flaeche,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(horizontal = 18.dp).padding(bottom = 18.dp).navigationBarsPadding().imePadding()) {
            Text("Scan speichern", fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(12.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                s.seiten.forEachIndexed { i, u ->
                    Box(Modifier.size(64.dp, 86.dp).clip(RoundedCornerShape(6.dp)).border(1.dp, Farbe.Linie, RoundedCornerShape(6.dp))) {
                        AsyncImage(u, "Seite ${i + 1}", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        Text("${i + 1}", fontSize = 10.sp, color = Color.White, modifier = Modifier.align(Alignment.BottomEnd)
                            .background(Color(0x88000000), RoundedCornerShape(topStart = 6.dp)).padding(horizontal = 4.dp))
                    }
                }
                Box(Modifier.size(64.dp, 86.dp).clip(RoundedCornerShape(6.dp)).background(Farbe.Hell).clickable(enabled = !arbeitet, onClick = weiter),
                    contentAlignment = Alignment.Center) { Icon(Icons.Outlined.Replay, "Neu scannen", tint = Farbe.Akzent) }
            }
            Spacer(Modifier.height(14.dp))
            OutlinedTextField(name, { name = it.replace('/', '-') }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(12.dp))
            Text("Speichern als", fontSize = 12.sp, color = Farbe.Gedaempft)
            Spacer(Modifier.height(4.dp))
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                SegmentedButton(alsPdf, { alsPdf = true }, SegmentedButtonDefaults.itemShape(0, 2), enabled = s.pdf != null,
                    icon = { Icon(Icons.Outlined.PictureAsPdf, null, Modifier.size(16.dp)) }) { Text("PDF (eine Datei)", fontSize = 13.sp) }
                SegmentedButton(!alsPdf, { alsPdf = false }, SegmentedButtonDefaults.itemShape(1, 2),
                    icon = { Icon(Icons.Outlined.Image, null, Modifier.size(16.dp)) }) { Text("Bilder (JPG)", fontSize = 13.sp) }
            }
            Spacer(Modifier.height(12.dp))
            Text("Speichern in", fontSize = 12.sp, color = Farbe.Gedaempft)
            Spacer(Modifier.height(4.dp))
            val (zq, zp) = ziel
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Farbe.Hintergrund)
                .clickable(enabled = festesZiel == null && !arbeitet) { zielWahl = true }.padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Folder, null, tint = Farbe.Akzent)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    val n = zp.trimEnd('/').substringAfterLast('/').ifEmpty { if (zq == Quelle.HIDRIVE) "HiDrive" else "Handy" }
                    Text(n, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Text(if (zq == Quelle.HIDRIVE) "HiDrive" else "Handy", fontSize = 11.sp, color = Farbe.Gedaempft)
                }
                if (festesZiel == null) Text("Ändern", color = Farbe.Akzent, fontWeight = FontWeight.Bold)
            }
            fehler?.let { Spacer(Modifier.height(8.dp)); Text(it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp) }
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(abbrechen, Modifier.weight(1f), enabled = !arbeitet, border = BorderStroke(1.dp, Farbe.Linie)) { Text("Verwerfen") }
                Button(onClick = {
                    val n = name.trim().ifEmpty { "Scan" }
                    arbeitet = true; fehler = null
                    scope.launch {
                        try {
                            val namen = withContext(Dispatchers.IO) { ablegen(ctx, s, n, alsPdf, zq, zp) }
                            prefs.edit().putBoolean("scanPdf", alsPdf).apply()
                            if (festesZiel == null) prefs.edit().putString("scanZiel", "${zq.name}|$zp").apply()
                            fertig(if (namen.size == 1) "„${namen[0]}“ gespeichert" else "${namen.size} Bilder gespeichert")
                        } catch (x: Exception) { if (x is kotlinx.coroutines.CancellationException) throw x;
                            fehler = x.message ?: "Speichern hat nicht geklappt."
                        } finally { arbeitet = false }
                    }
                }, Modifier.weight(1f), enabled = !arbeitet, colors = ButtonDefaults.buttonColors(containerColor = Farbe.Schiefer, contentColor = Color.White)) {
                    if (arbeitet) CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp) else Text("Speichern")
                }
            }
        }
    }

    if (zielWahl) ZielWahl(false, abbrechen = { zielWahl = false }, titel = "Speichern in", knopf = "Hier speichern") { q, p ->
        zielWahl = false; ziel = q to p
    }
}

/** Kopiert den Scan in einen Zwischenordner und legt ihn dann über Aktionen im Ziel ab. */
private suspend fun ablegen(ctx: Context, s: Scan, name: String, alsPdf: Boolean, q: Quelle, ordner: String): List<String> {
    val tmp = File(ctx.cacheDir, "scan/" + System.currentTimeMillis()).apply { mkdirs() }
    try {
        val dateien = mutableListOf<File>()
        fun kopie(u: Uri, f: File) {
            ctx.contentResolver.openInputStream(u)!!.use { i -> f.outputStream().use { o -> i.copyTo(o) } }
            dateien += f
        }
        if (alsPdf && s.pdf != null) kopie(s.pdf, File(tmp, "$name.pdf"))
        else if (s.seiten.size == 1) kopie(s.seiten[0], File(tmp, "$name.jpg"))
        else s.seiten.forEachIndexed { i, u -> kopie(u, File(tmp, "$name ${i + 1}.jpg")) }
        val eintraege = dateien.map { Eintrag(it.name, it.absolutePath, Quelle.HANDY, false, it.length(), it.lastModified()) }
        Aktionen(ctx).uebertragen(eintraege, q, ordner, verschieben = true)
        if (q == Quelle.HANDY) Handy.melden(ctx, *dateien.map { File(ordner, it.name).absolutePath }.toTypedArray())
        return dateien.map { it.name }
    } finally { tmp.deleteRecursively() }
}
