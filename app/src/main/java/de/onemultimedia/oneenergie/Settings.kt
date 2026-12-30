package de.onemultimedia.oneenergie

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.time.LocalDate
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Preise in Euro je Basiseinheit und Euro je Monat. */
data class Price(val perUnit: Double, val basePerMonth: Double)

class Household(val house: Boolean, val area: Double, val people: Int, val electricWater: Boolean)
enum class Look(val title: String) { HELL("Hell"), SYSTEM("System"), DUNKEL("Dunkel") }
enum class Remind(val title: String, val days: Int) { AUS("Aus", 0), WOCHE("Wöchentlich", 7), MONAT("Monatlich", 30), QUARTAL("Alle 3 Monate", 91) }

class Settings(ctx: Context) {
    private val p = ctx.applicationContext.getSharedPreferences("einstellungen", Context.MODE_PRIVATE)

    private fun manual(k: Kind) = Price(p.getString("preis_$k", null)?.toDoubleOrNull() ?: 0.0, p.getString("grund_$k", null)?.toDoubleOrNull() ?: 0.0)

    fun tariff(k: Kind): Tariff? = Tariffs.byId(p.getString("tarif_$k", null))

    /** Fester Preis an diesem Tag. Mit dynamischem Tarif ist das der Preis, der davor galt. */
    fun price(k: Kind, day: LocalDate = LocalDate.now()): Price =
        tariff(k)?.takeIf { !it.dynamic }?.at(day)?.let { Price(it.perUnit, it.basePerMonth) } ?: manual(k)

    fun setPrice(k: Kind, v: Price) {
        p.edit().putString("preis_$k", "${v.perUnit}").putString("grund_$k", "${v.basePerMonth}").remove("tarif_$k").apply()
        if (k == Kind.STROM) p.edit().remove("dyn_seit").apply()
        Db.changed()
    }

    fun setTariff(t: Tariff, today: LocalDate = LocalDate.now()) {
        if (t.dynamic) startDynamic(today)
        p.edit().putString("tarif_${t.kind}", t.id).apply()
        if (t.kind == Kind.STROM && !t.dynamic) p.edit().remove("dyn_seit").apply()
        Db.changed()
    }

    fun setOwnDynamic(surcharge: Double, base: Double, today: LocalDate = LocalDate.now()) {
        startDynamic(today)
        p.edit().putString("dyn_aufschlag", "$surcharge").putString("dyn_grund", "$base").remove("tarif_${Kind.STROM}").apply(); Db.changed()
    }

    /** Merkt sich den bisherigen festen Preis für die Tage davor und schaltet den Börsenpreis ein. */
    private fun startDynamic(today: LocalDate) {
        if (dynamicSince != null) return
        val old = price(Kind.STROM, today)
        p.edit().putString("preis_${Kind.STROM}", "${old.perUnit}").putString("grund_${Kind.STROM}", "${old.basePerMonth}")
            .putString("dyn_seit", "$today").putBoolean("boerse", true).apply()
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
    val dynamicSince: LocalDate? get() = p.getString("dyn_seit", null)?.let(LocalDate::parse)
    fun isDynamic(day: LocalDate) = boerse && dynamicSince?.let { day >= it } == true

    /** Was in Euro je kWh zum Börsenpreis dazukommt, mit Mehrwertsteuer: Netz, Abgaben, Anbieter. */
    fun surcharge(day: LocalDate) = tariff(Kind.STROM)?.takeIf { it.dynamic }?.at(day)?.perUnit ?: p.getString("dyn_aufschlag", null)?.toDoubleOrNull() ?: 0.0
    fun endPrice(boerse: Double, day: LocalDate) = boerse * 1.19 + surcharge(day)

    /** Grundpreis im Monat, der an diesem Tag gilt. */
    fun base(k: Kind, day: LocalDate): Double =
        if (k != Kind.STROM || !isDynamic(day)) price(k, day).basePerMonth
        else tariff(k)?.takeIf { it.dynamic }?.at(day)?.basePerMonth ?: p.getString("dyn_grund", null)?.toDoubleOrNull() ?: 0.0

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
    /** Ende von HolDir Plus als Datum, leer ohne Plus. */
    var accountPlus: String
        get() = p.getString("accountPlus", null).orEmpty()
        set(v) = p.edit().putString("accountPlus", v).apply()
    var accountCredits: Int
        get() = p.getInt("konto_guthaben", 0)
        set(v) = p.edit().putInt("konto_guthaben", v).apply()
    fun setAccount(sealed: String?, mail: String?) { p.edit().putString("konto", sealed).putString("konto_mail", mail).remove("konto_guthaben").apply(); Db.changed() }

    /** Monatlicher Abschlag in Euro, null ohne Angabe. */
    fun advance(k: Kind): Double? = p.getString("abschlag_$k", null)?.toDoubleOrNull()?.takeIf { it > 0 }
    fun setAdvance(k: Kind, v: Double?) { p.edit().apply { if (v == null || v <= 0) remove("abschlag_$k") else putString("abschlag_$k", "$v") }.apply(); Db.changed() }

    var household: Household
        get() = Household(p.getBoolean("haus_haus", false), p.getString("haus_flaeche", null)?.toDoubleOrNull() ?: 0.0, p.getInt("haus_personen", 0), p.getBoolean("haus_warmwasser", false))
        set(v) { p.edit().putBoolean("haus_haus", v.house).putString("haus_flaeche", "${v.area}").putInt("haus_personen", v.people).putBoolean("haus_warmwasser", v.electricWater).apply(); Db.changed() }

    var look: Look
        get() = Look.entries.firstOrNull { it.name == p.getString("darstellung", null) } ?: Look.SYSTEM
        set(v) { p.edit().putString("darstellung", v.name).apply(); Db.changed() }
    var remind: Remind
        get() = Remind.entries.firstOrNull { it.name == p.getString("erinnerung", null) } ?: Remind.AUS
        set(v) { p.edit().putString("erinnerung", v.name).remove("erinnert").apply(); Db.changed() }
    var reminded: Long
        get() = p.getLong("erinnert", 0)
        set(v) = p.edit().putLong("erinnert", v).apply()

    /** Was in die Sicherung gehört. Zugangsdaten und Abrufstände bleiben draußen. */
    private fun saved(key: String) = listOf("preis_", "grund_", "tarif_", "dyn_", "abschlag_", "haus_").any(key::startsWith) || key == "boerse"
    fun export(): org.json.JSONObject = org.json.JSONObject().apply { p.all.filterKeys(::saved).forEach { (k, v) -> put(k, v) } }
    fun import(o: org.json.JSONObject) {
        val e = p.edit(); p.all.keys.filter(::saved).forEach { e.remove(it) }
        for (k in o.keys()) if (saved(k)) when (k) {
            "boerse", "haus_haus", "haus_warmwasser" -> e.putBoolean(k, o.getBoolean(k))
            "haus_personen" -> e.putInt(k, o.getInt(k).coerceIn(0, 20))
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
