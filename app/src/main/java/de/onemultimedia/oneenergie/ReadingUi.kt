package de.onemultimedia.oneenergie

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

@Composable
fun CardBox(content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(LocalPalette.current.card).border(1.dp, LocalPalette.current.line, RoundedCornerShape(20.dp)).padding(16.dp), Arrangement.spacedBy(12.dp), content = content)

@Composable
fun Title(t: String) {
    val back = LocalBack.current
    if (back == null) Heading(t) else Row(verticalAlignment = Alignment.CenterVertically) { IconButton(back) { Icon(painterResource(R.drawable.i_arrow_back), "Zurück") }; Heading(t) }
}

@Composable
private fun Heading(t: String) = Text(t, Modifier.padding(vertical = 13.dp), fontSize = 24.sp, fontWeight = FontWeight.Bold)

/** Eine Seite zum Scrollen mit Überschrift. */
@Composable
fun Page(title: String, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(12.dp)) { Title(title); content(); Spacer(Modifier.height(12.dp)) }

@Composable
fun CardTitle(t: String) = Text(t, fontWeight = FontWeight.Bold, fontSize = 18.sp)

/** Eingaben stehen auf einer eigenen Seite. In Dialogfenstern blieb die App beim Tippen in Textfelder stehen. */
@Composable
fun FormPage(title: String, onClose: () -> Unit, form: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit, action: @Composable () -> Unit) {
    androidx.activity.compose.BackHandler(onBack = onClose)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClose) { Icon(painterResource(R.drawable.i_arrow_back), "Zurück") }
            Heading(title)
        }
        CardBox { form(); action() }
    }
}

@Composable
fun NumberField(value: String, onChange: (String) -> Unit, label: String, suffix: String, modifier: Modifier = Modifier) =
    OutlinedTextField(value, onChange, modifier, label = { Text(label) }, suffix = { Text(suffix) }, singleLine = true,
        isError = value.isNotBlank() && parseNumber(value) == null, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))

/** Alle Zähler als Karten, nach Räumen sortiert. Ein Tipp öffnet den Zähler zum Ablesen. */
@Composable
fun ReadingScreen() {
    val data = loaded { x -> val db = Db.get(x); Triple(db.here(), db.rooms(), stands(x, db.here()).associateBy { it.id }) }
    var chosen by rememberSaveable { mutableStateOf<Long?>(null) }
    var adding by rememberSaveable { mutableStateOf(false) }
    if (adding) { NewMeterPage({ adding = false }) { chosen = it; adding = false }; return }
    val c = LocalPalette.current
    val open = data?.first?.firstOrNull { it.id == chosen }
    if (open != null) { MeterPage(open, data.second, data.third[open.id]) { chosen = null }; return }
    Page("Meine Zähler") {
        val (meters, rooms, stands) = data ?: return@Page
        if (meters.isEmpty()) Text("Lege zuerst einen Zähler an, zum Beispiel für Wasser oder Heizung.", color = c.ink2)
        val active = meters.filter { !it.old }
        val groups = rooms.map { r -> r.name to active.filter { it.room == r.uid } } + ("Ohne Raum" to active.filter { m -> rooms.none { it.uid == m.room } }) + ("Ausgebaut" to meters.filter { it.old })
        val used = groups.filter { it.second.isNotEmpty() }
        used.forEach { (name, list) ->
            if (used.size > 1 || name == "Ausgebaut") Text(name, Modifier.padding(top = 4.dp), color = c.ink2, fontWeight = FontWeight.SemiBold)
            list.forEach { m -> MeterCard(m, stands[m.id]) { chosen = m.id } }
        }
        OutlinedButton({ adding = true }, Modifier.fillMaxWidth().height(48.dp)) { Icon(painterResource(R.drawable.i_add), null, Modifier.size(18.dp)); Text(" Neuer Zähler") }
    }
}

@Composable
private fun MeterCard(m: Meter, stand: Stand?, onOpen: () -> Unit) {
    val c = LocalPalette.current; val shape = RoundedCornerShape(20.dp)
    Row(Modifier.fillMaxWidth().clip(shape).background(c.card).border(1.5.dp, if (m.old) c.line else c.of(m.kind), shape).clickable(onClick = onOpen).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        TypeTile(m.type)
        Column(Modifier.padding(start = 12.dp).weight(1f)) {
            Text(m.name, fontWeight = FontWeight.SemiBold)
            Text(stand?.let { "${num(it.value, 3)} ${m.unit}" } ?: "Noch kein Stand", fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text(listOfNotNull(stand?.time, m.number.takeIf { it.isNotEmpty() }?.let { "Nr. $it" }, "automatisch".takeIf { m.connectionId != null }, "hier nicht verbunden".takeIf { m.shared }).joinToString(" · "), color = c.ink2, fontSize = 13.sp)
        }
        Icon(painterResource(R.drawable.i_chevron_right), null, tint = c.ink2)
    }
}

@Composable
private fun MeterPage(m: Meter, rooms: List<Room>, stand: Stand?, onClose: () -> Unit) {
    val c = LocalPalette.current
    var editing by rememberSaveable { mutableStateOf(false) }
    var noting by remember { mutableStateOf<CounterReading?>(null) }
    if (editing) { EditMeterPage(m, { editing = false }) { editing = false; onClose() }; return }
    noting?.let { r -> NotePage(r, m.unit) { noting = null }; return }
    androidx.activity.compose.BackHandler(onBack = onClose)
    androidx.compose.runtime.CompositionLocalProvider(LocalBack provides onClose) {
        Page(m.name) {
            CardBox {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TypeTile(m.type)
                    Column(Modifier.padding(start = 12.dp).weight(1f)) {
                        Text(listOfNotNull(m.type.title, rooms.firstOrNull { it.uid == m.room }?.name, "ausgebaut".takeIf { m.old }).joinToString(" · "), fontWeight = FontWeight.SemiBold)
                        Text(if (m.number.isEmpty()) "Keine Zählernummer eingetragen" else "Zählernummer ${m.number}", color = c.ink2, fontSize = 14.sp)
                    }
                    IconButton({ editing = true }) { Icon(painterResource(R.drawable.i_edit), "Zähler bearbeiten", tint = c.ink2) }
                }
                if (!m.manual) {
                    stand?.let { StandLines(listOf(it)) }
                    Text(if (m.shared) "Dieser Zähler ist hier nicht verbunden. Verbinde den Anbieter unter „Mehr“, dann kommen neue Werte." else "Dieser Zähler wird automatisch abgelesen.", color = c.ink2, fontSize = 14.sp)
                }
            }
            ReadingForm(m) { noting = it }
        }
    }
}

/** Alles, was sich an einem Zähler ändern lässt. */
@Composable
private fun EditMeterPage(m: Meter, onClose: () -> Unit, onDeleted: () -> Unit) {
    val ctx = LocalContext.current; val c = LocalPalette.current; val scope = rememberCoroutineScope()
    val (places, rooms) = loaded { Db.get(it).let { d -> d.places() to d.rooms(true) } } ?: return
    var name by remember { mutableStateOf(m.name) }
    var number by remember { mutableStateOf(m.number) }
    var place by remember { mutableStateOf(m.place) }
    var room by remember { mutableStateOf(m.room) }
    var old by remember { mutableStateOf(m.old) }
    var factor by remember { mutableStateOf(plain(m.factor)) }
    var credit by remember { mutableStateOf(if (m.credit > 0) money(m.credit) else "") }
    var deleting by remember { mutableStateOf(false) }
    val ask = asksFactor(m.type, m.unit); val f = if (ask) parseNumber(factor)?.takeIf { it > 0 } else m.factor
    val near = rooms.filter { it.place == place }
    FormPage("Zähler bearbeiten", onClose, form = {
        Row(verticalAlignment = Alignment.CenterVertically) { TypeTile(m.type); Text("${m.type.title}, zeigt ${m.unit}", Modifier.padding(start = 12.dp), color = c.ink2) }
        OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true)
        OutlinedTextField(number, { number = it }, Modifier.fillMaxWidth(), label = { Text("Zählernummer") }, singleLine = true)
        if (places.size > 1) {
            Text("Wohnung", fontSize = 14.sp)
            Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) { places.forEach { p -> FilterChip(p.uid == place, { if (place != p.uid) { place = p.uid; room = null } }, { Text(p.name) }) } }
        }
        if (near.isEmpty()) Text("Räume legst du unter „Zuhause“ an.", color = c.ink2, fontSize = 14.sp)
        else {
            Text("Raum", fontSize = 14.sp)
            Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) {
                FilterChip(near.none { it.uid == room }, { room = null }, { Text("Kein Raum") })
                near.forEach { r -> FilterChip(room == r.uid, { room = r.uid }, { Text(r.name) }) }
            }
        }
        if (ask) FactorField(m.type, m.unit, factor) { factor = it }
        m.type.creditTitle?.let { CreditField(m.type, credit) { v -> credit = v } }
        Toggle("Zähler ist ausgebaut", old) { old = it }
        if (old) Text("Seine Werte bleiben in Verlauf und Statistik. Lege für den neuen Zähler einen eigenen an und trage den Anfangsstand ein.", color = c.ink2, fontSize = 13.sp)
    }) {
        Button({
            scope.launch(Dispatchers.IO) { Db.get(ctx).updateMeter(m.copy(name = name.trim(), number = number.trim(), place = place, room = room, old = old, factor = f!!, credit = parseNumber(credit) ?: 0.0)); Sync.refreshWidgets(ctx) }.invokeOnCompletion { onClose() }
        }, Modifier.fillMaxWidth().height(48.dp), enabled = name.isNotBlank() && f != null && (credit.isBlank() || parseNumber(credit) != null)) { Text("Änderungen speichern") }
        if (m.connectionId == null) TextButton({ deleting = true }) { Text("Zähler löschen", color = c.error) }
        else Text("Löschen kannst du ihn, indem du unter „Mehr“ den Anbieter trennst.", color = c.ink2, fontSize = 13.sp)
    }
    if (deleting) Confirm("„${m.name}“ mit allen Werten löschen?" + if (Settings(ctx).devices) " Er verschwindet auch auf deinen anderen Geräten." else "", { deleting = false }) { Db.get(it).deleteMeter(m.id); onDeleted() }
}

@Composable
fun Toggle(text: String, on: Boolean, set: (Boolean) -> Unit) =
    Row(Modifier.fillMaxWidth().toggleable(on, role = androidx.compose.ui.semantics.Role.Switch, onValueChange = set), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f)); androidx.compose.material3.Switch(on, null)
    }

@Composable
private fun ReadingForm(meter: Meter, onEdit: (CounterReading) -> Unit) {
    val ctx = LocalContext.current; val c = LocalPalette.current; val scope = rememberCoroutineScope()
    val readings = loaded(meter.id) { Db.get(it).readings(meter.id) } ?: return
    var text by rememberSaveable { mutableStateOf("") }
    var day by rememberSaveable { mutableStateOf(LocalDate.now().toString()) }
    var remark by rememberSaveable { mutableStateOf("") }
    var picking by remember { mutableStateOf(false) }
    var note by rememberSaveable { mutableStateOf<String?>(null) }
    var swapped by rememberSaveable { mutableStateOf(false) }
    var choices by remember { mutableStateOf(emptyList<Double>()) }
    var camera by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<CounterReading?>(null) }
    val date = LocalDate.parse(day)
    // Heute mit Uhrzeit, frühere Tage mittags.
    val ts = if (date == LocalDate.now()) System.currentTimeMillis() / 1000 else date.atTime(12, 0).atZone(zone).toEpochSecond()
    val before = readings.lastOrNull { it.ts <= ts }
    val after = readings.firstOrNull { it.ts > ts }

    fun recognise(read: suspend () -> Ocr.Result) {
        note = "Zählerstand wird gelesen …"; choices = emptyList()
        scope.launch {
            note = try {
                val found = read()
                found.best?.let { text = plain(it); swapped = false }
                choices = if (found.best == null || found.choices.size > 1) found.choices else emptyList()
                when {
                    found.choices.isEmpty() -> "Auf dem Foto war kein Zählerstand zu erkennen. Bitte näher herangehen oder eintippen."
                    found.best == null -> "Welche Zahl ist der Zählerstand? Tippe sie an."
                    choices.isEmpty() -> "Vom Foto gelesen. Bitte mit dem Zähler vergleichen."
                    else -> "Vom Foto gelesen. Bitte vergleichen. Stimmt die Zahl nicht, tippe die richtige an."
                }
            } catch (e: CancellationException) { throw e
            } catch (e: Exception) { "Das Foto konnte nicht gelesen werden. Bitte den Stand eintippen." }
        }
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) recognise { Ocr.read(ctx, uri, meter.unit, before?.value) } }

    val value = parseNumber(text)
    // Ein Vorrat sinkt, ein Zähler steigt.
    val level = meter.type.level
    val lower = value != null && before != null && if (level) value > before.value else value < before.value
    val higher = value != null && !level && after != null && value > after.value
    if (meter.manual && !meter.old) CardBox {
        if (!level) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({ camera = true }, Modifier.weight(1f)) { Icon(painterResource(R.drawable.i_photo_camera), null, Modifier.size(20.dp)); Text(" Fotografieren") }
            OutlinedButton({ gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) { Text("Aus Galerie") }
        }
        note?.let { Text(it, color = c.ink2, fontSize = 14.sp) }
        if (choices.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
            choices.forEach { v -> FilterChip(text == plain(v), { text = plain(v); swapped = false }, { Text(plain(v)) }) }
        }
        if (level) meter.type.hint?.let { Text(it, color = c.ink2, fontSize = 14.sp) }
        NumberField(text, { text = it; swapped = false }, if (level) "Vorrat" else "Zählerstand", meter.unit, Modifier.fillMaxWidth())
        before?.let { Text("Davor: ${plain(it.value)} ${meter.unit} am ${it.ts.toDate().format(de("d. MMM yyyy"))}", color = c.ink2, fontSize = 14.sp) }
        TextButton({ picking = true }) { Text("Abgelesen: ${Period.TAG.label(date)}") }
        if (lower) Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(swapped, { swapped = it }); Text(if (level) "Es ist mehr da als beim letzten Mal. Ich habe aufgefüllt." else "Der Stand ist niedriger als davor. Der Zähler wurde getauscht.", fontSize = 14.sp)
        }
        if (higher) Text("Am ${after!!.ts.toDate().format(de("d. MMM"))} war der Stand schon niedriger. Bitte Wert oder Datum prüfen.", color = c.error, fontSize = 14.sp)
        OutlinedTextField(remark, { remark = it }, Modifier.fillMaxWidth(), label = { Text("Notiz (freiwillig)") }, singleLine = true)
        Button({
            val v = value ?: return@Button; val n = remark.trim()
            scope.launch(Dispatchers.IO) { Db.get(ctx).addReading(meter.id, free(ts, readings), v, n); Sync.refreshWidgets(ctx) }
            text = ""; remark = ""; choices = emptyList(); note = "Gespeichert."; swapped = false
        }, Modifier.fillMaxWidth(), enabled = value != null && !higher && (!lower || swapped)) { Text("Speichern") }
    }
    if (readings.isNotEmpty()) CardBox {
        Text("Bisherige Ablesungen", fontWeight = FontWeight.Bold, fontSize = 18.sp)
        Text("Tippe eine an, um eine Notiz einzutragen oder sie als gemeldet zu markieren.", color = c.ink2, fontSize = 13.sp)
        readings.asReversed().take(50).forEachIndexed { i, r ->
            if (i > 0) HorizontalDivider(color = c.line)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).clickable { onEdit(r) }.padding(vertical = 4.dp)) {
                    Text(r.ts.toDate().format(de("d. MMM yyyy")))
                    listOfNotNull(r.note.takeIf { it.isNotEmpty() }, "Gemeldet".takeIf { r.sent }).takeIf { it.isNotEmpty() }?.let { Text(it.joinToString(" · "), color = c.ink2, fontSize = 13.sp) }
                }
                Text("${plain(r.value)} ${meter.unit}", fontWeight = FontWeight.SemiBold)
                IconButton({ deleting = r }) { Icon(painterResource(R.drawable.i_delete), "Ablesung löschen", tint = c.ink2) }
            }
        }
    }
    if (camera) CameraPage({ camera = false }) { photo -> camera = false; recognise { Ocr.read(photo, meter.unit, before?.value) } }
    deleting?.let { r ->
        androidx.compose.material3.AlertDialog({ deleting = null }, text = { Text("Ablesung ${plain(r.value)} ${meter.unit} vom ${r.ts.toDate().format(de("d. MMM yyyy"))} löschen?") },
            confirmButton = { TextButton({ scope.launch(Dispatchers.IO) { Db.get(ctx).deleteReading(r.id); Sync.refreshWidgets(ctx) }; deleting = null }) { Text("Löschen", color = c.error) } },
            dismissButton = { TextButton({ deleting = null }) { Text("Abbrechen") } })
    }
    if (picking) DayPicker(date, { picking = false }) { day = it.toString(); picking = false }
}

/** Zwei Stände am selben früheren Tag, etwa vor und nach dem Auffüllen, bleiben in der Reihenfolge der Eingabe. */
private fun free(ts: Long, readings: List<CounterReading>): Long { var t = ts; val used = readings.map { it.ts }.toSet(); while (t in used) t++; return t }

@Composable
private fun NotePage(r: CounterReading, unit: String, onClose: () -> Unit) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    var note by remember { mutableStateOf(r.note) }; var sent by remember { mutableStateOf(r.sent) }
    FormPage("Ablesung", onClose, form = {
        Text("${plain(r.value)} $unit am ${r.ts.toDate().format(de("d. MMMM yyyy"))}", fontWeight = FontWeight.SemiBold)
        OutlinedTextField(note, { note = it }, Modifier.fillMaxWidth(), label = { Text("Notiz") }, singleLine = true)
        Toggle("An den Versorger gemeldet", sent) { sent = it }
    }) { Button({ scope.launch(Dispatchers.IO) { Db.get(ctx).updateReading(r.id, note.trim(), sent) }; onClose() }) { Text("Übernehmen") } }
}

fun plain(v: Double): String = java.text.DecimalFormat("0.###", java.text.DecimalFormatSymbols(java.util.Locale.GERMANY)).format(v)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DayPicker(day: LocalDate, onClose: () -> Unit, future: Boolean = false, onPick: (LocalDate) -> Unit) {
    val s = rememberDatePickerState(day.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(), selectableDates = object : SelectableDates {
        override fun isSelectableDate(utcTimeMillis: Long) = Instant.ofEpochMilli(utcTimeMillis).atZone(ZoneOffset.UTC).toLocalDate().let { future || it <= LocalDate.now() }
    })
    DatePickerDialog(onClose, { TextButton({ s.selectedDateMillis?.let { onPick(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) } }) { Text("Übernehmen") } }) { DatePicker(s) }
}

@Composable
private fun NewMeterPage(onClose: () -> Unit, onAdded: (Long) -> Unit) {
    val ctx = LocalContext.current; val c = LocalPalette.current; val scope = rememberCoroutineScope()
    var type by remember { mutableStateOf(Type.KALTWASSER) }
    var name by remember { mutableStateOf("") }
    var unit by remember { mutableStateOf(type.units.first()) }
    var gas by remember { mutableStateOf("") }
    var credit by remember { mutableStateOf("") }
    val ask = asksFactor(type, unit.unit); val factor = parseNumber(gas)?.takeIf { it > 0 }
    FormPage("Neuer Zähler", onClose, form = {
        Kind.entries.forEach { k ->
            Text(k.title, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Type.entries.filter { it.kind == k }.forEach { t ->
                    FilterChip(t == type, { type = t; unit = t.units.first(); gas = plain(unit.factor); credit = "" }, { Text(if (t == Type.STROM) "Stromzähler" else t.title) }, leadingIcon = { Icon(painterResource(t.icon), null, Modifier.size(18.dp), tint = c.of(k)) })
                }
            }
        }
        type.hint?.let { Text(it, color = c.ink2, fontSize = 14.sp) }
        OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Name") }, placeholder = { Text(if (type == Type.KALTWASSER) "Kaltwasser Bad" else type.title) }, singleLine = true)
        if (type.units.size > 1) {
            Text("Was zeigt der Zähler an?", fontSize = 14.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { type.units.forEach { u -> FilterChip(u.unit == unit.unit, { unit = u; gas = plain(u.factor) }, { Text(u.title) }) } }
        }
        if (ask) FactorField(type, unit.unit, gas) { gas = it }
        type.creditTitle?.let { CreditField(type, credit) { v -> credit = v } }
    }) {
        Button({
            scope.launch { onAdded(kotlinx.coroutines.withContext(Dispatchers.IO) { Db.get(ctx).addMeter(type.kind, name.trim().ifEmpty { type.title }, unit.unit, if (ask) factor!! else unit.factor, type = type, credit = parseNumber(credit) ?: 0.0) }) }
        }, enabled = (!ask || factor != null) && (credit.isBlank() || parseNumber(credit) != null)) { Text("Anlegen") }
    }
}
