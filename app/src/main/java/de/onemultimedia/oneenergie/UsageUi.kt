package de.onemultimedia.oneenergie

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
import kotlinx.coroutines.withContext
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt

private class Usage(
    val kinds: List<Summary>, val empty: Boolean, val errors: List<String>, val now: Now?, val stands: Map<Kind, List<Stand>>,
    val month: List<MonthOutlook>, val outlook: List<Outlook>, val prices: List<PriceHour>, val shares: List<Share>, val place: Place, val places: List<Place>
)

/** Lädt neu, sobald sich etwas in der Datenbank ändert. */
@Composable
fun <T> loaded(vararg keys: Any?, block: (android.content.Context) -> T): T? {
    val ctx = LocalContext.current.applicationContext
    val v by Db.version.collectAsState()
    return produceState<T?>(null, v, *keys) { value = withContext(Dispatchers.IO) { block(ctx) } }.value
}

@Composable
fun UsageScreen(
    detail: Kind?, period: Period, anchor: LocalDate, onDetail: (Kind?) -> Unit, onPeriod: (Period) -> Unit, onDay: (LocalDate) -> Unit,
    stats: Boolean, onStats: (Boolean) -> Unit, onPlace: () -> Unit, onTab: (Int) -> Unit
) {
    val c = LocalPalette.current
    val ctx = LocalContext.current
    val syncing by Sync.running.collectAsState()
    val data = loaded(period, anchor, detail) { x ->
        val db = Db.get(x); val meters = db.here(); val s = Settings(x); val (from, to) = period.range(anchor)
        Usage(
            Kind.entries.map { Stats.summary(x, it, period, anchor) }, meters.isEmpty(),
            db.connections().mapNotNull { con -> s.error(con.id)?.let { "${con.provider.title}: $it" } }, NowCalc.load(x),
            Kind.entries.associateWith { k -> stands(x, meters.filter { it.kind == k && it.type.counts }) }, Kind.entries.mapNotNull { Stats.month(x, it) }, Kind.entries.mapNotNull { Stats.outlook(x, it) },
            if (period == Period.TAG && meters.any { it.kind == Kind.STROM && it.type.counts }) NowCalc.prices(x, anchor) else emptyList(),
            meters.filter { it.kind == detail }.map { m -> Share(m, db.days(m, from, minOf(to, LocalDate.now())).values.takeIf { it.isNotEmpty() }?.sum()) }, db.place(), db.places()
        )
    }
    val today = LocalDate.now()
    var kind by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<Kind?>(null) }
    // Eine geöffnete Seite beginnt oben, auch wenn die Übersicht gescrollt war.
    val scroll = androidx.compose.runtime.key(detail, stats) { rememberScrollState() }
    Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth().height(if (detail == null) 68.dp else 56.dp), verticalAlignment = Alignment.CenterVertically) {
            if (detail != null) IconButton({ onDetail(null) }) { Icon(painterResource(R.drawable.i_arrow_back), "Zurück") }
            if (detail != null) Text(detail.title, fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            else Column(Modifier.weight(1f)) {
                Text("Mein Verbrauch", fontSize = 24.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold)
                data?.let { PlacePicker(it.places, it.place, onPlace) }
            }
            if (syncing) Box(Modifier.size(48.dp), Alignment.Center) { CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) }
            else IconButton({ Sync.now(ctx) }) { Icon(painterResource(R.drawable.i_refresh), "Aktualisieren") }
        }
        val update by Updater.available.collectAsState()
        if (update != null) UpdateCard()
        if (detail == null) SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            listOf(false to "Aktuell", true to "Statistik").forEachIndexed { i, (v, t) -> SegmentedButton(v == stats, { onStats(v) }, SegmentedButtonDefaults.itemShape(i, 2), icon = {}) { Text(t) } }
        }
        if (stats && detail == null) { StatsPage(kind, { kind = it }, onPlace); AdBanner(); Spacer(Modifier.height(12.dp)); return@Column }
        if (data?.empty == true) { Welcome(onTab); AdBanner(); Spacer(Modifier.height(12.dp)); return@Column }
        if (detail == null) data?.now?.let { NowCard(it) { onTab(2) } }
        if (detail == null && data != null) AdBanner()
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            Period.entries.forEachIndexed { i, p ->
                SegmentedButton(p == period, { onPeriod(p) }, SegmentedButtonDefaults.itemShape(i, Period.entries.size), icon = {}) { Text(p.title) }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton({ onDay(period.shift(anchor, -1)) }) { Icon(painterResource(R.drawable.i_chevron_left), "Früher") }
            Text(period.label(anchor), Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).clickable { onDay(today) }.padding(vertical = 10.dp),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center, fontWeight = FontWeight.SemiBold)
            IconButton({ onDay(minOf(period.shift(anchor, 1), today)) }, enabled = period.range(anchor).second < today) { Icon(painterResource(R.drawable.i_chevron_right), "Später") }
        }
        data?.errors?.forEach { Text(it, color = c.error, fontSize = 14.sp) }
        if (data != null) {
            if (detail == null) {
                Combined(data.kinds, period, data.prices)
                KindList(data.kinds, period, data.stands, onDetail) { onTab(if (it == Kind.STROM) 2 else 1) }
            } else Detail(data.kinds.first { it.kind == detail }, period, data.stands[detail].orEmpty(), data.prices.takeIf { detail == Kind.STROM }.orEmpty())
            if (detail != null && data.shares.size > 1) SharesCard(detail, data.shares, "Deine Zähler")
            data.month.filter { detail == null || it.kind == detail }.takeIf { it.isNotEmpty() }?.let { MonthCard(it, today) }
            data.outlook.filter { detail == null || it.kind == detail }.takeIf { it.isNotEmpty() }?.let { OutlookCard(it) }
        }
        Spacer(Modifier.height(12.dp))
    }
}

/** Gewählte Wohnung unter der Überschrift. */
@Composable
private fun PlacePicker(places: List<Place>, now: Place, onPlace: () -> Unit) {
    val c = LocalPalette.current; val ctx = LocalContext.current
    var open by remember { mutableStateOf(false) }
    Box {
        Row(Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClickLabel = "Wohnung wechseln") { if (places.size > 1) open = true else onPlace() }.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(R.drawable.i_home), null, Modifier.size(16.dp), tint = c.ink2); Text(now.name, Modifier.padding(start = 4.dp), color = c.ink2, fontSize = 14.sp, maxLines = 1)
            Icon(painterResource(R.drawable.i_chevron_right), null, Modifier.size(16.dp), tint = c.ink2)
        }
        androidx.compose.material3.DropdownMenu(open, { open = false }) {
            places.forEach { p -> androidx.compose.material3.DropdownMenuItem({ Text(p.name, fontWeight = if (p.uid == now.uid) FontWeight.Bold else FontWeight.Normal) }, { open = false; Settings(ctx).place = p.uid; Sync.refreshWidgets(ctx) }) }
            HorizontalDivider(color = c.line)
            androidx.compose.material3.DropdownMenuItem({ Text("Wohnung und Verträge") }, { open = false; onPlace() })
        }
    }
}

/** Womit der laufende Monat voraussichtlich endet. */
@Composable
private fun MonthCard(list: List<MonthOutlook>, today: LocalDate) {
    val c = LocalPalette.current; val costs = list.mapNotNull { it.cost }
    CardBox {
        Row(Modifier.fillMaxWidth()) {
            Text("Prognose für ${today.format(de("MMMM"))}", Modifier.alignByBaseline().weight(1f), fontSize = 18.sp, fontWeight = FontWeight.Bold)
            if (costs.size > 1 && costs.size == list.size) Text("ca. ${num(costs.sum(), 0)} €", Modifier.alignByBaseline(), fontSize = 18.sp, fontWeight = FontWeight.Bold)
        }
        list.forEach { o ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                KindTile(o.kind)
                Column(Modifier.padding(start = 12.dp).weight(1f)) {
                    Text(o.kind.title, fontWeight = FontWeight.SemiBold)
                    o.soFar?.let { val (v, u) = amount(o.kind, it); Text("Bisher $v $u", color = c.ink2, fontSize = 13.sp) }
                    if (o.total == null) Text("Dafür braucht die App Werte aus mindestens 7 der letzten 28 Tage", color = c.ink2, fontSize = 13.sp)
                }
                if (o.total != null) Column(horizontalAlignment = Alignment.End) {
                    val (v, u) = amount(o.kind, o.total)
                    Text("ca. $v $u", fontWeight = FontWeight.Bold)
                    o.cost?.let { Text("ca. ${num(it, 0)} €", color = c.ink2, fontSize = 13.sp) }
                }
            }
        }
        if (list.any { it.total != null }) Text("Vorläufig bis zum Monatsende: Fehlende Tage sind nach deinem Verbrauch der letzten Wochen geschätzt.", color = c.ink2, fontSize = 13.sp)
    }
}

/** Was die nächsten zwölf Monate voraussichtlich bringen, mit dem passenden Abschlag. */
@Composable
private fun OutlookCard(list: List<Outlook>) {
    val c = LocalPalette.current
    CardBox {
        Text("Prognose für 12 Monate", fontSize = 18.sp, fontWeight = FontWeight.Bold)
        list.forEach { o ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                KindTile(o.kind)
                Column(Modifier.padding(start = 12.dp).weight(1f)) {
                    Text(o.kind.title, fontWeight = FontWeight.SemiBold)
                    Text(o.basis, color = c.ink2, fontSize = 13.sp)
                }
                if (o.total != null) Column(horizontalAlignment = Alignment.End) {
                    Text("${num(o.total, 0)} ${o.kind.unit}", fontWeight = FontWeight.Bold)
                    o.cost?.let { Text("${num(it, 0)} € · ${num(it / 12, 0)} € im Monat", color = c.ink2, fontSize = 13.sp) }
                }
            }
        }
        if (list.any { it.cost != null }) Text("Vergleiche den Betrag im Monat mit deinem Abschlag. Gerechnet mit deinem heutigen Preis.", color = c.ink2, fontSize = 13.sp)
    }
}

@Composable
private fun Welcome(onTab: (Int) -> Unit) {
    val c = LocalPalette.current
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.hero).padding(24.dp), Arrangement.spacedBy(12.dp)) {
        Text("Womit möchtest du anfangen?", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Color.White)
        Text("Strom, Heizung und Wasser in einer App. Mit Kosten, Prognose und Widgets für den Startbildschirm.", color = LocalPalette.current.soft)
    }
    CardBox {
        listOf(
            Triple(Kind.STROM, "Strom automatisch", "Verbinde deinen smarten Zähler, zum Beispiel über Inexogy, Tibber oder Powerfox."),
            Triple(Kind.HEIZUNG, "Heizung ablesen", "Zählerstand fotografieren oder eintippen, die App rechnet den Verbrauch aus."),
            Triple(Kind.WASSER, "Wasser im Blick", "Sieh früh, wenn mehr läuft als sonst.")
        ).forEach { (k, t, d) ->
            Row(Modifier.padding(vertical = 4.dp)) {
                KindTile(k)
                Column(Modifier.padding(start = 12.dp)) { Text(t, fontWeight = FontWeight.SemiBold); Text(d, color = c.ink2, fontSize = 14.sp) }
            }
        }
    }
    Button({ onTab(2) }, Modifier.fillMaxWidth().height(48.dp)) { Text("Stromzähler verbinden") }
    OutlinedButton({ onTab(1) }, Modifier.fillMaxWidth().height(48.dp)) { Text("Zähler von Hand ablesen") }
}

@Composable
fun KindTile(k: Kind) {
    val col = LocalPalette.current.of(k)
    Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(col.copy(alpha = .14f)), Alignment.Center) { Icon(painterResource(k.icon), null, Modifier.size(22.dp), tint = col) }
}

private fun changeText(s: Summary, period: Period): String? {
    val pc = (abs(s.change ?: return s.hint) * 100).roundToInt()
    val t = if (pc == 0) "Wie im ${period.previousName}" else "${if (s.change > 0) "▲" else "▼"} $pc % zum ${period.previousName}"
    return t.replace("im Vorwoche", "in der Vorwoche").replace("im Vortag", "am Vortag").replace("zum Vorwoche", "zur Vorwoche")
}

/** Eine Zeile im gemeinsamen Diagramm. Alle Zeilen teilen sich Zeitachse und Auswahl, jede hat ihre eigene Einheit. */
private class Panel(val name: String, val icon: Int?, val total: String, val values: List<Double?>, val colors: List<Color>, val show: (Double) -> String)

@Composable
private fun kindPanel(s: Summary): Panel? {
    if (s.bars.none { it.value != null }) return null
    val c = LocalPalette.current
    val litre = s.kind == Kind.WASSER && s.bars.maxOf { it.value ?: 0.0 } < 1.0
    val (v, u) = s.total?.let { amount(s.kind, it) } ?: ("–" to s.kind.unit)
    return Panel(s.kind.title, s.kind.icon, "$v $u", s.bars.map { it.value }, List(s.bars.size) { c.of(s.kind) }) { if (litre) "${num(it * 1000, 0)} Liter" else "${num(it)} ${s.kind.unit}" }
}

@Composable
private fun pricePanel(p: List<PriceHour>): Panel? {
    if (p.size < 2) return null
    val c = LocalPalette.current; val by = p.associateBy { it.hour }
    val dynamic = Settings(LocalContext.current).isDynamic(LocalDate.now())
    return Panel(if (dynamic) "Dein Strompreis" else "Börsenpreis", R.drawable.i_bolt, "Ø ${cent(p.map { it.eur }.average())}/kWh",
        (0..23).map { by[it]?.eur }, (0..23).map { by[it]?.let { h -> c.of(h.level) } ?: c.track }) { v -> "${cent(v)}/kWh" + (p.firstOrNull { it.eur == v }?.let { ", ${it.level.word}" } ?: "") }
}

/** Strom, Heizung und Wasser in einem Diagramm. Kilowattstunden und Kubikmeter passen nicht auf eine Achse, deshalb liegen sie genau untereinander. */
@Composable
private fun Combined(kinds: List<Summary>, period: Period, prices: List<PriceHour>) {
    val c = LocalPalette.current
    val panels = kinds.flatMap { listOfNotNull(kindPanel(it), if (it.kind == Kind.STROM) pricePanel(prices) else null) }
    if (panels.isEmpty()) return
    CardBox {
        Panels(panels, kinds.firstOrNull { k -> k.bars.isNotEmpty() }?.bars?.map { it.label to it.long } ?: hourLabels, prices.firstOrNull { it.current }?.hour, 56.dp, "Verlauf", period)
        val missing = kinds.filter { it.hasMeter && it.total != null && it.bars.none { b -> b.value != null } }
        if (missing.isNotEmpty()) Text("${missing.joinToString(" und ") { it.kind.title }}: Stundenwerte liefert nur ein smarter Zähler, ab „Woche“ siehst du den Verlauf.", color = c.ink2, fontSize = 13.sp)
    }
}

private val hourLabels = (0..23).map { (if (it % 6 == 0) "$it" else "") to "$it–${it + 1} Uhr" }

@Composable
private fun Panels(panels: List<Panel>, labels: List<Pair<String, String>>, current: Int?, height: androidx.compose.ui.unit.Dp, title: String, period: Period, axis: Boolean = false) {
    val c = LocalPalette.current
    var selected by remember(period, labels) { mutableStateOf<Int?>(null) }
    val tm = rememberTextMeasurer(); val style = TextStyle(color = c.ink2, fontSize = 11.sp)
    Row(Modifier.fillMaxWidth()) {
        Text(selected?.let { labels[it].second } ?: title, Modifier.alignByBaseline().weight(1f), fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Text(if (selected == null) "Balken antippen" else "Auswahl aufheben", Modifier.alignByBaseline().clickable(enabled = selected != null) { selected = null }, color = c.ink2, fontSize = 13.sp)
    }
    panels.forEachIndexed { n, p ->
        val last = n == panels.lastIndex; val x0dp = if (axis) 36.dp else 0.dp
        val hi = maxOf(p.values.maxOf { it ?: 0.0 }, 0.0); val lo = minOf(p.values.minOf { it ?: 0.0 }, 0.0)
        // Liter statt Kubikmeter auch an der Achse
        val litre = p.show(0.0).endsWith("Liter"); val f = if (litre) 1000.0 else if (p.show(0.0).contains("ct")) 100.0 else 1.0
        val t = ticks(hi * f); val top = if (axis) t.last() / f else hi; val span = (top - lo).coerceAtLeast(1e-9)
        Column {
            Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(RoundedCornerShape(2.dp)).background(p.colors.distinct().singleOrNull() ?: c.ink2))
                Text(if (axis && litre) "${p.name} in Liter" else p.name, Modifier.padding(start = 8.dp).weight(1f), color = c.ink2, fontSize = 13.sp)
                Text(selected?.let { i -> p.values[i]?.let(p.show) ?: "keine Daten" } ?: p.total, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
            Canvas(
                Modifier.fillMaxWidth().height(height + if (last) 18.dp else 0.dp)
                    .semantics { contentDescription = "Diagramm ${p.name}" }
                    .pointerInput(labels) {
                        detectTapGestures { o ->
                            val x0 = x0dp.toPx(); val i = floor((o.x - x0) / ((size.width - x0) / labels.size)).toInt()
                            selected = i.takeIf { it in labels.indices && it != selected }
                        }
                    }
            ) {
                val x0 = x0dp.toPx(); val h = height.toPx(); val w = size.width - x0; val slot = w / labels.size
                val y = { v: Double -> ((top - v) / span * h).toFloat() }
                if (axis) t.forEach { v ->
                    val yy = y(v / f); drawLine(c.line, Offset(x0, yy), Offset(size.width, yy), 1.dp.toPx())
                    val l = tm.measure(num(v, if (t[1] % 1.0 == 0.0) 0 else if (t[1] * 10 % 1.0 < 1e-9) 1 else 2), style)
                    drawText(l, topLeft = Offset(x0 - 6.dp.toPx() - l.size.width, (yy - l.size.height / 2).coerceAtLeast(-6.dp.toPx())))
                } else drawLine(c.line, Offset(x0, y(0.0)), Offset(size.width, y(0.0)), 1.dp.toPx())
                val bw = minOf(slot - 2.dp.toPx(), 24.dp.toPx()).coerceAtLeast(2f)
                p.values.forEachIndexed { i, v ->
                    if (v == null) return@forEachIndexed
                    val a = y(v); val z = y(0.0); val bh = maxOf(abs(a - z), 2.dp.toPx()); val yt = if (v >= 0) z - bh else z
                    val cr = CornerRadius(minOf(3.dp.toPx(), bh, bw / 2)); val x = x0 + i * slot + (slot - bw) / 2; val box = Rect(x, yt, x + bw, yt + bh)
                    val path = Path().apply { addRoundRect(if (v >= 0) RoundRect(box, topLeft = cr, topRight = cr) else RoundRect(box, bottomLeft = cr, bottomRight = cr)) }
                    drawPath(path, p.colors[i], alpha = if (selected == null || selected == i) 1f else .3f)
                }
                if (last) labels.forEachIndexed { i, (l, _) ->
                    if (i == current) drawRect(c.ink, Offset(x0 + i * slot, h + 1.dp.toPx()), androidx.compose.ui.geometry.Size(slot, 2.dp.toPx()))
                    if (l.isNotEmpty()) {
                        val m = tm.measure(l, style)
                        drawText(m, topLeft = Offset((x0 + (i + .5f) * slot - m.size.width / 2).coerceIn(0f, size.width - m.size.width), h + 5.dp.toPx()))
                    }
                }
            }
        }
    }
}

/** Alle drei Bereiche in einer Liste, darüber die Summe. */
@Composable
private fun KindList(kinds: List<Summary>, period: Period, stands: Map<Kind, List<Stand>>, onDetail: (Kind) -> Unit, onSetup: (Kind) -> Unit) {
    val c = LocalPalette.current; val costs = kinds.mapNotNull { it.cost }
    CardBox {
        Row(Modifier.fillMaxWidth()) {
            Text("Verbrauch und Kosten", Modifier.alignByBaseline().weight(1f), fontSize = 18.sp, fontWeight = FontWeight.Bold)
            if (costs.size > 1) Text(euro(costs.sum()), Modifier.alignByBaseline(), fontSize = 18.sp, fontWeight = FontWeight.Bold)
        }
        kinds.forEachIndexed { i, s ->
            if (i > 0) HorizontalDivider(color = c.line)
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { if (s.hasMeter) onDetail(s.kind) else onSetup(s.kind) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                KindTile(s.kind)
                Column(Modifier.padding(horizontal = 12.dp).weight(1f)) {
                    Text(s.kind.title, fontWeight = FontWeight.SemiBold)
                    val sub = if (!s.hasMeter) (if (s.kind == Kind.STROM) "Zähler verbinden" else "Zähler einrichten") else changeText(s, period)
                    sub?.let { Text(it, color = c.ink2, fontSize = 13.sp) }
                    // Beim Strom steht er schon in der Kopfkarte.
                    if (s.kind != Kind.STROM) stands[s.kind].orEmpty().forEach { Text("Stand ${num(it.value, 3)} ${it.unit}", color = c.ink2, fontSize = 13.sp) }
                }
                if (s.hasMeter) Column(horizontalAlignment = Alignment.End) {
                    val (v, u) = s.total?.let { amount(s.kind, it) } ?: ("–" to s.kind.unit)
                    Row { Text(v, Modifier.alignByBaseline(), fontSize = 18.sp, fontWeight = FontWeight.Bold); Text(" $u", Modifier.alignByBaseline(), color = c.ink2, fontSize = 13.sp) }
                    s.cost?.let { Text(euro(it), color = c.ink2, fontSize = 14.sp) }
                }
                Icon(painterResource(R.drawable.i_chevron_right), null, Modifier.padding(start = 4.dp).size(20.dp), tint = c.ink2)
            }
        }
    }
}

@Composable
private fun Figures(s: Summary, period: Period) {
    val c = LocalPalette.current
    val (v, u) = s.total?.let { amount(s.kind, it) } ?: ("–" to s.kind.unit)
    Row(verticalAlignment = Alignment.Bottom) {
        Text(v, fontSize = 36.sp, fontWeight = FontWeight.Bold, lineHeight = 40.sp)
        Text(" $u", color = c.ink2, modifier = Modifier.padding(bottom = 5.dp).weight(1f))
        s.cost?.let { Text(euro(it), fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 5.dp)) }
    }
    changeText(s, period)?.let { Text(it, color = c.ink2, fontSize = 14.sp) }
}

/** Runde Achsenteilung mit zwei bis vier Schritten. */
internal fun ticks(max: Double): List<Double> {
    if (max <= 0) return listOf(0.0, 1.0)
    val raw = max / 3; val mag = 10.0.pow(floor(log10(raw)))
    val step = listOf(1.0, 2.0, 2.5, 5.0, 10.0).first { it * mag >= raw - 1e-12 } * mag
    val n = kotlin.math.ceil(max / step - 1e-9).toInt()
    return (0..n).map { it * step }
}

@Composable
private fun Detail(s: Summary, period: Period, stands: List<Stand>, prices: List<PriceHour>) {
    val c = LocalPalette.current
    val litre = s.kind == Kind.WASSER && (s.bars.maxOfOrNull { it.value ?: 0.0 } ?: 0.0) < 1.0
    fun show(v: Double) = if (litre) "${num(v * 1000, 0)} Liter" else "${num(v, 2)} ${s.kind.unit}"
    CardBox { Column { Figures(s, period) }; StandLines(stands) }
    val panels = listOfNotNull(kindPanel(s), pricePanel(prices))
    if (panels.isNotEmpty()) CardBox { Panels(panels, s.bars.map { it.label to it.long }.ifEmpty { hourLabels }, prices.firstOrNull { it.current }?.hour, if (panels.size > 1) 120.dp else 190.dp, "Verlauf", period, axis = true) }
    if (s.total != null && s.bars.none { it.value != null }) Text("Ein Stundenverlauf ist für diesen Tag nicht verfügbar. Der Wert ist das Tagesmittel zwischen zwei Ablesungen oder kommt so vom Anbieter.", color = c.ink2, fontSize = 14.sp)
    val rows = s.bars.filter { it.value != null }
    if (rows.isNotEmpty()) CardBox {
        Text("Einzelwerte", fontSize = 18.sp, fontWeight = FontWeight.Bold)
        rows.asReversed().forEachIndexed { i, b ->
            if (i > 0) HorizontalDivider(color = c.line)
            Row(Modifier.fillMaxWidth()) { Text(b.long, Modifier.weight(1f)); Text(show(b.value!!), fontWeight = FontWeight.SemiBold) }
        }
    }
}
