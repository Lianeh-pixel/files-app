package app.schiefer.files

import android.net.Uri
import android.os.Bundle
import android.content.Context
import android.content.Intent
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.compose.material3.Surface
import androidx.fragment.app.FragmentActivity
import app.schiefer.files.data.Aktionen
import app.schiefer.files.data.Speicher
import app.schiefer.files.data.Uebertragung
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.activity.compose.setContent
import androidx.compose.runtime.*
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.LifecycleEventObserver
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import app.schiefer.files.data.Eintrag
import app.schiefer.files.data.Handy
import app.schiefer.files.data.Kategorie
import app.schiefer.files.data.Quelle
import app.schiefer.files.sync.Abgleich
import app.schiefer.files.ui.*

/** Was andere Apps über „Teilen“ an Files geschickt haben. */
object Eingang {
    val uris = mutableStateOf<List<Uri>>(emptyList())
    val text = mutableStateOf<String?>(null)
}

class MainActivity : FragmentActivity() {
    val gesperrt = mutableStateOf(false)
    private var wegSeit = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Abgleich.planen(this)
        Thread { runCatching { app.schiefer.files.sync.Rueckschreiben.nachholen(applicationContext) } }.start()
        Handy.spiegelVerstecken(this)
        Handy.papierkorbVerstecken(this)
        gesperrt.value = Speicher.von(this).sperre.value
        annehmen(intent)
        // Absturz merken, damit er beim nächsten Start angezeigt werden kann.
        val absturzDatei = java.io.File(filesDir, "absturz.txt")
        val vorher = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching { absturzDatei.writeText("Files " + BuildConfig.VERSION_NAME + "\n" + android.util.Log.getStackTraceString(e).take(6000)) }
            vorher?.uncaughtException(t, e)
        }
        val absturz = runCatching { if (absturzDatei.isFile) absturzDatei.readText().also { absturzDatei.delete() } else null }.getOrNull()
        setContent { FilesTheme { Surface(color = Farbe.Hintergrund, contentColor = Farbe.Text) { App(this)
            app.schiefer.files.ui.SchichtenAnzeige()
            var bericht by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(absturz) }
            bericht?.let { text ->
                androidx.compose.material3.AlertDialog(onDismissRequest = { bericht = null }, containerColor = Farbe.Flaeche,
                    title = { androidx.compose.material3.Text("Fehlerbericht") },
                    text = { androidx.compose.material3.Text(text.take(700), fontSize = 11.sp) },
                    confirmButton = { androidx.compose.material3.TextButton(onClick = {
                        val i = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, text)
                        startActivity(android.content.Intent.createChooser(i, null)); bericht = null }) { androidx.compose.material3.Text("Teilen") } },
                    dismissButton = { androidx.compose.material3.TextButton(onClick = { bericht = null }) { androidx.compose.material3.Text("Schließen") } })
            }
        } } }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); annehmen(intent) }

    override fun onStop() { super.onStop(); wegSeit = System.currentTimeMillis() }

    override fun onStart() {
        super.onStart()
        if (Speicher.von(this).sperre.value && wegSeit > 0 && System.currentTimeMillis() - wegSeit > 60_000) gesperrt.value = true
    }

    @Suppress("DEPRECATION")
    private fun annehmen(i: Intent?) {
        when (i?.action) {
            Intent.ACTION_SEND -> {
                val u = i.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
                if (u != null) Eingang.uris.value = listOf(u)
                else i.getStringExtra(Intent.EXTRA_TEXT)?.takeIf { it.isNotBlank() }?.let { Eingang.text.value = it }
            }
            Intent.ACTION_SEND_MULTIPLE -> i.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)?.let { Eingang.uris.value = it.toList() }
        }
    }
}

/** Kopiert geteilte Inhalte in einen Zwischenordner und legt sie dann im Ziel ab. */
private fun geteiltesSpeichern(ctx: Context, uris: List<Uri>, text: String?, q: Quelle, ordner: String) {
    val app = ctx.applicationContext
    Uebertragung.starten(app, "Wird gespeichert …") { fort ->
        val tmp = File(app.cacheDir, "eingang/" + System.currentTimeMillis())
        try {
            val dateien = withContext(Dispatchers.IO) {
                tmp.mkdirs()
                val l = ArrayList<File>()
                val stempel = SimpleDateFormat("dd.MM.yyyy HH-mm", Locale.GERMANY).format(Date())
                if (text != null) l += File(tmp, "Notiz $stempel.txt").apply { writeText(text) }
                uris.forEachIndexed { n, u ->
                    var name = runCatching {
                        app.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                            if (c.moveToFirst()) c.getString(0) else null
                        }
                    }.getOrNull() ?: u.lastPathSegment?.substringAfterLast('/')
                    if (name.isNullOrBlank() || !name.contains('.')) {
                        val endung = MimeTypeMap.getSingleton().getExtensionFromMimeType(app.contentResolver.getType(u) ?: "")
                        name = (name?.takeIf { it.isNotBlank() } ?: "Geteilt $stempel ${n + 1}") + if (endung != null) ".$endung" else ""
                    }
                    var f = File(tmp, name.replace('/', '_'))
                    var k = 2
                    while (f.exists()) { f = File(tmp, "${f.nameWithoutExtension.substringBeforeLast(" (")} ($k).${f.extension}"); k++ }
                    app.contentResolver.openInputStream(u)!!.use { ein -> f.outputStream().use { aus -> ein.copyTo(aus) } }
                    l += f
                }
                l
            }
            val eintraege = dateien.map { Eintrag(it.name, it.absolutePath, Quelle.HANDY, false, it.length(), it.lastModified()) }
            Aktionen(app).uebertragen(eintraege, q, ordner, verschieben = true, fortschritt = fort)
            if (dateien.size == 1) "„${dateien[0].name}“ gespeichert" else "${dateien.size} Dateien gespeichert"
        } finally { withContext(Dispatchers.IO) { tmp.deleteRecursively() } }
    }
}

@Composable
private fun App(akt: MainActivity) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    if (akt.gesperrt.value) SperrBildschirm { Sperre.fragen(akt) { akt.gesperrt.value = false } }
    val geteilt by Eingang.uris
    val geteilterText by Eingang.text
    if (!akt.gesperrt.value && (geteilt.isNotEmpty() || geteilterText != null)) {
        val leeren = { Eingang.uris.value = emptyList(); Eingang.text.value = null }
        ZielWahl(false, abbrechen = leeren, titel = "Speichern in", knopf = "Hier speichern") { q, p ->
            geteiltesSpeichern(ctx, geteilt, geteilterText, q, p); leeren()
        }
    }
    var zugriff by remember { mutableStateOf(Handy.zugriffErlaubt()) }
    var aufruf by remember { mutableIntStateOf(0) }
    val lebenszyklus = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lebenszyklus) {
        val beobachter = LifecycleEventObserver { _, ereignis ->
            if (ereignis == Lifecycle.Event.ON_RESUME) {
                zugriff = Handy.zugriffErlaubt()
                aufruf++
                if (zugriff) Abgleich.jetzt(ctx)
            }
        }
        lebenszyklus.addObserver(beobachter)
        onDispose { lebenszyklus.removeObserver(beobachter) }
    }
    if (!zugriff) { ZugriffBildschirm(); return }

    val nav = rememberNavController()
    fun ordner(e: Eintrag) {
        val pfad = if (e.ordner) e.pfad else e.pfad.substringBeforeLast('/').ifEmpty { "/" }
        nav.navigate("ordner/${e.quelle.name}?pfad=${Uri.encode(pfad)}")
    }
    val zurueck: () -> Unit = { nav.popBackStack() }

    NavHost(nav, startDestination = "start") {
        composable("start") {
            StartBildschirm(Ziel(
                kategorie = { nav.navigate("kategorie/${it.name}") },
                ordner = ::ordner,
                suche = { nav.navigate("suche") },
                einstellungen = { nav.navigate("einstellungen") },
                aufraeumen = { nav.navigate("aufraeumen") },
                papierkorb = { nav.navigate("papierkorb") },
            ), aufruf)
        }
        composable("ordner/{quelle}?pfad={pfad}", arguments = listOf(
            navArgument("quelle") { type = NavType.StringType },
            navArgument("pfad") { type = NavType.StringType; defaultValue = "/" },
        )) { b ->
            val q = Quelle.valueOf(b.arguments?.getString("quelle") ?: "HANDY")
            val p = b.arguments?.getString("pfad") ?: "/"
            OrdnerBildschirm(q, p, zurueck, ::ordner)
        }
        composable("kategorie/{k}") { b ->
            KategorieBildschirm(Kategorie.valueOf(b.arguments?.getString("k") ?: "BILDER"), zurueck, ::ordner)
        }
        composable("suche") { SucheBildschirm(zurueck, ::ordner) }
        composable("papierkorb") { PapierkorbBildschirm(zurueck) }
        composable("aufraeumen") { AufraeumenBildschirm(zurueck) }
        composable("einstellungen") { EinstellungenBildschirm(zurueck) }
    }
}
