package de.onemultimedia.oneenergie

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlin.math.abs

/** Eine Zeile im Menü, die eine Unterseite öffnet. */
@Composable
fun MenuRow(icon: Int, title: String, sub: String?, onClick: () -> Unit) {
    val c = LocalPalette.current
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(icon), null, Modifier.size(24.dp), tint = c.accent)
        Column(Modifier.padding(horizontal = 16.dp).weight(1f)) { Text(title, fontWeight = FontWeight.SemiBold); sub?.let { Text(it, color = c.ink2, fontSize = 13.sp) } }
        Icon(painterResource(R.drawable.i_chevron_right), null, tint = c.ink2)
    }
}

private fun count(n: Int, one: String, many: String) = if (n == 1) "1 $one" else "$n $many"

@Composable
fun HomeScreen(onOpen: (Route) -> Unit) {
    val d = loaded { x ->
        val db = Db.get(x); val s = Settings(x); val h = s.household
        mapOf(
            Route.TARIFE to Kind.entries.filter { s.price(it).perUnit > 0 || (it == Kind.STROM && s.dynamicSince != null) }.joinToString(", ") { it.title }.let { if (it.isEmpty()) "Preise eintragen, dann rechnet die App in Euro" else "Eingetragen für $it" },
            Route.NEBENKOSTEN to db.bills().size.let { if (it == 0) "Abrechnungen vergleichen und prüfen" else count(it, "Abrechnung", "Abrechnungen") },
            Route.AKTIVITAETEN to db.activities().let { l -> l.firstOrNull { it.end == null }?.let { "${it.name} läuft" } ?: if (l.isEmpty()) "Was kostet eine Wäsche oder einmal Duschen?" else count(l.size, "Eintrag", "Einträge") },
            Route.RAEUME to db.rooms().size.let { if (it == 0) "Zähler nach Räumen ordnen" else count(it, "Raum", "Räume") },
            Route.HAUSHALT to if (h.people <= 0) "Personen und Wohnfläche für den Vergleich" else listOfNotNull(if (h.house) "Haus" else "Wohnung", count(h.people, "Person", "Personen"), if (h.area > 0) "${plain(h.area)} m²" else null).joinToString(" · ")
        )
    }
    Page("Mein Zuhause") {
        if (d == null) return@Page
        CardBox { MenuRow(R.drawable.i_payments, "Tarife und Abschlag", d[Route.TARIFE]) { onOpen(Route.TARIFE) }; MenuRow(R.drawable.i_receipt, "Nebenkosten", d[Route.NEBENKOSTEN]) { onOpen(Route.NEBENKOSTEN) } }
        CardBox { MenuRow(R.drawable.i_timer, "Aktivitäten", d[Route.AKTIVITAETEN]) { onOpen(Route.AKTIVITAETEN) } }
        CardBox { MenuRow(R.drawable.i_room, "Räume", d[Route.RAEUME]) { onOpen(Route.RAEUME) }; MenuRow(R.drawable.i_people, "Haushalt", d[Route.HAUSHALT]) { onOpen(Route.HAUSHALT) } }
    }
}

/** Reicht der Abschlag? Null ohne Prognose oder Abschlag. */
fun balance(o: Outlook, advance: Double?): String? {
    val diff = (advance ?: return null) * 12 - (o.cost ?: return null)
    return if (abs(diff) < 12) "Dein Abschlag passt." else if (diff > 0) "Mit deinem Abschlag bekommst du in 12 Monaten rund ${num(diff, 0)} € zurück." else "Dein Abschlag ist rund ${num(-diff / 12, 0)} € im Monat zu niedrig. In 12 Monaten wären das ${num(-diff, 0)} € Nachzahlung."
}

@Composable
fun TariffScreen() {
    val ctx = LocalContext.current; val c = LocalPalette.current
    var picking by remember { mutableStateOf<Kind?>(null) }
    var advance by remember { mutableStateOf(false) }
    val outlooks = loaded { x -> Kind.entries.mapNotNull { Stats.outlook(x, it) } to Db.get(x).meters().any { it.kind == Kind.STROM } }
    picking?.let { k -> TariffPage(k) { picking = null }; return }
    if (advance) { AdvancePage { advance = false }; return }
    Page("Tarife und Abschlag") {
        val (list, strom) = outlooks ?: return@Page
        val s = Settings(ctx)
        TariffCard(s) { picking = it }
        CardBox {
            CardTitle("Dein Abschlag")
            val known = Kind.entries.filter { s.advance(it) != null }
            if (known.isEmpty()) Text("Trage ein, was du im Monat zahlst. Die App sagt dir, ob es bis zur Jahresrechnung reicht.", color = c.ink2, fontSize = 14.sp)
            known.forEach { k ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    KindTile(k)
                    Column(Modifier.padding(start = 12.dp)) {
                        Text("${k.title}: ${euro(s.advance(k)!!)} im Monat", fontWeight = FontWeight.SemiBold)
                        val o = list.firstOrNull { it.kind == k }
                        Text(o?.let { balance(it, s.advance(k)) } ?: if (o?.total == null) o?.basis?.plus(".") ?: "Dafür fehlt noch ein Zähler." else "Dafür fehlt noch dein Preis.", color = c.ink2, fontSize = 14.sp)
                    }
                }
            }
            OutlinedButton({ advance = true }, Modifier.fillMaxWidth().height(48.dp)) { Text(if (known.isEmpty()) "Abschlag eintragen" else "Abschlag ändern") }
        }
        if (strom) Exchange(s)
    }
}

@Composable
private fun AdvancePage(onClose: () -> Unit) {
    val ctx = LocalContext.current; val s = remember { Settings(ctx) }
    val v = remember { mutableStateMapOf<Kind, String>().apply { Kind.entries.forEach { k -> put(k, s.advance(k)?.let(::plain).orEmpty()) } } }
    FormPage("Abschlag", onClose, form = {
        Text("Nur eintragen, was du direkt an den Versorger zahlst. Vorauszahlungen an den Vermieter gehören zu den Nebenkosten.", color = LocalPalette.current.ink2, fontSize = 14.sp)
        Kind.entries.forEach { k -> NumberField(v.getValue(k), { v[k] = it }, k.title, "€/Monat", Modifier.fillMaxWidth()) }
    }) { Button({ Kind.entries.forEach { k -> s.setAdvance(k, parseNumber(v.getValue(k))) }; onClose() }, enabled = v.values.all { it.isBlank() || parseNumber(it) != null }) { Text("Abschlag speichern") } }
}

@Composable
fun HouseholdScreen() {
    val ctx = LocalContext.current; val c = LocalPalette.current; val h = remember { Settings(ctx).household }
    var house by remember { mutableStateOf(h.house) }
    var area by remember { mutableStateOf(if (h.area > 0) plain(h.area) else "") }
    var people by remember { mutableIntStateOf(h.people) }
    var water by remember { mutableStateOf(h.electricWater) }
    var saved by remember { mutableStateOf(false) }
    Page("Haushalt") {
        CardBox {
            Text("Wohnst du in einer Wohnung oder einem Haus?", fontSize = 14.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { listOf(false to "Wohnung", true to "Haus").forEach { (v, t) -> FilterChip(house == v, { house = v; saved = false }, { Text(t) }) } }
            Text("Personen", fontSize = 14.sp)
            Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) { (1..8).forEach { n -> FilterChip(people == n, { people = n; saved = false }, { Text("$n") }) } }
            NumberField(area, { area = it; saved = false }, "Wohnfläche", "m²", Modifier.fillMaxWidth())
            Toggle("Warmwasser wird mit Strom gemacht", water) { water = it; saved = false }
            Text("Zum Beispiel mit Durchlauferhitzer oder Boiler. Dann ist ein höherer Stromverbrauch normal und die App lässt den Vergleich weg.", color = c.ink2, fontSize = 13.sp)
            Button({ Settings(ctx).household = Household(house, parseNumber(area) ?: 0.0, people, water); saved = true }, enabled = people > 0 && (area.isBlank() || parseNumber(area) != null)) { Text("Haushalt speichern") }
            if (saved) Text("Gespeichert. Den Vergleich findest du unter „Statistik“.", color = c.ink2, fontSize = 14.sp)
        }
        Text("Diese Angaben bleiben auf dem Handy.", color = c.ink2, fontSize = 13.sp)
    }
}

@Composable
fun RoomScreen() {
    val ctx = LocalContext.current; val c = LocalPalette.current; val scope = rememberCoroutineScope()
    val data = loaded { Db.get(it).rooms() to Db.get(it).meters() }
    var open by remember { mutableStateOf<Room?>(null) }
    var deleting by remember { mutableStateOf<Room?>(null) }
    open?.let { r ->
        var name by remember { mutableStateOf(r.name) }
        val inside = remember { mutableStateListOf<Long>().apply { data?.second?.filter { it.room == r.id && r.id != 0L }?.forEach { add(it.id) } } }
        FormPage(if (r.id == 0L) "Neuer Raum" else "Raum bearbeiten", { open = null }, form = {
            if (r.id == 0L) Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) { listOf("Bad", "Küche", "Wohnzimmer", "Keller", "Garten").forEach { t -> FilterChip(name == t, { name = t }, { Text(t) }) } }
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true)
            if (data?.second?.isNotEmpty() == true) Text("Zähler in diesem Raum", fontSize = 14.sp)
            data?.second?.forEach { m -> Toggle(m.name, m.id in inside) { if (it) inside.add(m.id) else inside.remove(m.id) } }
        }) {
            Button({
                val n = name.trim(); val ids = inside.toSet()
                scope.launch(Dispatchers.IO) {
                    val db = Db.get(ctx); val id = db.putRoom(Room(r.id, n))
                    db.meters().forEach { m -> if (m.id in ids && m.room != id) db.updateMeter(m.copy(room = id)) else if (m.id !in ids && m.room == id) db.updateMeter(m.copy(room = null)) }
                }
                open = null
            }, enabled = name.isNotBlank()) { Text("Raum speichern") }
        }
        return
    }
    Page("Räume") {
        val (rooms, meters) = data ?: return@Page
        if (rooms.isEmpty()) Text("Hast du mehrere Zähler, zum Beispiel an jeder Heizung oder in Bad und Küche? Mit Räumen findest du sie schneller.", color = c.ink2)
        else CardBox {
            rooms.forEach { r ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).clickable { open = r }.padding(vertical = 8.dp)) { Text(r.name, fontWeight = FontWeight.SemiBold); Text(count(meters.count { it.room == r.id }, "Zähler", "Zähler"), color = c.ink2, fontSize = 13.sp) }
                    IconButton({ deleting = r }) { Icon(painterResource(R.drawable.i_delete), "Raum löschen", tint = c.ink2) }
                }
            }
        }
        OutlinedButton({ open = Room(0, "") }, Modifier.fillMaxWidth().height(48.dp)) { Icon(painterResource(R.drawable.i_add), null, Modifier.size(18.dp)); Text(" Raum anlegen") }
    }
    deleting?.let { r ->
        AlertDialog({ deleting = null }, text = { Text("Raum „${r.name}“ löschen? Die Zähler bleiben erhalten.") },
            confirmButton = { TextButton({ scope.launch(Dispatchers.IO) { Db.get(ctx).deleteRoom(r.id) }; deleting = null }) { Text("Löschen", color = c.error) } }, dismissButton = { TextButton({ deleting = null }) { Text("Abbrechen") } })
    }
}

private fun clock(ts: Long) = java.time.Instant.ofEpochSecond(ts).atZone(zone).format(de("d. MMM, HH:mm")) + " Uhr"

@Composable
fun ActivityScreen() {
    val ctx = LocalContext.current; val c = LocalPalette.current; val scope = rememberCoroutineScope()
    val list = loaded { x -> Db.get(x).activities().map { it to it.cost(x) } }
    var adding by remember { mutableStateOf(false) }
    var ending by remember { mutableStateOf<Activity?>(null) }
    var deleting by remember { mutableStateOf<Activity?>(null) }
    if (adding) { StartPage { adding = false }; return }
    ending?.let { a -> EndPage(a) { ending = null }; return }
    Page("Aktivitäten") {
        if (list == null) return@Page
        if (list.isEmpty()) Text("Lies die Zähler vor und nach einer Wäsche oder beim Duschen ab. Die App rechnet aus, was es verbraucht und gekostet hat. Bei smarten Zählern trägt sie den Stand selbst ein, wenn der Anbieter ihn liefert.", color = c.ink2)
        Button({ adding = true }, Modifier.fillMaxWidth().height(48.dp)) { Text("Aktivität starten") }
        list.filter { it.first.end == null }.forEach { (a, _) ->
            CardBox {
                CardTitle("${a.name} läuft"); Text("Seit ${clock(a.start)}", color = c.ink2, fontSize = 14.sp)
                Row { Button({ ending = a }) { Text("Beenden") }; TextButton({ deleting = a }) { Text("Verwerfen") } }
            }
        }
        val done = list.filter { it.first.end != null }
        done.groupBy { it.first.name }.filter { it.value.size > 1 }.takeIf { it.isNotEmpty() }?.let { g ->
            CardBox {
                CardTitle("Im Durchschnitt")
                g.forEach { (n, l) ->
                    val costs = l.mapNotNull { it.second }
                    val used = Kind.entries.mapNotNull { k -> l.mapNotNull { (a, _) -> a.steps.filter { it.kind == k }.takeIf { it.isNotEmpty() }?.sumOf { it.used ?: 0.0 } }.takeIf { it.isNotEmpty() }?.average()?.let { v -> amount(k, v).let { "${it.first} ${it.second}" } } }
                    Row(Modifier.fillMaxWidth()) {
                        Column(Modifier.weight(1f)) { Text(n, fontWeight = FontWeight.SemiBold); Text("${l.size}-mal · ${used.joinToString(", ")}", color = c.ink2, fontSize = 13.sp) }
                        if (costs.size == l.size) Text(euro(costs.average()), fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        if (done.isNotEmpty()) CardBox {
            CardTitle("Verlauf")
            done.take(100).forEachIndexed { i, (a, cost) ->
                if (i > 0) HorizontalDivider(color = c.line)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(a.name, fontWeight = FontWeight.SemiBold)
                        Text("${clock(a.start)} · ${count(((a.end!! - a.start) / 60).toInt().coerceAtLeast(1), "Minute", "Minuten")}", color = c.ink2, fontSize = 13.sp)
                        a.steps.forEach { s -> Text("${s.name}: ${amount(s.kind, s.used ?: 0.0).let { "${it.first} ${it.second}" }}", color = c.ink2, fontSize = 13.sp) }
                    }
                    cost?.let { Text(euro(it), Modifier.padding(start = 12.dp), fontWeight = FontWeight.Bold) }
                    IconButton({ deleting = a }) { Icon(painterResource(R.drawable.i_delete), "Aktivität löschen", tint = c.ink2) }
                }
            }
        }
        Text("Läuft nebenbei etwas anderes, zählt das mit. Je weniger sonst an ist, desto genauer wird es.", color = c.ink2, fontSize = 13.sp)
    }
    deleting?.let { a ->
        AlertDialog({ deleting = null }, text = { Text("„${a.name}“ vom ${clock(a.start)} löschen?") },
            confirmButton = { TextButton({ scope.launch(Dispatchers.IO) { Db.get(ctx).deleteActivity(a.id) }; deleting = null }) { Text("Löschen", color = c.error) } }, dismissButton = { TextButton({ deleting = null }) { Text("Abbrechen") } })
    }
}

/** Stand eines smarten Zählers, wenn er frisch genug ist, um Anfang oder Ende zu sein. */
private fun fresh(s: Settings, id: Long) = s.counter(id)?.takeIf { System.currentTimeMillis() / 1000 - it.second < 120 }?.first

@Composable
private fun StartPage(onClose: () -> Unit) {
    val ctx = LocalContext.current; val c = LocalPalette.current; val scope = rememberCoroutineScope()
    val meters = remember { mutableStateOf<List<Meter>?>(null) }; val v = remember { mutableStateMapOf<Long, String>() }
    LaunchedEffect(Unit) { meters.value = kotlinx.coroutines.withContext(Dispatchers.IO) { Db.get(ctx).meters().filter { !it.old } }.also { l -> val s = Settings(ctx); l.forEach { m -> fresh(s, m.id)?.let { v[m.id] = plain(it) } } } }
    var name by remember { mutableStateOf("") }
    FormPage("Aktivität starten", onClose, form = {
        Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) { Activity.names.forEach { t -> FilterChip(name == t, { name = t }, { Text(t) }) } }
        OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Was machst du?") }, singleLine = true)
        Text("Zählerstand jetzt. Lass leer, was du nicht brauchst.", color = c.ink2, fontSize = 14.sp)
        if (meters.value?.isEmpty() == true) Text("Lege zuerst einen Zähler an.", color = c.error, fontSize = 14.sp)
        meters.value?.forEach { m -> NumberField(v[m.id].orEmpty(), { v[m.id] = it }, m.name, m.unit, Modifier.fillMaxWidth()) }
    }) {
        val filled = v.filterValues { it.isNotBlank() }
        Button({
            val steps = meters.value.orEmpty().filter { it.id in filled }.map { Span(it.id, it.name, it.kind, it.unit, it.factor, parseNumber(filled.getValue(it.id))!!, null) }
            val a = Activity(0, name.trim(), System.currentTimeMillis() / 1000, null, steps)
            scope.launch { kotlinx.coroutines.withContext(Dispatchers.IO) { Db.get(ctx).putActivity(a) }; onClose() }
        }, enabled = name.isNotBlank() && filled.isNotEmpty() && filled.values.all { parseNumber(it) != null }) { Text("Jetzt starten") }
    }
}

@Composable
private fun EndPage(a: Activity, onClose: () -> Unit) {
    val ctx = LocalContext.current; val c = LocalPalette.current; val scope = rememberCoroutineScope()
    val v = remember { mutableStateMapOf<Int, String>().apply { val s = Settings(ctx); a.steps.forEachIndexed { i, st -> put(i, fresh(s, st.meterId)?.let(::plain).orEmpty()) } } }
    val values = a.steps.indices.map { parseNumber(v[it].orEmpty()) }
    FormPage("${a.name} beenden", onClose, form = {
        Text("Zählerstand jetzt", color = c.ink2, fontSize = 14.sp)
        a.steps.forEachIndexed { i, s ->
            NumberField(v[i].orEmpty(), { v[i] = it }, s.name, s.unit, Modifier.fillMaxWidth())
            Text("Am Anfang: ${plain(s.from)} ${s.unit}", color = if (values[i]?.let { it < s.from } == true) c.error else c.ink2, fontSize = 13.sp)
        }
    }) {
        Button({
            val done = a.copy(end = System.currentTimeMillis() / 1000, steps = a.steps.mapIndexed { i, s -> s.copy(to = values[i]) })
            scope.launch { kotlinx.coroutines.withContext(Dispatchers.IO) { Db.get(ctx).putActivity(done) }; onClose() }
        }, enabled = a.steps.indices.all { i -> values[i]?.let { it >= a.steps[i].from } == true }) { Text("Fertig") }
    }
}
