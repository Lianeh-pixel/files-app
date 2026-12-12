package app.schiefer.files.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.security.SecureRandom

/**
 * Anmeldung auf Stratos eigener Seite (mit Passwort und Zwei-Faktor-Code).
 * Strato schickt den Browser danach an http://localhost:53682 zurück; dort wartet
 * Files kurz auf den Code und leitet den Browser zurück in die App.
 */
object HiDriveAnmeldung {
    const val PORT = 53682
    const val ZURUECK = "app.schiefer.files://angemeldet"

    suspend fun anmelden(ctx: Context): HiDriveSchluessel =
        withContext(Dispatchers.Main) { Uebertragung.wach(ctx, "Anmeldung bei HiDrive …") { warten(ctx) } }

    private suspend fun warten(ctx: Context): HiDriveSchluessel = withContext(Dispatchers.IO) {
        val zustand = ByteArray(16).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        val server0 = ServerSocket()
        server0.reuseAddress = true
        server0.bind(java.net.InetSocketAddress(PORT))
        server0.use { server ->
            server.soTimeout = 10 * 60 * 1000
            val url = Uri.parse(HiDriveApi.ANMELDEN).buildUpon()
                .appendQueryParameter("client_id", HiDriveApi.clientId)
                .appendQueryParameter("response_type", "code")
                .appendQueryParameter("scope", "rw,user")
                .appendQueryParameter("state", zustand)
                .build()
            withContext(Dispatchers.Main) {
                ctx.startActivity(Intent(Intent.ACTION_VIEW, url).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            while (true) {
                val sock = try { server.accept() } catch (e: SocketTimeoutException) {
                    throw HiDriveFehler(0, "Die Anmeldung hat zu lange gedauert. Bitte noch einmal versuchen.")
                }
                sock.use { s ->
                    s.soTimeout = 15_000
                    val zeile = s.getInputStream().bufferedReader().readLine() ?: return@use
                    val ziel = zeile.split(' ').getOrNull(1) ?: return@use
                    val q = Uri.parse("http://localhost$ziel")
                    val code = q.getQueryParameter("code")
                    val fehler = q.getQueryParameter("error")
                    val aus = s.getOutputStream()
                    fun antwort(text: String) {
                        val html = "<html><head><meta charset=utf-8><meta name=viewport content='width=device-width'></head>" +
                            "<body style='font-family:sans-serif;padding:24px'><h2>Files</h2><p>$text</p>" +
                            "<p><a href='$ZURUECK'>Zurück zu Files</a></p></body></html>"
                        val b = html.toByteArray()
                        aus.write(("HTTP/1.1 302 Found\r\nLocation: $ZURUECK\r\nContent-Type: text/html; charset=utf-8\r\n" +
                            "Content-Length: ${b.size}\r\nConnection: close\r\n\r\n").toByteArray())
                        aus.write(b); aus.flush()
                    }
                    when {
                        fehler != null -> { antwort("Anmeldung abgebrochen."); throw HiDriveFehler(0, "Anmeldung bei HiDrive abgebrochen.") }
                        code == null -> { antwort("Warte auf die Anmeldung …"); return@use }
                        q.getQueryParameter("state") != null && q.getQueryParameter("state") != zustand -> {
                            antwort("Ungültige Anmeldung."); return@use
                        }
                        else -> {
                            antwort("Angemeldet. Du kannst zurück zu Files.")
                            // Solange der Browser vorne ist, darf Files (z. B. im Datensparmodus) oft nicht
                            // ins Internet. Darum einige Sekunden lang erneut versuchen, bis Files wieder vorne ist.
                            var letzter: Exception? = null
                            repeat(40) {
                                try { return@withContext HiDriveApi.mitCode(code) }
                                catch (e: HiDriveFehler) { throw e }
                                catch (e: java.io.IOException) { letzter = e; kotlinx.coroutines.delay(1500) }
                            }
                            throw letzter ?: HiDriveFehler(0, "Anmeldung fehlgeschlagen.")
                        }
                    }
                }
            }
            @Suppress("UNREACHABLE_CODE")
            error("unerreichbar")
        }
    }
}
