package de.onemultimedia.oneenergie

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
fun Title(t: String) = Text(t, Modifier.padding(vertical = 13.dp), fontSize = 24.sp, fontWeight = FontWeight.Bold)

/** Eingaben stehen auf einer eigenen Seite. In Dialogfenstern blieb die App beim Tippen in Textfelder stehen. */
@Composable
fun FormPage(title: String, onClose: () -> Unit, form: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit, action: @Composable () -> Unit) {
    androidx.activity.compose.BackHandler(onBack = onClose)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClose) { Icon(painterResource(R.drawable.i_arrow_back), "Zurück") }
            Title(title)
        }
        CardBox { form(); action() }
    }
}

@Composable
fun NumberField(value: String, onChange: (String) -> Unit, label: String, suffix: String, modifier: Modifier = Modifier) =
    OutlinedTextField(value, onChange, modifier, label = { Text(label) }, suffix = { Text(suffix) }, singleLine = true,
        isError = value.isNotBlank() && parseNumber(value) == null, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))

@Composable
fun ReadingScreen() {
    val meters = loaded { Db.get(it).here().filter { m -> m.manual } }
    var chosen by rememberSaveable { mutableStateOf<Long?>(null) }
    var adding by rememberSaveable { mutableStateOf(false) }
    if (adding) { NewMeterPage({ adding = false }) { chosen = it; adding = false }; return }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(12.dp)) {
        Title("Zähler ablesen")
        if (meters == null) return@Column
        val meter = meters.firstOrNull { it.id == chosen } ?: meters.firstOrNull()
        if (meter == null) Text("Lege zuerst einen Zähler an, zum Beispiel für Wasser oder Heizung.", color = LocalPalette.current.ink2)
        Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            meters.forEach { m ->
                FilterChip(m.id == meter?.id, { chosen = m.id }, { Text(m.name) }, leadingIcon = { Icon(painterResource(m.type.icon), null, Modifier.size(18.dp), tint = LocalPalette.current.of(m.kind)) })
            }
            OutlinedButton({ adding = true }) { Icon(painterResource(R.drawable.i_add), null, Modifier.size(18.dp)); Text(" Neuer Zähler") }
        }
        if (meter != null) androidx.compose.runtime.key(meter.id) { ReadingForm(meter) }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun ReadingForm(meter: Meter) {
    val ctx = LocalContext.current; val c = LocalPalette.current; val scope = rememberCoroutineScope()
    val readings = loaded(meter.id) { Db.get(it).readings(meter.id) } ?: return
    var text by rememberSaveable { mutableStateOf("") }
    var day by rememberSaveable { mutableStateOf(LocalDate.now().toString()) }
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
    CardBox {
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
        Button({
            val v = value ?: return@Button
            scope.launch(Dispatchers.IO) { Db.get(ctx).addReading(meter.id, free(ts, readings), v); Sync.refreshWidgets(ctx) }
            text = ""; choices = emptyList(); note = "Gespeichert."; swapped = false
        }, Modifier.fillMaxWidth(), enabled = value != null && !higher && (!lower || swapped)) { Text("Speichern") }
    }
    if (readings.isNotEmpty()) CardBox {
        Text("Bisherige Ablesungen", fontWeight = FontWeight.Bold, fontSize = 18.sp)
        readings.asReversed().take(50).forEachIndexed { i, r ->
            if (i > 0) HorizontalDivider(color = c.line)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(r.ts.toDate().format(de("d. MMM yyyy")), Modifier.weight(1f))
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
