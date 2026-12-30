package de.onemultimedia.oneenergie

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.security.KeyStore
import java.time.LocalDate
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Preise in Euro je Basiseinheit und Euro je Monat. */
data class Price(val perUnit: Double, val basePerMonth: Double)

enum class Remind(val title: String, val days: Int) { AUS("Aus", 0), WOCHE("Wöchentlich", 7), MONAT("Monatlich", 30), QUARTAL("Alle 3 Monate", 91) }

/** Ohne [forPlace] gelten Preise für die gerade gewählte Wohnung. */
class Settings(private val ctx: Context, forPlace: String? = null) {
    private val p = ctx.applicationContext.getSharedPreferences("einstellungen", Context.MODE_PRIVATE)

    var mode: Mode
        get() = Mode.entries.firstOrNull { it.name == p.getString("aussehen", null) } ?: Mode.HANDY
        set(v) { p.edit().putString("aussehen", v.name).apply(); Db.changed() }
    var colors: Colors
        get() = Colors.entries.firstOrNull { it.name == p.getString("farben", null) } ?: Colors.ORIGINAL
        set(v) { p.edit().putString("farben", v.name).apply(); Db.changed() }

    /** Die Wohnung, die App und Widgets gerade zeigen. Preise und Tarife gelten je Wohnung. */
    var place: String
        get() = p.getString("wohnung", null) ?: Place.HOME
        set(v) { p.edit().putString("wohnung", v).apply(); Db.changed() }
    private val at: String = (forPlace ?: place).let { if (it == Place.HOME) "" else "@$it" }

    /** Abgleich der Zählerdaten. Gilt nur für das Konto, mit dem er eingeschaltet wurde. */
    var devices: Boolean
        get() = account != null && accountMail.isNotEmpty() && p.getString("abgleich", null) == accountMail
        set(v) { p.edit().putString("abgleich", if (v) accountMail else null).apply(); Db.changed() }

    var devicesMail: String?
        get() = p.getString("abgleich_konto", null)
        set(v) = p.edit().putString("abgleich_konto", v).apply()

    private fun priceKeys(k: Kind) = listOf("preis_$k", "grund_$k", "tarif_$k", "abschlag_$k") + if (k == Kind.STROM) listOf("dyn_seit", "dyn_aufschlag", "dyn_grund") else emptyList()
    /** Preise der Wohnung für den Abgleich mit anderen Geräten. */
    fun priceData(k: Kind) = JSONObject().apply { priceKeys(k).forEach { key -> p.getString(key + at, null)?.let { put(key, it) } } }
    fun setPriceData(k: Kind, o: JSONObject?) {
        p.edit().apply { priceKeys(k).forEach { key -> if (o != null && o.has(key)) putString(key + at, o.getString(key)) else remove(key + at) } }.apply()
    }

    private fun manual(k: Kind) = Price(p.getString("preis_$k$at", null)?.toDoubleOrNull() ?: 0.0, p.getString("grund_$k$at", null)?.toDoubleOrNull() ?: 0.0)

    fun tariff(k: Kind): Tariff? = Tariffs.byId(p.getString("tarif_$k$at", null))

    /** Fester Preis an diesem Tag. Mit dynamischem Tarif ist das der Preis, der davor galt. */
    fun price(k: Kind, day: LocalDate = LocalDate.now()): Price =
        tariff(k)?.takeIf { !it.dynamic }?.at(day)?.let { Price(it.perUnit, it.basePerMonth) } ?: manual(k)

    fun setPrice(k: Kind, v: Price) {
        p.edit().putString("preis_$k$at", "${v.perUnit}").putString("grund_$k$at", "${v.basePerMonth}").remove("tarif_$k$at").apply()
        if (k == Kind.STROM) p.edit().remove("dyn_seit$at").apply()
        Db.changed()
    }

    fun setTariff(t: Tariff, today: LocalDate = LocalDate.now()) {
        if (t.dynamic) startDynamic(today)
        p.edit().putString("tarif_${t.kind}$at", t.id).apply()
        if (t.kind == Kind.STROM && !t.dynamic) p.edit().remove("dyn_seit$at").apply()
        Db.changed()
    }

    fun setOwnDynamic(surcharge: Double, base: Double, today: LocalDate = LocalDate.now()) {
        startDynamic(today)
        p.edit().putString("dyn_aufschlag$at", "$surcharge").putString("dyn_grund$at", "$base").remove("tarif_${Kind.STROM}$at").apply(); Db.changed()
    }

    /** Merkt sich den bisherigen festen Preis für die Tage davor und schaltet den Börsenpreis ein. */
    private fun startDynamic(today: LocalDate) {
        if (dynamicSince != null) return
        val old = price(Kind.STROM, today)
        p.edit().putString("preis_${Kind.STROM}$at", "${old.perUnit}").putString("grund_${Kind.STROM}$at", "${old.basePerMonth}")
            .putString("dyn_seit$at", "$today").putBoolean("boerse", true).apply()
    }

    var boerse: Boolean
        get() = p.getBoolean("boerse", true)
        set(v) { p.edit().putBoolean("boerse", v).apply(); Db.changed() }
    var boerseTried: Long
        get() = p.getLong("boerse_versuch", 0)
        set(v) = p.edit().putLong("boerse_versuch", v).apply()
    var boerseError: String?
        get() = p.getString("boerse_fehler", null)
        set(v) = p.edit().putString("boerse_fehler", v).apply()

    /** Ab diesem Tag gilt der dynamische Tarif, davor der feste Preis. Null heißt: kein dynamischer Tarif. */
    val dynamicSince: LocalDate? get() = p.getString("dyn_seit$at", null)?.let(LocalDate::parse)
    fun isDynamic(day: LocalDate) = boerse && dynamicSince?.let { day >= it } == true

    /** Was in Euro je kWh zum Börsenpreis dazukommt, mit Mehrwertsteuer: Netz, Abgaben, Anbieter. */
    fun surcharge(day: LocalDate) = tariff(Kind.STROM)?.takeIf { it.dynamic }?.at(day)?.perUnit ?: p.getString("dyn_aufschlag$at", null)?.toDoubleOrNull() ?: 0.0
    fun endPrice(boerse: Double, day: LocalDate) = boerse * 1.19 + surcharge(day)

    /** Grundpreis im Monat, der an diesem Tag gilt. */
    fun base(k: Kind, day: LocalDate): Double =
        if (k != Kind.STROM || !isDynamic(day)) price(k, day).basePerMonth
        else tariff(k)?.takeIf { it.dynamic }?.at(day)?.basePerMonth ?: p.getString("dyn_grund$at", null)?.toDoubleOrNull() ?: 0.0

    fun live(meterId: Long): Pair<Double, Long>? =
        p.getString("live_$meterId", null)?.split("|")?.let { it[0].toDouble() to it[1].toLong() }
    /** Die Leistung ist aus dem Zählerstand gerechnet, nicht vom Zähler gemeldet. */
    fun liveApprox(meterId: Long) = p.getString("live_$meterId", null)?.contains("|ca") == true
    /** Zeitraum, aus dem die gerechnete Leistung stammt. */
    fun liveSpan(meterId: Long): Pair<Long, Long>? = p.getString("live_$meterId", null)?.split("|")?.takeIf { it.size == 5 }?.let { it[3].toLong() to it[4].toLong() }
    fun liveSilent(meterId: Long) = p.getBoolean("stumm_$meterId", false)
    /** Letzter vom Anbieter gemeldeter Zählerstand, in der Einheit des Zählers. */
    fun counter(meterId: Long): Pair<Double, Long>? =
        p.getString("stand_$meterId", null)?.split("|")?.let { (v, t) -> v.toDouble() to t.toLong() }
    fun setLive(m: Meter, l: Live) {
        if (m.kind == Kind.STROM) {
            p.edit().putBoolean("stumm_${m.id}", l.silent).apply()
            if (l.silent) p.edit().remove("live_${m.id}").apply()
            l.watt?.let { setLive(m.id, it, l.ts, l.mean) }
        }
        l.counter?.let { p.edit().putString("stand_${m.id}", "$it|${l.ts}").apply() }
    }
    fun setLive(meterId: Long, watt: Double, ts: Long, mean: Mean? = null) = p.edit().putString("live_$meterId", "$watt|$ts" + (mean?.let { "|ca|${it.from}|${it.to}" } ?: "")).apply()

    /** Zugang zum Zählerheld-Konto, verschlüsselt. Null heißt: nicht angemeldet. */
    val account: String? get() = p.getString("konto", null)
    val accountMail: String get() = p.getString("konto_mail", null).orEmpty()
    /** Zählerheld Plus läuft gerade. Gilt auch ohne Internet bis zum Enddatum, der letzte Tag zählt mit. */
    val plus: Boolean get() = account != null && try { java.time.LocalDate.parse(accountPlus, java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy")) >= java.time.LocalDate.now() } catch (e: java.time.format.DateTimeParseException) { false }
    /** Letzter Tag von Zählerheld Plus als Datum, leer ohne Plus. */
    var accountPlus: String
        get() = p.getString("accountPlus", null).orEmpty()
        set(v) = p.edit().putString("accountPlus", v).apply()
    var accountCredits: Int
        get() = p.getInt("konto_guthaben", 0)
        set(v) = p.edit().putInt("konto_guthaben", v).apply()
    fun setAccount(sealed: String?, mail: String?) { p.edit().putString("konto", sealed).putString("konto_mail", mail).remove("konto_guthaben").remove("accountPlus").apply(); Db.changed() }

    /** Der eingetragene Abschlag, sonst der Betrag aus dem Vertrag dieser Wohnung. */
    fun advance(k: Kind): Double? = ownAdvance(k) ?: Db.get(ctx).contracts(at.removePrefix("@").ifEmpty { Place.HOME })
        .filter { it.branch == when (k) { Kind.STROM -> Branch.STROM; Kind.HEIZUNG -> Branch.WAERME; Kind.WASSER -> Branch.WASSER } }.mapNotNull { it.monthly }.takeIf { it.isNotEmpty() }?.sum()?.takeIf { it > 0 }

    /** Monatlicher Abschlag in Euro für diese Wohnung, null ohne Angabe. */
    fun ownAdvance(k: Kind): Double? = p.getString("abschlag_$k$at", null)?.toDoubleOrNull()?.takeIf { it > 0 }
    fun setAdvance(k: Kind, v: Double?) { p.edit().apply { if (v == null || v <= 0) remove("abschlag_$k$at") else putString("abschlag_$k$at", "$v") }.apply(); Db.changed() }

    var remind: Remind
        get() = Remind.entries.firstOrNull { it.name == p.getString("erinnerung", null) } ?: Remind.AUS
        set(v) { p.edit().putString("erinnerung", v.name).remove("erinnert").apply(); Db.changed() }
    var reminded: Long
        get() = p.getLong("erinnert", 0)
        set(v) = p.edit().putLong("erinnert", v).apply()

    /** Was in die Sicherung gehört. Zugangsdaten und Abrufstände bleiben draußen. */
    private fun saved(key: String) = listOf("preis_", "grund_", "tarif_", "dyn_", "abschlag_").any(key::startsWith) || key in listOf("boerse", "wohnung", "aussehen", "farben")
    fun export(): org.json.JSONObject = org.json.JSONObject().apply { p.all.filterKeys(::saved).forEach { (k, v) -> put(k, v) } }
    fun import(o: org.json.JSONObject) {
        val e = p.edit(); p.all.keys.filter(::saved).forEach { e.remove(it) }
        for (k in o.keys()) if (saved(k)) when (k.substringBefore('@')) {
            "boerse" -> e.putBoolean(k, o.getBoolean(k))
            "dyn_seit" -> e.putString(k, LocalDate.parse(o.getString(k)).toString())
            else -> e.putString(k, o.getString(k))
        }
        e.apply()
    }

    fun lastSync(connectionId: Long) = p.getLong("sync_$connectionId", 0)
    fun error(connectionId: Long): String? = p.getString("fehler_$connectionId", null)
    fun setSynced(connectionId: Long, error: String?) {
        p.edit().apply {
            if (error == null) { putLong("sync_$connectionId", System.currentTimeMillis() / 1000); remove("fehler_$connectionId") }
            else putString("fehler_$connectionId", error)
        }.apply()
        Db.changed()
    }
}

/** Zugangsdaten liegen nur verschlüsselt auf dem Gerät; der Schlüssel verlässt den Android-Keystore nie. */
object Vault {
    private const val ALIAS = "oneenergie"

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build()
            )
        }.generateKey()
    }

    fun seal(text: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        return Base64.encodeToString(c.iv + c.doFinal(text.toByteArray()), Base64.NO_WRAP)
    }

    fun open(sealed: String): String = try {
        val b = Base64.decode(sealed, Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, b, 0, 12)) }
        String(c.doFinal(b, 12, b.size - 12))
    } catch (e: Exception) {
        // Nach einem Handywechsel ist die Datenbank wieder da, der Schlüssel aber nicht.
        throw ProviderException("Bitte neu anmelden, die gespeicherten Zugangsdaten gelten nur auf dem alten Gerät.")
    }
}
