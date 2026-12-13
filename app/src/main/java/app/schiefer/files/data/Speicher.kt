package app.schiefer.files.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Zugangsdaten (verschlüsselt auf dem Handy) und Einstellungen. */
class Speicher private constructor(private val ctx: Context) {

    private val geheim: SharedPreferences = EncryptedSharedPreferences.create(
        "zugang",
        MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC),
        ctx,
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
    )
    private val prefs: SharedPreferences = ctx.getSharedPreferences("einstellungen", Context.MODE_PRIVATE)

    private val _hidrive = MutableStateFlow(laden())
    /** Aktuelle HiDrive-Verbindung oder null, wenn nicht angemeldet. */
    val hidrive: StateFlow<HiDrive?> = _hidrive

    private fun laden(): HiDrive? {
        geheim.getString("api_erneuerung", null)?.let { r ->
            return HiDriveApi(HiDriveSchluessel(
                geheim.getString("api_zugang", "")!!, geheim.getLong("api_ablauf", 0), r,
                geheim.getString("api_benutzer", "")!!, geheim.getString("api_heim", "")!!), ::schluesselSichern)
        }
        val b = geheim.getString("benutzer", null) ?: return null
        val p = geheim.getString("passwort", null) ?: return null
        return HiDriveWebDav(b, p)
    }

    private fun schluesselSichern(k: HiDriveSchluessel) {
        geheim.edit().putString("api_zugang", k.zugang).putLong("api_ablauf", k.ablauf).putString("api_erneuerung", k.erneuerung)
            .putString("api_benutzer", k.benutzer).putString("api_heim", k.heim).apply()
    }

    /** Nach der Anmeldung auf Stratos Seite. */
    fun anmeldenOffiziell(k: HiDriveSchluessel) {
        geheim.edit().clear().apply()
        schluesselSichern(k)
        _hidrive.value = HiDriveApi(k, ::schluesselSichern)
        app.schiefer.files.auswahl.HiDriveAuswahl.wurzelnGeaendert(ctx)
    }

    fun anmelden(benutzer: String, passwort: String) {
        geheim.edit().putString("benutzer", benutzer).putString("passwort", passwort).apply()
        _hidrive.value = HiDriveWebDav(benutzer, passwort)
        app.schiefer.files.auswahl.HiDriveAuswahl.wurzelnGeaendert(ctx)
    }

    fun abmelden() {
        geheim.edit().clear().apply()
        abgleichOrdner = emptySet()
        _hidrive.value = null
        app.schiefer.files.auswahl.HiDriveAuswahl.wurzelnGeaendert(ctx)
    }

    private val _abgleich = MutableStateFlow(prefs.getStringSet("abgleich", emptySet())!!.toSet())
    val abgleich: StateFlow<Set<String>> = _abgleich
    /** Namen der HiDrive-Ordner (oberste Ebene), die abgeglichen werden. */
    var abgleichOrdner: Set<String>
        get() = _abgleich.value
        set(v) { prefs.edit().putStringSet("abgleich", v).apply(); _abgleich.value = v }

    // --- Aussehen und Verhalten ---
    private val _design = MutableStateFlow(prefs.getString("design", "system")!!)
    /** "system", "hell" oder "dunkel". */
    val design: StateFlow<String> = _design
    fun designSetzen(v: String) { prefs.edit().putString("design", v).apply(); _design.value = v }

    private val _sortierung = MutableStateFlow(prefs.getString("sortierung", "name")!!)
    /** "name", "datum" oder "groesse". */
    val sortierung: StateFlow<String> = _sortierung
    fun sortierungSetzen(v: String) { prefs.edit().putString("sortierung", v).apply(); _sortierung.value = v }

    private val _nurWlan = MutableStateFlow(prefs.getBoolean("nurWlan", false))
    val nurWlan: StateFlow<Boolean> = _nurWlan
    fun nurWlanSetzen(v: Boolean) { prefs.edit().putBoolean("nurWlan", v).apply(); _nurWlan.value = v }

    private val _sperre = MutableStateFlow(prefs.getBoolean("sperre", false))
    val sperre: StateFlow<Boolean> = _sperre
    fun sperreSetzen(v: Boolean) { prefs.edit().putBoolean("sperre", v).apply(); _sperre.value = v }

    // --- Zuletzt gesehene HiDrive-Ordner (für die Android-Dateiauswahl) ---
    var hidriveOrdnerNamen: List<String>
        get() = prefs.getString("hidriveOrdner", "")!!.split('\u0001').filter { it.isNotEmpty() }
        set(v) {
            if (v == hidriveOrdnerNamen) return
            prefs.edit().putString("hidriveOrdner", v.joinToString("\u0001")).apply()
            app.schiefer.files.auswahl.HiDriveAuswahl.wurzelnGeaendert(ctx)
        }

    // --- Startseite: ausgeblendete HiDrive-Ordner und eigene Symbole ---
    private val _ausgeblendet = MutableStateFlow(prefs.getStringSet("ausgeblendet", emptySet())!!.toSet())
    val ausgeblendet: StateFlow<Set<String>> = _ausgeblendet
    fun startseiteSetzen(name: String, zeigen: Boolean) {
        val neu = if (zeigen) _ausgeblendet.value - name else _ausgeblendet.value + name
        prefs.edit().putStringSet("ausgeblendet", neu).apply(); _ausgeblendet.value = neu
        app.schiefer.files.auswahl.HiDriveAuswahl.wurzelnGeaendert(ctx)
    }

    /** Eigenes Symbol je Ordnername: Name -> (Symbol-Schlüssel, Farb-Nummer). */
    private val _symbole = MutableStateFlow(ladeSymbole())
    val symbole: StateFlow<Map<String, Pair<String, Int>>> = _symbole
    private fun ladeSymbole(): Map<String, Pair<String, Int>> {
        var m = prefs.getStringSet("symbole", emptySet())!!.mapNotNull {
            val t = it.split('\u0001')
            if (t.size == 3) t[0] to (t[1] to (t[2].toIntOrNull() ?: 0)) else null
        }.toMap()
        // Einmalig: alte Farbnummern (10 Farben) auf die sechs Feder-Farben umstellen.
        if (!prefs.getBoolean("federFarben", false)) {
            val neu = intArrayOf(5, 4, 0, 1, 1, 3, 2, 2, 4, 3)
            m = m.mapValues { (_, v) -> v.first to neu.getOrElse(v.second) { 5 } }
            prefs.edit().putStringSet("symbole", m.map { (k, v) -> "$k\u0001${v.first}\u0001${v.second}" }.toSet())
                .putBoolean("federFarben", true).apply()
        }
        return m
    }
    fun symbolSetzen(name: String, symbol: String, farbe: Int) {
        val m = _symbole.value.toMutableMap(); m[name] = symbol to farbe
        prefs.edit().putStringSet("symbole", m.map { (k, v) -> "$k\u0001${v.first}\u0001${v.second}" }.toSet()).apply()
        _symbole.value = m
    }

    private val _favoriten = MutableStateFlow(prefs.getStringSet("favoriten", emptySet())!!.toSet())
    val favoriten: StateFlow<Set<String>> = _favoriten
    fun favoritUmschalten(e: Eintrag) {
        val neu = _favoriten.value.toMutableSet()
        val s = "${e.quelle.name}|${if (e.ordner) "D" else "F"}|${e.pfad}"
        val alt = neu.firstOrNull { it.endsWith("|${e.pfad}") && it.startsWith(e.quelle.name) }
        if (alt != null) neu.remove(alt) else neu.add(s)
        prefs.edit().putStringSet("favoriten", neu).apply()
        _favoriten.value = neu
    }
    fun istFavorit(e: Eintrag) = _favoriten.value.any { it.startsWith(e.quelle.name) && it.endsWith("|${e.pfad}") }
    fun favoritenEintraege(): List<Eintrag> = _favoriten.value.mapNotNull {
        val t = it.split('|', limit = 3)
        if (t.size < 3) return@mapNotNull null
        val q = runCatching { Quelle.valueOf(t[0]) }.getOrNull() ?: return@mapNotNull null
        Eintrag(t[2].substringAfterLast('/'), t[2], q, t[1] == "D")
    }.sortedBy { it.name.lowercase() }

    private val _status = MutableStateFlow(prefs.getString("status", "") ?: "")
    val abgleichStatus: StateFlow<String> = _status
    var letzterAbgleich: Long
        get() = prefs.getLong("letzter", 0)
        set(v) { prefs.edit().putLong("letzter", v).apply() }
    fun status(text: String) { prefs.edit().putString("status", text).apply(); _status.value = text }

    companion object {
        @Volatile private var instanz: Speicher? = null
        fun von(ctx: Context): Speicher = instanz ?: synchronized(this) {
            instanz ?: Speicher(ctx.applicationContext).also { instanz = it }
        }
    }
}
