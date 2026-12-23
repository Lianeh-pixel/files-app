package app.schiefer.files.ui

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Print
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import androidx.print.PrintHelper
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

/**
 * Eigenes Teilen-Fenster: nur die Apps, die Lia wirklich nutzt (WhatsApp, HiDrive, Signal, Mail),
 * dazu Drucken. Keine vorgeschlagenen Personen aus Chats. „Weitere Apps“ öffnet notfalls die volle Android-Auswahl.
 */
object TeilenZiele {
    /** Reihenfolge = Reihenfolge im Fenster. Jede Gruppe zeigt alle installierten Apps, die passen. */
    private val gruppen: List<(String) -> Boolean> = listOf(
        { p -> p == "com.whatsapp" || p == "com.whatsapp.w4b" },
        { p -> p.contains("hidrive") },
        { p -> p == "org.thoughtcrime.securesms" },
        { p -> p in mailApps },
    )
    private val mailApps = setOf(
        "ch.protonmail.android", "com.google.android.gm", "com.microsoft.office.outlook",
        "de.gmx.mobile.android.mail", "de.web.mobile.android.mail", "com.samsung.android.email.provider",
        "com.fsck.k9", "net.thunderbird.android", "eu.faircode.email", "com.google.android.gm.lite",
    )

    class Ziel(val paket: String, val name: String, val symbol: ImageBitmap?)

    fun finden(ctx: Context, intent: Intent): List<Ziel> {
        val pm = ctx.packageManager
        // Ohne MATCH_DEFAULT_ONLY: manche Apps (z. B. HiDrive) melden ihr Teilen-Ziel ohne DEFAULT-Kategorie.
        // Zusätzlich mit allgemeinem Typ suchen, falls eine App nur bestimmte Typen meldet.
        val anfragen = listOf(intent, Intent(intent).setType("*/*"))
        val treffer = anfragen.flatMap { pm.queryIntentActivities(it, 0) }
            .map { it.activityInfo.packageName }.distinct().filter { it != ctx.packageName }
        val name = treffer.associateWith { p ->
            runCatching { pm.getApplicationLabel(pm.getApplicationInfo(p, 0)).toString() }.getOrDefault(p)
        }
        return gruppen.flatMap { passt -> treffer.filter { passt(it.lowercase()) || passt(name.getValue(it).lowercase()) }.sorted() }
            .distinct().map { p ->
                Ziel(p, name.getValue(p), runCatching { pm.getApplicationIcon(p).toBitmap(96, 96).asImageBitmap() }.getOrNull())
            }
    }
}

/** Baut die Teilen-Absicht für eine oder mehrere Dateien. */
fun teilenIntent(uris: List<Uri>, mime: String): Intent {
    val i = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0]).setType(mime)
    else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris)).setType("*/*")
    i.clipData = ClipData.newRawUri("", uris[0]).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
    i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    return i
}

/** Was geteilt wird: Uris für die Apps, dazu die Dateien selbst und ihr Typ fürs Drucken. */
class Teilbar(val uris: List<Uri>, val dateien: List<File>, val mime: String)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TeilenBlatt(t: Teilbar, inHiDrive: (() -> Unit)? = null, schliessen: () -> Unit) {
    val ctx = LocalContext.current
    val intent = remember(t) { teilenIntent(t.uris, t.mime) }
    val ziele = remember(t) { TeilenZiele.finden(ctx, intent) }
    // Drucken geht für ein einzelnes PDF oder Bild.
    val druckbar = t.dateien.size == 1 && (t.mime == "application/pdf" || t.mime.startsWith("image/"))

    fun starten(i: Intent) {
        schliessen()
        runCatching { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    ModalBottomSheet(onDismissRequest = schliessen, containerColor = Farbe.Flaeche) {
        Text(if (t.dateien.size == 1) "Teilen" else "${t.dateien.size} Dateien teilen", fontWeight = FontWeight.Bold,
            fontSize = 16.sp, modifier = Modifier.padding(horizontal = 22.dp))
        Spacer(Modifier.height(14.dp))
        FlowRow(Modifier.fillMaxWidth().padding(horizontal = 10.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            ziele.forEach { z ->
                TeilenKnopf(z.name, bild = z.symbol) { starten(Intent(intent).setPackage(z.paket)) }
            }
            // Findet sich die HiDrive-App nicht, lädt Files selbst nach HiDrive hoch (Zielordner wählen).
            if (inHiDrive != null && ziele.none { it.name.contains("hidrive", ignoreCase = true) })
                TeilenKnopf("HiDrive", symbol = Icons.Outlined.Cloud) { schliessen(); inHiDrive() }
            if (druckbar) TeilenKnopf("Drucken", symbol = Icons.Outlined.Print) {
                schliessen(); drucken(ctx, t.dateien[0], t.mime)
            }
        }
        if (ziele.isEmpty() && !druckbar && inHiDrive == null)
            Text("Keine der üblichen Apps gefunden.", color = Farbe.Gedaempft, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 22.dp))
        Spacer(Modifier.height(10.dp))
        HorizontalDivider(color = Farbe.Linie)
        Row(Modifier.fillMaxWidth().clickable { starten(Intent.createChooser(intent, "Teilen")) }
            .padding(horizontal = 22.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Apps, null, tint = Farbe.Gedaempft, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(14.dp))
            Text("Weitere Apps …", color = Farbe.Gedaempft, fontSize = 14.sp)
        }
        Spacer(Modifier.navigationBarsPadding().height(12.dp))
    }
}

@Composable
private fun TeilenKnopf(name: String, bild: ImageBitmap? = null, symbol: ImageVector? = null, klick: () -> Unit) {
    Column(Modifier.width(84.dp).clip(RoundedCornerShape(12.dp)).clickable(onClick = klick).padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(52.dp).clip(RoundedCornerShape(16.dp))
            .background(if (bild == null) Farbe.Petrol else Color.Transparent), contentAlignment = Alignment.Center) {
            if (bild != null) Image(bild, null, Modifier.fillMaxSize())
            else if (symbol != null) Icon(symbol, null, tint = Color.White, modifier = Modifier.size(28.dp))
        }
        Spacer(Modifier.height(6.dp))
        Text(name, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}

/** Öffnet den Android-Druckdialog für ein PDF oder Bild. */
fun drucken(ctx: Context, f: File, mime: String) {
    if (mime.startsWith("image/")) {
        PrintHelper(ctx).apply { scaleMode = PrintHelper.SCALE_MODE_FIT }.printBitmap(f.name, Uri.fromFile(f))
        return
    }
    val pm = ctx.getSystemService(Context.PRINT_SERVICE) as PrintManager
    pm.print(f.name, object : PrintDocumentAdapter() {
        override fun onLayout(alt: PrintAttributes?, neu: PrintAttributes?, abbruch: CancellationSignal?, r: LayoutResultCallback, extras: Bundle?) {
            if (abbruch?.isCanceled == true) { r.onLayoutCancelled(); return }
            r.onLayoutFinished(PrintDocumentInfo.Builder(f.name).setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).build(), true)
        }
        override fun onWrite(seiten: Array<out PageRange>?, ziel: ParcelFileDescriptor, abbruch: CancellationSignal?, r: WriteResultCallback) {
            try {
                FileInputStream(f).use { ein -> FileOutputStream(ziel.fileDescriptor).use { ein.copyTo(it) } }
                r.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
            } catch (e: Exception) { r.onWriteFailed(e.message) }
        }
    }, null)
}
