package de.onemultimedia.oneenergie

import org.json.JSONObject
import java.time.LocalDate
import java.util.UUID

/** Die Namen stehen in gespeicherten Daten und dürfen sich nicht ändern. */
enum class Branch(val title: String, val icon: Int) {
    STROM("Strom", R.drawable.i_bolt), WAERME("Gas und Wärme", R.drawable.i_local_fire_department), WASSER("Wasser", R.drawable.i_water_drop),
    MIETE("Miete", R.drawable.i_home), INTERNET("Internet", R.drawable.i_wifi), HANDY("Handy", R.drawable.i_smartphone),
    VERSICHERUNG("Versicherung", R.drawable.i_shield), SONSTIGES("Sonstiges", R.drawable.i_description)
}

/** Ein Vertrag zur Wohnung. [monthly] in Euro, [cancelBy] ist der letzte Tag zum Kündigen. */
data class Contract(val uid: String = UUID.randomUUID().toString(), val place: String, val branch: Branch, val name: String, val monthly: Double?, val number: String, val cancelBy: LocalDate?) {
    val sort get() = branch.ordinal
    fun data(): JSONObject = JSONObject().put("branch", branch.name).put("name", name).put("number", number).apply { monthly?.let { put("monthly", it) }; cancelBy?.let { put("cancelBy", "$it") } }
    companion object {
        fun parse(uid: String, place: String, o: JSONObject) = Contract(uid, place, Branch.entries.firstOrNull { it.name == o.optString("branch") } ?: Branch.SONSTIGES, o.optString("name"),
            if (o.has("monthly")) o.getDouble("monthly") else null, o.optString("number"), o.optString("cancelBy").takeIf { it.isNotEmpty() }?.let(LocalDate::parse))
    }
}
