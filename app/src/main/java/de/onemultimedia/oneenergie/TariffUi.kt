package de.onemultimedia.oneenergie

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate

/** Strom und Heizung in Cent, Wasser in Euro. */
private fun scale(k: Kind) = if (k == Kind.WASSER) 1.0 else 100.0
private fun unit(k: Kind) = if (k == Kind.WASSER) "€/m³" else "ct/kWh"
private fun amountText(k: Kind, perUnit: Double, base: Double, dynamic: Boolean) =
    (if (dynamic) "Börsenpreis + " else "") + "${num(perUnit * scale(k), 2)} ${unit(k)}" + if (base > 0) " · ${euro(base)} im Monat" else ""

@Composable
fun TariffCard(s: Settings, onPick: (Kind) -> Unit) {
    val c = LocalPalette.current; val today = LocalDate.now()
    CardBox {
        Text("Deine Tarife", fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
        Kind.entries.forEach { k ->
            val t = s.tariff(k); val dynamic = k == Kind.STROM && s.dynamicSince != null; val p = s.price(k, today)
            Row(Modifier.fillMaxWidth().clickable { onPick(k) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(k.icon), null, Modifier.size(22.dp), tint = c.of(k))
                Column(Modifier.padding(start = 12.dp).weight(1f)) {
                    Text(k.title, fontWeight = FontWeight.SemiBold)
                    Text(t?.title ?: if (dynamic) "Eigener dynamischer Tarif" else if (p.perUnit > 0) "Eigener Preis" else "Tarif auswählen oder Preis eintragen", color = c.ink2, fontSize = 14.sp)
                    if (dynamic) Text(amountText(k, s.surcharge(today), s.base(k, today), true), color = c.ink2, fontSize = 14.sp)
                    else if (p.perUnit > 0) Text(amountText(k, p.perUnit, p.basePerMonth, false), color = c.ink2, fontSize = 14.sp)
                }
                Icon(painterResource(R.drawable.i_chevron_right), null, tint = c.ink2)
            }
        }
    }
}

private const val OWN = "eigen"

@Composable
fun TariffPage(k: Kind, onClose: () -> Unit) {
    val ctx = LocalContext.current; val c = LocalPalette.current; val s = remember { Settings(ctx) }; val today = LocalDate.now()
    fun text(v: Double) = if (v > 0) plain(v) else ""
    var chosen by remember { mutableStateOf(s.tariff(k)?.id ?: if (k == Kind.STROM && s.dynamicSince != null) Tariffs.OWN_DYNAMIC else OWN) }
    val own = remember { s.price(k, today) }
    var price by remember { mutableStateOf(text(own.perUnit * scale(k))) }
    var base by remember { mutableStateOf(text(own.basePerMonth)) }
    var extra by remember { mutableStateOf(if (chosen == Tariffs.OWN_DYNAMIC) text(s.surcharge(today) * 100) else "") }

    @Composable
    fun Save() {
        val ok = when (chosen) {
            OWN -> listOf(price, base).all { it.isBlank() || parseNumber(it) != null }
            Tariffs.OWN_DYNAMIC -> parseNumber(extra) != null && (base.isBlank() || parseNumber(base) != null)
            else -> true
        }
        Button({
            when (chosen) {
                OWN -> s.setPrice(k, Price((parseNumber(price) ?: 0.0) / scale(k), parseNumber(base) ?: 0.0))
                Tariffs.OWN_DYNAMIC -> s.setOwnDynamic(parseNumber(extra)!! / 100, parseNumber(base) ?: 0.0)
                else -> s.setTariff(Tariffs.byId(chosen)!!)
            }
            Sync.now(ctx); onClose()
        }, enabled = ok) { Text("Tarif speichern") }
    }

    @Composable
    fun Option(id: String, title: String, lines: List<String>) =
        Row(Modifier.fillMaxWidth().selectable(chosen == id, role = Role.RadioButton) { chosen = id }.padding(vertical = 8.dp), verticalAlignment = Alignment.Top) {
            RadioButton(chosen == id, null, Modifier.padding(top = 2.dp))
            Column(Modifier.padding(start = 12.dp).weight(1f)) {
                Text(title)
                lines.forEach { Text(it, color = c.ink2, fontSize = 13.sp) }
            }
        }

    FormPage("${k.title}: Tarif", onClose, form = {
        Text("Eigener Vertrag", fontWeight = FontWeight.SemiBold)
        Option(OWN, "Eigener Preis", listOf("Steht auf deiner Rechnung"))
        if (chosen == OWN) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NumberField(price, { price = it }, "Preis", unit(k), Modifier.weight(1f))
            NumberField(base, { base = it }, "Grundpreis", "€/Monat", Modifier.weight(1f))
        }
        if (chosen == OWN) Save()
        if (k == Kind.STROM) {
            Option(Tariffs.OWN_DYNAMIC, "Eigener dynamischer Tarif", listOf("Für alle anderen Anbieter, zum Beispiel EnBW, E.ON, Vattenfall, GASAG, 1KOMMA5°, naturstrom oder LichtBlick"))
            if (chosen == Tariffs.OWN_DYNAMIC) {
                Text("Im Vertrag steht der Aufschlag als „Verbrauchspreis“ oder „Arbeitspreis ohne Börsenpreis“, mit Mehrwertsteuer. Die Mehrwertsteuer auf den Börsenpreis rechnet die App dazu.", color = c.ink2, fontSize = 13.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumberField(extra, { extra = it }, "Aufschlag", "ct/kWh", Modifier.weight(1f))
                    NumberField(base, { base = it }, "Grundpreis", "€/Monat", Modifier.weight(1f))
                }
                Save()
            }
        }
        Tariffs.all.filter { it.kind == k }.groupBy { it.group }.forEach { (g, list) ->
            Text(if ("Berlin" in g) g else "$g in Berlin", fontWeight = FontWeight.SemiBold)
            list.forEach { t ->
                val now = t.at(today)
                Option(t.id, t.title, listOfNotNull(
                    amountText(k, now.perUnit, now.basePerMonth, t.dynamic),
                    t.next(today)?.let { "Ab ${it.from.format(de("d. MMMM yyyy"))}: ${amountText(k, it.perUnit, it.basePerMonth, t.dynamic)}" }, t.note
                ))
                if (chosen == t.id) Save()
            }
        }
        Text("Preise mit Mehrwertsteuer, geprüft am ${Tariffs.checked.format(de("d. MMMM yyyy"))}. Es zählt, was in deinem Vertrag steht." +
            when (k) {
                Kind.STROM -> " Bei dynamischen Tarifen sind Netz, Abgaben und Steuern für Berlin und 30 € im Jahr für den Smart Meter eingerechnet."
                Kind.WASSER -> " Die Wasserpreise für 2027 sind beschlossen, die Genehmigung stand da noch aus."
                Kind.HEIZUNG -> ""
            }, color = c.ink2, fontSize = 13.sp)
    }) {}
}
