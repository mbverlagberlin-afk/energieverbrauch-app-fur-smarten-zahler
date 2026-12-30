package de.onemultimedia.oneenergie

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.roundToInt

private fun percent(v: Double) = (v * 100).roundToInt().let { if (it > 0) "+$it %" else if (it < 0) "−${-it} %" else "gleich" }
private fun signed(v: Double) = (if (v > 0) "+" else "−") + euro(abs(v))

@Composable
fun BillsScreen(onAccount: () -> Unit) {
    val c = LocalPalette.current
    var editing by remember { mutableStateOf<Bill?>(null) }
    var adding by remember { mutableStateOf(false) }
    var found by remember { mutableStateOf<Found?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    val ctx = LocalContext.current
    val bills = loaded { x -> Db.get(x).let { d -> val p = d.place().uid; d.bills().filter { it.place == p } } }
    // Beim Öffnen, nach dem Anmelden und nach jeder eigenen Änderung mit dem Konto abgleichen
    val stamp = loaded { (Settings(it).account != null) to Db.get(it).billsOut().toString().hashCode() }
    LaunchedEffect(stamp) { if (stamp?.first == true) problem = Account.sync(ctx) }
    if (adding || editing != null || found != null) { BillForm(editing, bills?.firstOrNull(), found) { adding = false; editing = null; found = null }; return }
    var chosen by remember { mutableStateOf<Long?>(null) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(12.dp)) {
        Title("Nebenkosten")
        if (bills == null) return@Column
        if (bills.isEmpty()) {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.hero).padding(24.dp), Arrangement.spacedBy(12.dp)) {
                Text("Was ist teurer geworden?", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Text("Trage die Grunddaten deiner Betriebskostenabrechnung ein. Ab der zweiten siehst du für jeden Posten, was gestiegen und was gesunken ist.", color = LocalPalette.current.soft)
            }
            Text("Kennt die App deinen Verbrauch für Heizung oder Wasser aus demselben Zeitraum, prüft sie auch, ob die abgerechnete Menge dazu passt.", color = c.ink2, fontSize = 14.sp)
        }
        val b = bills.firstOrNull { it.id == chosen } ?: bills.firstOrNull()
        if (b != null) {
            Hero(b)
            bills.getOrNull(bills.indexOf(b) + 1)?.let { ComparisonCard(Bills.compare(b, it)) }
            loaded(b) { Bills.check(it, b) }?.takeIf { it.isNotEmpty() }?.let { CheckCard(it) }
            if (bills.size > 1) Years(bills, b) { chosen = it.id }
            Items(b)
            OutlinedButton({ editing = b }, Modifier.fillMaxWidth().height(48.dp)) { Text("Abrechnung ${b.title} bearbeiten") }
        }
        Button({ adding = true }, Modifier.fillMaxWidth().height(48.dp)) { Text("Abrechnung eintragen") }
        ReadCard(problem, onAccount) { found = it }
        AdBanner()
        if (b != null) Text("Der Vergleich hilft beim Einordnen und ersetzt keine Rechtsberatung.", color = c.ink2, fontSize = 13.sp)
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun Hero(b: Bill) {
    val soft = LocalPalette.current.soft
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(LocalPalette.current.hero).padding(20.dp), Arrangement.spacedBy(4.dp)) {
        Text("Abrechnung ${b.title}", color = soft, fontSize = 14.sp)
        Text(euro(b.total), color = Color.White, fontSize = 38.sp, fontWeight = FontWeight.Bold)
        Text("${euro(b.total / b.days * 365.25 / 12)} im Monat", color = soft, fontSize = 14.sp)
        b.due?.let { d -> Text(if (abs(d) < .005) "Genau ausgeglichen" else if (d > 0) "Nachzahlung ${euro(d)}" else "Guthaben ${euro(-d)}", Modifier.padding(top = 8.dp), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold) }
    }
}

@Composable
private fun ComparisonCard(v: Comparison) {
    val c = LocalPalette.current
    CardBox {
        Text("Vergleich mit ${v.old.title}", fontSize = 18.sp, fontWeight = FontWeight.Bold)
        val d = v.new.total - v.oldTotal
        Text(if (abs(d) < 1) "Insgesamt gleich geblieben" else "Insgesamt ${euro(abs(d))} ${if (d > 0) "teurer" else "günstiger"} (${percent(d / v.oldTotal)})", fontWeight = FontWeight.SemiBold)
        @Composable
        fun group(name: String, color: Color, list: List<Change>) {
            if (list.isEmpty()) return
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).clip(RoundedCornerShape(3.dp)).background(color)); Text(name, Modifier.padding(start = 8.dp), color = c.ink2, fontSize = 14.sp)
            }
            list.forEach { x ->
                Row(Modifier.fillMaxWidth()) {
                    Column(Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(x.post.title, fontWeight = FontWeight.SemiBold)
                        if (x.usage != null && x.price != null) Text("Verbrauch ${percent(x.usage)}, Preis ${percent(x.price)}", color = c.ink2, fontSize = 13.sp)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(if (x.same) euro(x.new) else signed(x.diff), fontWeight = FontWeight.Bold)
                        if (!x.same && x.old > 0) Text(percent(x.diff / x.old), color = c.ink2, fontSize = 13.sp)
                    }
                }
            }
        }
        group("Teurer geworden", c.bad, v.changes.filter { !it.same && it.diff > 0 })
        group("Günstiger geworden", c.good, v.changes.filter { !it.same && it.diff < 0 }.reversed())
        group("Gleich geblieben", c.track, v.changes.filter { it.same })
        if (v.added.isNotEmpty()) Text("Neu dabei: ${v.added.joinToString { it.title }}", fontSize = 14.sp)
        if (v.gone.isNotEmpty()) Text("Nicht mehr dabei: ${v.gone.joinToString { it.title }}", fontSize = 14.sp)
        if (v.scaled) Text("Die Zeiträume sind verschieden lang. ${v.old.title} ist auf ${v.new.days} Tage umgerechnet.", color = c.ink2, fontSize = 13.sp)
    }
}

@Composable
private fun CheckCard(list: List<Check>) {
    val c = LocalPalette.current
    CardBox {
        Text("Abgerechnet und selbst gemessen", fontSize = 18.sp, fontWeight = FontWeight.Bold)
        list.forEach { k ->
            val d = k.billed / k.measured - 1
            Column {
                Text(k.title, fontWeight = FontWeight.SemiBold)
                Row(Modifier.fillMaxWidth()) { Text("Laut Abrechnung", Modifier.weight(1f), color = c.ink2, fontSize = 14.sp); Text("${num(k.billed)} ${k.unit}") }
                Row(Modifier.fillMaxWidth()) { Text("Von deinen Zählern", Modifier.weight(1f), color = c.ink2, fontSize = 14.sp); Text("${num(k.measured)} ${k.unit}") }
                Text(if (abs(d) <= .05) "Passt zusammen." else "Abweichung ${percent(d)}. Prüfe, ob alle Zähler und derselbe Zeitraum erfasst sind, und frag sonst bei der Hausverwaltung nach.", fontSize = 14.sp)
            }
        }
    }
}

@Composable
private fun Years(bills: List<Bill>, current: Bill, onPick: (Bill) -> Unit) {
    val c = LocalPalette.current
    // Auf ein Jahr gerechnet, damit kurze Zeiträume nicht günstig aussehen
    fun year(b: Bill) = b.total / b.days * 365
    val max = bills.maxOf { year(it) }
    CardBox {
        Text("Alle Jahre", fontSize = 18.sp, fontWeight = FontWeight.Bold)
        bills.forEach { b ->
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { onPick(b) }.padding(vertical = 4.dp)) {
                Row(Modifier.fillMaxWidth()) {
                    Text(b.title, Modifier.weight(1f), fontWeight = if (b == current) FontWeight.Bold else FontWeight.Normal)
                    Text(euro(b.total), fontWeight = FontWeight.SemiBold)
                }
                Box(Modifier.padding(top = 6.dp).fillMaxWidth((year(b) / max).toFloat().coerceIn(.02f, 1f)).height(10.dp).clip(RoundedCornerShape(topEnd = 4.dp, bottomEnd = 4.dp)).background(if (b == current) c.strom else c.strom.copy(alpha = .4f)))
            }
        }
        Text("Balken auf ein Jahr gerechnet. Antippen zeigt die Abrechnung.", color = c.ink2, fontSize = 13.sp)
    }
}

@Composable
private fun Items(b: Bill) {
    val c = LocalPalette.current
    CardBox {
        Text("Posten", fontSize = 18.sp, fontWeight = FontWeight.Bold)
        b.items.entries.sortedByDescending { it.value.cost }.forEachIndexed { i, (p, x) ->
            if (i > 0) HorizontalDivider(color = c.line)
            Row(Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) { Text(p.title); x.usage?.let { Text("${num(it)} ${p.unit}", color = c.ink2, fontSize = 13.sp) } }
                Text(euro(x.cost), fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun BillForm(old: Bill?, latest: Bill?, found: Found?, onClose: () -> Unit) {
    val ctx = LocalContext.current; val c = LocalPalette.current; val scope = rememberCoroutineScope()
    val lastYear = LocalDate.now().minusYears(1)
    var from by remember { mutableStateOf(old?.from ?: found?.from ?: latest?.to?.plusDays(1)?.takeIf { it.plusYears(1) <= LocalDate.now() } ?: lastYear.withDayOfYear(1)) }
    var to by remember { mutableStateOf(old?.to ?: found?.to ?: from.plusYears(1).minusDays(1)) }
    var picking by remember { mutableStateOf<Boolean?>(null) }
    var prepaid by remember { mutableStateOf((old?.prepaid ?: found?.prepaid)?.let(::plain) ?: "") }
    var asking by remember { mutableStateOf(false) }
    val cost = remember { mutableStateMapOf<Post, String>().apply { (old?.items ?: found?.items)?.forEach { (p, i) -> put(p, plain(i.cost)) } } }
    val usage = remember { mutableStateMapOf<Post, String>().apply { (old?.items ?: found?.items)?.forEach { (p, i) -> i.usage?.let { put(p, plain(it)) } } } }
    val fine = (cost.values + usage.values + prepaid).all { it.isBlank() || parseNumber(it, true) != null }
    // Verbrauch ohne Kosten ginge beim Speichern verloren
    val lonely = Post.entries.firstOrNull { !usage[it].isNullOrBlank() && cost[it].isNullOrBlank() }
    val items = Post.entries.mapNotNull { p -> cost[p]?.let { parseNumber(it, true) }?.let { c -> p to Item(c, usage[p]?.let { parseNumber(it, true) }) } }.toMap()
    FormPage(if (old == null) "Neue Abrechnung" else "Abrechnung", onClose, form = {
        if (found != null) Text("${found.items.size} Posten erkannt. Bitte vergleiche alles mit deiner Abrechnung, bevor du speicherst.", fontWeight = FontWeight.SemiBold)
        Text("Zeitraum", fontWeight = FontWeight.Bold, fontSize = 18.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ picking = true }, Modifier.weight(1f)) { Text("Von ${from.format(de("dd.MM.yyyy"))}") }
            OutlinedButton({ picking = false }, Modifier.weight(1f)) { Text("Bis ${to.format(de("dd.MM.yyyy"))}") }
        }
        if (to <= from) Text("Das Ende muss nach dem Anfang liegen.", color = c.error, fontSize = 14.sp)
        Text("Dein Anteil", fontWeight = FontWeight.Bold, fontSize = 18.sp)
        Text("Trage ein, was in deiner Abrechnung bei dir steht, nicht die Kosten für das ganze Haus. Leere Felder zählen nicht mit.", color = c.ink2, fontSize = 14.sp)
        Post.entries.forEach { p ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumberField(cost[p] ?: "", { cost[p] = it }, p.title, "€", Modifier.weight(1.4f))
                p.unit?.let { u -> NumberField(usage[p] ?: "", { usage[p] = it }, "Verbrauch", u, Modifier.weight(1f)) }
            }
        }
        lonely?.let { Text("${it.title}: Bitte auch die Kosten eintragen.", color = c.error, fontSize = 14.sp) }
        NumberField(prepaid, { prepaid = it }, "Vorauszahlungen zusammen", "€", Modifier.fillMaxWidth())
        if (items.isNotEmpty()) Row(Modifier.fillMaxWidth()) { Text("Summe", Modifier.weight(1f), fontWeight = FontWeight.Bold); Text(euro(items.values.sumOf { it.cost }), fontWeight = FontWeight.Bold) }
    }) {
        Button({
            val b = Bill(from, to, items, parseNumber(prepaid, true), old?.id ?: 0).let { n -> if (old == null) n else n.copy(uid = old.uid, updated = old.updated) }
            scope.launch(Dispatchers.IO) { val db = Db.get(ctx); val p = db.places().firstOrNull { it.uid == old?.place } ?: db.place(); db.putBill(b.copy(place = p.uid, placeName = p.name)) }.invokeOnCompletion { onClose() }
        }, Modifier.fillMaxWidth().height(48.dp), enabled = fine && lonely == null && items.isNotEmpty() && to > from) { Text("Speichern") }
        if (old != null) TextButton({ asking = true }) { Text("Abrechnung löschen", color = c.error) }
    }
    picking?.let { start ->
        DayPicker(if (start) from else to, { picking = null }) { d ->
            // Meist sind es zwölf Monate, das Ende lässt sich danach noch ändern
            if (start) { from = d; to = d.plusYears(1).minusDays(1) } else to = d
            picking = null
        }
    }
    if (asking && old != null) AlertDialog({ asking = false }, text = { Text("Abrechnung ${old.title} löschen?") },
        confirmButton = { TextButton({ asking = false; scope.launch(Dispatchers.IO) { Db.get(ctx).deleteBill(old.id) }.invokeOnCompletion { onClose() } }) { Text("Löschen", color = c.error) } },
        dismissButton = { TextButton({ asking = false }) { Text("Abbrechen") } })
}
