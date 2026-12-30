package de.onemultimedia.oneenergie

import java.time.LocalDate
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.text.input.KeyboardType
import kotlinx.coroutines.launch

/** Wohnungen mit Fläche und Bundesland, dazu die Verträge der gewählten Wohnung. */
@Composable
fun PlaceScreen(onClose: () -> Unit) {
    val ctx = LocalContext.current; val c = LocalPalette.current
    var editing by remember { mutableStateOf<Place?>(null) }
    var contract by remember { mutableStateOf<Contract?>(null) }
    val data = loaded { x -> Db.get(x).let { Triple(it.places(), it.place(), it.contracts(it.place().uid)) } }
    editing?.let { p -> PlaceForm(p, data?.first?.none { it.uid == p.uid } == true) { editing = null }; return }
    contract?.let { k -> ContractForm(k, data?.third?.none { it.uid == k.uid } == true) { contract = null }; return }
    androidx.activity.compose.BackHandler(onBack = onClose)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) { IconButton(onClose) { Icon(painterResource(R.drawable.i_arrow_back), "Zurück") }; Title("Wohnung und Verträge") }
        val (places, now, list) = data ?: return@Column
        if (places.size > 1) Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
            places.forEach { p -> FilterChip(p.uid == now.uid, { Settings(ctx).place = p.uid; Sync.refreshWidgets(ctx) }, { Text(p.name) }, leadingIcon = { Icon(painterResource(R.drawable.i_home), null, Modifier.size(18.dp)) }) }
        }
        CardBox {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(now.name, Modifier.weight(1f), fontSize = 18.sp, fontWeight = FontWeight.Bold)
                IconButton({ editing = now }) { Icon(painterResource(R.drawable.i_edit), "Wohnung bearbeiten", tint = c.ink2) }
            }
            Text(listOfNotNull(now.area?.let { "${plain(it)} m²" }, now.region).joinToString(" · ").ifEmpty { "Trage Wohnfläche und Bundesland ein. Dann zeigt die Statistik deinen Verbrauch je Quadratmeter und das Wetter dazu." }, color = c.ink2, fontSize = 14.sp)
            OutlinedButton({ editing = Place(java.util.UUID.randomUUID().toString(), "") }, Modifier.fillMaxWidth().height(48.dp)) { Text("Weitere Wohnung anlegen") }
            if (places.size > 1) Text("Zähler, Preise, Verträge und Nebenkosten gehören immer zur gewählten Wohnung. Auch die Widgets zeigen diese Wohnung.", color = c.ink2, fontSize = 13.sp)
        }
        CardBox {
            val sum = list.mapNotNull { it.monthly }
            Row(Modifier.fillMaxWidth()) {
                Text("Verträge", Modifier.alignByBaseline().weight(1f), fontSize = 18.sp, fontWeight = FontWeight.Bold)
                if (sum.isNotEmpty()) Text("${euro(sum.sum())} im Monat", Modifier.alignByBaseline(), fontWeight = FontWeight.Bold)
            }
            if (list.isEmpty()) Text("Behalte im Blick, was jeden Monat abgeht und wann du spätestens kündigen musst.", color = c.ink2, fontSize = 14.sp)
            val today = LocalDate.now()
            list.forEachIndexed { i, k ->
                if (i > 0) HorizontalDivider(color = c.line)
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { contract = k }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(c.track), Alignment.Center) { Icon(painterResource(k.branch.icon), null, Modifier.size(22.dp), tint = c.ink) }
                    Column(Modifier.padding(horizontal = 12.dp).weight(1f)) {
                        Text(k.name, fontWeight = FontWeight.SemiBold)
                        Text(if (k.number.isBlank()) k.branch.title else "${k.branch.title} · ${k.number}", color = c.ink2, fontSize = 13.sp)
                        k.cancelBy?.let { d ->
                            val soon = d in today..today.plusDays(42)
                            Text((if (d < today) "Kündigungstermin war am " else "Kündigen bis ") + d.format(de("d. MMM yyyy")), color = if (soon) c.error else c.ink2, fontSize = 13.sp, fontWeight = if (soon) FontWeight.SemiBold else FontWeight.Normal)
                        }
                    }
                    k.monthly?.let { Text(euro(it), fontWeight = FontWeight.Bold) }
                    Icon(painterResource(R.drawable.i_chevron_right), null, Modifier.padding(start = 4.dp).size(20.dp), tint = c.ink2)
                }
            }
            Button({ contract = Contract(place = now.uid, branch = Branch.STROM, name = "", monthly = null, number = "", cancelBy = null) }, Modifier.fillMaxWidth().height(48.dp)) { Text("Vertrag hinzufügen") }
        }
        Spacer(Modifier.height(12.dp))
    }
}

/** Fragt nach und führt [action] im Hintergrund aus. */
@Composable
fun Confirm(text: String, onClose: () -> Unit, action: (android.content.Context) -> Unit) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    AlertDialog(onClose, text = { Text(text) }, confirmButton = { TextButton({ scope.launch(Dispatchers.IO) { action(ctx); Sync.refreshWidgets(ctx) }.invokeOnCompletion { onClose() } }) { Text("Löschen", color = LocalPalette.current.error) } },
        dismissButton = { TextButton(onClose) { Text("Abbrechen") } })
}

@Composable
private fun PlaceForm(old: Place, new: Boolean, onClose: () -> Unit) {
    val ctx = LocalContext.current; val c = LocalPalette.current; val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(old.name) }
    var area by remember { mutableStateOf(old.area?.let(::plain) ?: "") }
    var region by remember { mutableStateOf(old.region) }
    var asking by remember { mutableStateOf(false) }
    val size = parseNumber(area)?.takeIf { it > 0 }
    FormPage(if (new) "Neue Wohnung" else "Wohnung", onClose, form = {
        OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Name") }, placeholder = { Text("Ferienwohnung") }, singleLine = true)
        NumberField(area, { area = it }, "Wohnfläche (freiwillig)", "m²", Modifier.fillMaxWidth())
        Text("Bundesland", fontWeight = FontWeight.Bold)
        Text("Nur für die Außentemperatur in der Statistik.", color = c.ink2, fontSize = 13.sp)
        @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Weather.regions.forEach { (r, _) -> FilterChip(r == region, { region = if (region == r) null else r }, { Text(r) }) }
        }
    }) {
        Button({
            scope.launch(Dispatchers.IO) {
                Db.get(ctx).putPlace(Place(old.uid, name.trim(), size, region)); if (new) Settings(ctx).place = old.uid
                if (region != old.region) Weather.retry(ctx)
            }.invokeOnCompletion { if (region != old.region && region != null) Sync.now(ctx); Sync.refreshWidgets(ctx); onClose() }
        }, Modifier.fillMaxWidth().height(48.dp), enabled = name.isNotBlank() && (area.isBlank() || size != null)) { Text("Speichern") }
        if (!new && old.uid != Place.HOME) TextButton({ asking = true }) { Text("Wohnung löschen", color = c.error) }
    }
    if (asking) Confirm("„${old.name}“ mit allen Zählern, Ablesungen, Verträgen und Nebenkostenabrechnungen löschen?", { asking = false }) { Db.get(it).deletePlace(old.uid); onClose() }
}

@Composable
private fun ContractForm(old: Contract, new: Boolean, onClose: () -> Unit) {
    val ctx = LocalContext.current; val c = LocalPalette.current; val scope = rememberCoroutineScope()
    var branch by remember { mutableStateOf(old.branch) }
    var name by remember { mutableStateOf(old.name) }
    var cost by remember { mutableStateOf(old.monthly?.let(::plain) ?: "") }
    var number by remember { mutableStateOf(old.number) }
    var until by remember { mutableStateOf(old.cancelBy) }
    var picking by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf(false) }
    FormPage(if (new) "Neuer Vertrag" else "Vertrag", onClose, form = {
        Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { Branch.entries.forEach { b -> FilterChip(b == branch, { branch = b }, { Text(b.title) }, leadingIcon = { Icon(painterResource(b.icon), null, Modifier.size(18.dp)) }) } }
        OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Anbieter") }, singleLine = true)
        NumberField(cost, { cost = it }, "Kosten im Monat (freiwillig)", "€", Modifier.fillMaxWidth())
        OutlinedTextField(number, { number = it }, Modifier.fillMaxWidth(), label = { Text("Kundennummer (freiwillig)") }, singleLine = true)
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton({ picking = true }, Modifier.weight(1f)) { Text(until?.let { "Kündigen bis ${it.format(de("dd.MM.yyyy"))}" } ?: "Kündigungstermin wählen") }
            if (until != null) TextButton({ until = null }) { Text("Entfernen") }
        }
    }) {
        Button({
            val k = old.copy(branch = branch, name = name.trim(), monthly = parseNumber(cost, true), number = number.trim(), cancelBy = until)
            scope.launch(Dispatchers.IO) { Db.get(ctx).putContract(k) }.invokeOnCompletion { onClose() }
        }, Modifier.fillMaxWidth().height(48.dp), enabled = name.isNotBlank() && (cost.isBlank() || parseNumber(cost, true) != null)) { Text("Speichern") }
        if (!new) TextButton({ asking = true }) { Text("Vertrag löschen", color = c.error) }
    }
    if (picking) DayPicker(until ?: LocalDate.now(), { picking = false }, future = true) { until = it; picking = false }
    if (asking) Confirm("Vertrag „${old.name}“ löschen?", { asking = false }) { Db.get(it).deleteContract(old.uid); onClose() }
}

/** Name, Wohnung und Umrechnung eines Zählers ändern. */
@Composable
fun MeterForm(m: Meter, places: List<Place>, onClose: () -> Unit) {
    val ctx = LocalContext.current; val c = LocalPalette.current; val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(m.name) }
    var place by remember { mutableStateOf(m.place) }
    var factor by remember { mutableStateOf(plain(m.factor)) }
    var credit by remember { mutableStateOf(if (m.credit > 0) money(m.credit) else "") }
    val f = parseNumber(factor)?.takeIf { it > 0 }; val ask = asksFactor(m.type, m.unit)
    FormPage("Zähler", onClose, form = {
        Row(verticalAlignment = Alignment.CenterVertically) { TypeTile(m.type); Text("${m.type.title}, zeigt ${m.unit}", Modifier.padding(start = 12.dp), color = c.ink2) }
        OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true)
        if (places.size > 1) { Text("Wohnung", fontWeight = FontWeight.Bold); Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { places.forEach { p -> FilterChip(p.uid == place, { place = p.uid }, { Text(p.name) }) } } }
        if (ask) FactorField(m.type, m.unit, factor) { factor = it }
        m.type.creditTitle?.let { CreditField(m.type, credit) { v -> credit = v } }
    }) {
        Button({ scope.launch(Dispatchers.IO) { Db.get(ctx).updateMeter(m.id, name.trim(), place, if (ask) f!! else m.factor, parseNumber(credit) ?: 0.0); Sync.refreshWidgets(ctx) }.invokeOnCompletion { onClose() } },
            Modifier.fillMaxWidth().height(48.dp), enabled = name.isNotBlank() && (!ask || f != null) && (credit.isBlank() || parseNumber(credit) != null)) { Text("Speichern") }
    }
}

internal fun money(v: Double): String = java.text.DecimalFormat("0.######", java.text.DecimalFormatSymbols(java.util.Locale.GERMANY)).format(v)
/** Bei Brennstoffen hängt es vom Produkt ab, wie viele kWh in einer Einheit stecken. */
internal fun asksFactor(t: Type, unit: String) = t.level || (t == Type.GAS && unit == "m³")

@Composable
fun FactorField(t: Type, unit: String, value: String, onChange: (String) -> Unit) {
    NumberField(value, onChange, "Umrechnung", "kWh je $unit", Modifier.fillMaxWidth())
    Text(when (t) { Type.OEL -> "Ein Liter Heizöl hat rund 10 kWh."; Type.PELLETS -> "Ein Kilogramm Holzpellets hat rund 4,8 kWh."; else -> "Steht auf der Gasrechnung als Brennwert × Zustandszahl, meist zwischen 9 und 11." }, color = LocalPalette.current.ink2, fontSize = 13.sp)
}

@Composable
fun CreditField(t: Type, value: String, onChange: (String) -> Unit) {
    NumberField(value, onChange, "${t.creditTitle} (freiwillig)", "€ je ${t.kind.unit}", Modifier.fillMaxWidth())
    Text(if (t == Type.SOLAR) "Die App zieht den Betrag von deinen Stromkosten ab. 7,8 Cent trägst du als 0,078 ein." else "Für Gartenwasser zahlst du meist kein Abwasser. Die App zieht den Betrag von deinen Wasserkosten ab.", color = LocalPalette.current.ink2, fontSize = 13.sp)
}
