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

class Settings(ctx: Context) {
    private val p = ctx.applicationContext.getSharedPreferences("einstellungen", Context.MODE_PRIVATE)

    fun price(k: Kind) = Price(p.getString("preis_$k", null)?.toDoubleOrNull() ?: 0.0, p.getString("grund_$k", null)?.toDoubleOrNull() ?: 0.0)
    fun setPrice(k: Kind, v: Price) {
        p.edit().putString("preis_$k", "${v.perUnit}").putString("grund_$k", "${v.basePerMonth}").apply(); Db.changed()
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

    /** Aufschlag des dynamischen Tarifs in Euro je kWh mit Mehrwertsteuer: Netz, Abgaben, Anbieter. */
    val surcharge get() = p.getString("dyn_aufschlag", null)?.toDoubleOrNull() ?: 0.0
    /** Ab diesem Tag gilt der dynamische Tarif, davor der feste Preis. Null heißt: kein dynamischer Tarif. */
    val dynamicSince: LocalDate? get() = p.getString("dyn_seit", null)?.let(LocalDate::parse)
    fun setDynamic(on: Boolean, surcharge: Double, today: LocalDate = LocalDate.now()) {
        p.edit().putString("dyn_aufschlag", "$surcharge").putString("dyn_seit", if (on) "${dynamicSince ?: today}" else null).apply(); Db.changed()
    }
    fun endPrice(boerse: Double) = boerse * 1.19 + surcharge

    fun live(meterId: Long): Pair<Double, Long>? =
        p.getString("live_$meterId", null)?.split("|")?.let { (w, t) -> w.toDouble() to t.toLong() }
    fun setLive(meterId: Long, watt: Double, ts: Long) = p.edit().putString("live_$meterId", "$watt|$ts").apply()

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
