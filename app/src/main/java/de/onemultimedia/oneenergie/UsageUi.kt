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
import androidx.compose.ui.graphics.drawscope.DrawScope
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

private class Usage(val kinds: List<Summary>, val watt: String?, val empty: Boolean, val errors: List<String>, val now: Now?, val stands: Map<Kind, List<Stand>>, val outlook: List<Outlook>)

/** Lädt neu, sobald sich etwas in der Datenbank ändert. */
@Composable
fun <T> loaded(vararg keys: Any?, block: (android.content.Context) -> T): T? {
    val ctx = LocalContext.current.applicationContext
    val v by Db.version.collectAsState()
    return produceState<T?>(null, v, *keys) { value = withContext(Dispatchers.IO) { block(ctx) } }.value
}

@Composable
fun UsageScreen(
    detail: Kind?, period: Period, anchor: LocalDate, onDetail: (Kind?) -> Unit, onPeriod: (Period) -> Unit, onDay: (LocalDate) -> Unit, onTab: (Int) -> Unit
) {
    val c = LocalPalette.current
    val ctx = LocalContext.current
    val syncing by Sync.running.collectAsState()
    val data = loaded(period, anchor) { x ->
        val db = Db.get(x); val meters = db.meters(); val s = Settings(x)
        Usage(
            Kind.entries.map { Stats.summary(x, it, period, anchor) }, meters.filter { it.kind == Kind.STROM }.let { e -> liveWatt(x, e)?.let { wattText(x, it, e) } }, meters.isEmpty(),
            db.connections().mapNotNull { con -> s.error(con.id)?.let { "${con.provider.title}: $it" } }, NowCalc.load(x),
            // Beim Strom steht er schon oben in der Karte.
            listOf(Kind.HEIZUNG, Kind.WASSER).associateWith { k -> stands(x, meters.filter { it.kind == k }) },
            Kind.entries.mapNotNull { Stats.outlook(x, it) }
        )
    }
    val today = LocalDate.now()
    // Eine geöffnete Seite beginnt oben, auch wenn die Übersicht gescrollt war.
    val scroll = androidx.compose.runtime.key(detail) { rememberScrollState() }
    Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
            if (detail != null) IconButton({ onDetail(null) }) { Icon(painterResource(R.drawable.i_arrow_back), "Zurück") }
            Text(detail?.title ?: "Mein Verbrauch", fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            if (syncing) Box(Modifier.size(48.dp), Alignment.Center) { CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) }
            else IconButton({ Sync.now(ctx) }) { Icon(painterResource(R.drawable.i_refresh), "Aktualisieren") }
        }
        val update by Updater.available.collectAsState()
        if (update != null) UpdateCard()
        if (data?.empty == true) { Welcome(onTab); return@Column }
        if (detail == null || detail == Kind.STROM) data?.now?.let { NowCard(it) { onTab(2) } }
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
                val costs = data.kinds.mapNotNull { it.cost }
                if (costs.size > 1) Text("Zusammen ${euro(costs.sum())}", color = c.ink2)
                data.kinds.forEach { KindCard(it, period, data.stands[it.kind].orEmpty(), data.watt.takeIf { _ -> it.kind == Kind.STROM && period.range(anchor).second >= today }, onClick = { onDetail(it.kind) }) { onTab(if (it.kind == Kind.STROM) 2 else 1) } }
            } else Detail(data.kinds.first { it.kind == detail }, period, data.stands[detail].orEmpty())
            data.outlook.filter { detail == null || it.kind == detail }.takeIf { it.isNotEmpty() }?.let { OutlookCard(it) }
        }
        Spacer(Modifier.height(12.dp))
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
                Icon(painterResource(o.kind.icon), null, Modifier.size(22.dp), tint = c.of(o.kind))
                Column(Modifier.padding(start = 10.dp).weight(1f)) {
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
    Column(Modifier.fillMaxWidth().padding(top = 40.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { Kind.entries.forEach { Icon(painterResource(it.icon), null, Modifier.size(36.dp), tint = c.of(it)) } }
        Text("Womit möchtest du anfangen?", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text("Verbinde deinen smarten Stromzähler, dann holt die App deinen Verbrauch selbst ab. Heizung und Wasser kannst du abtippen oder fotografieren.", color = c.ink2)
        Button({ onTab(2) }, Modifier.fillMaxWidth()) { Text("Stromzähler verbinden") }
        OutlinedButton({ onTab(1) }, Modifier.fillMaxWidth()) { Text("Zähler von Hand ablesen") }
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
    val change = s.change?.let {
        val pc = (abs(it) * 100).roundToInt()
        if (pc == 0) "Etwa so viel wie im ${period.previousName}" else "${if (it > 0) "▲" else "▼"} $pc % ${if (it > 0) "mehr" else "weniger"} als im ${period.previousName}"
    }
    (change?.replace("im Vorwoche", "in der Vorwoche")?.replace("im Vortag", "am Vortag") ?: s.hint)?.let { Text(it, color = c.ink2, fontSize = 14.sp) }
}

@Composable
private fun KindCard(s: Summary, period: Period, stands: List<Stand>, watt: String?, onClick: () -> Unit, onSetup: () -> Unit) {
    val c = LocalPalette.current
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.card).clickable(onClick = if (s.hasMeter) onClick else onSetup).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(s.kind.icon), null, Modifier.size(22.dp), tint = c.of(s.kind))
            Text(s.kind.title, Modifier.padding(start = 6.dp).weight(1f), fontWeight = FontWeight.SemiBold)
            watt?.let { Text("Jetzt $it", color = c.ink2, fontSize = 14.sp) }
            Icon(painterResource(R.drawable.i_chevron_right), null, tint = c.ink2)
        }
        if (!s.hasMeter) { Text(if (s.kind == Kind.STROM) "Zähler verbinden" else "Zähler einrichten", color = c.ink2); return@Column }
        Figures(s, period)
        StandLines(stands)
        if (s.bars.any { it.value != null }) {
            Spacer(Modifier.height(6.dp))
            Canvas(Modifier.fillMaxWidth().height(44.dp)) { drawBars(s.bars, s.bars.maxOf { it.value ?: 0.0 }, 0f, size.width, size.height, c.of(s.kind), c.track, null) }
        }
    }
}

private fun DrawScope.drawBars(bars: List<Bar>, max: Double, x0: Float, w: Float, h: Float, color: Color, empty: Color, selected: Int?) {
    val slot = w / bars.size
    val bw = minOf(slot - 2.dp.toPx(), 24.dp.toPx()).coerceAtLeast(2f)
    bars.forEachIndexed { i, b ->
        val v = b.value
        val bh = if (v == null) 2.dp.toPx() else maxOf((v / max.coerceAtLeast(1e-9) * h).toFloat(), 2.dp.toPx())
        val r = CornerRadius(minOf(4.dp.toPx(), bh, bw / 2))
        val l = x0 + i * slot + (slot - bw) / 2
        val path = Path().apply { addRoundRect(RoundRect(Rect(l, h - bh, l + bw, h), topLeft = r, topRight = r)) }
        drawPath(path, if (v == null) empty else color, alpha = if (selected == null || selected == i) 1f else .4f)
    }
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
private fun Detail(s: Summary, period: Period, stands: List<Stand>) {
    val c = LocalPalette.current
    var selected by remember(s) { mutableStateOf<Int?>(null) }
    val max = s.bars.maxOfOrNull { it.value ?: 0.0 } ?: 0.0
    // Ein Diagramm, eine Einheit: Liter nur, wenn alle Balken unter 1 m³ liegen.
    val litre = s.kind == Kind.WASSER && max < 1.0
    val f = if (litre) 1000.0 else 1.0
    val unit = if (litre) "Liter" else s.kind.unit
    fun show(v: Double) = "${num(v * f, if (litre) 0 else 2)} $unit"
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.card).padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Figures(s, period)
        StandLines(stands)
        if (s.bars.none { it.value != null }) {
            if (s.total != null) Text("Ein Stundenverlauf ist für diesen Tag nicht verfügbar. Der Wert ist das Tagesmittel zwischen zwei Ablesungen oder kommt so vom Anbieter.", color = c.ink2, fontSize = 14.sp)
            return@Column
        }
        Spacer(Modifier.height(8.dp))
        val b = selected?.let { s.bars[it] }
        Text(b?.let { "${it.long}: ${it.value?.let(::show) ?: "keine Daten"}" } ?: "Angaben in $unit · Balken antippen", fontSize = 14.sp, color = if (b == null) c.ink2 else c.ink)
        val tm = rememberTextMeasurer()
        val style = TextStyle(color = c.ink2, fontSize = 11.sp)
        val t = ticks(max * f)
        Canvas(
            Modifier.fillMaxWidth().height(220.dp)
                .semantics { contentDescription = "Diagramm ${s.kind.title}, alle Werte stehen in der Tabelle darunter" }
                .pointerInput(s) {
                    detectTapGestures { o ->
                        val x0 = 40.dp.toPx(); val i = ((o.x - x0) / ((size.width - x0) / s.bars.size)).toInt()
                        selected = if (o.x < x0 || i !in s.bars.indices || i == selected) null else i
                    }
                }
        ) {
            val x0 = 40.dp.toPx(); val h = size.height - 22.dp.toPx(); val top = 8.dp.toPx(); val ph = h - top
            val dec = if (t[1] % 1.0 == 0.0) 0 else if (t[1] * 10 % 1.0 < 1e-9) 1 else 2
            t.forEach { v ->
                val y = h - (v / t.last() * ph).toFloat()
                drawLine(c.line, Offset(x0, y), Offset(size.width, y), 1.dp.toPx())
                val l = tm.measure(num(v, dec), style)
                drawText(l, topLeft = Offset(x0 - 6.dp.toPx() - l.size.width, y - l.size.height / 2))
            }
            val w = size.width - x0
            drawContext.transform.translate(0f, top)
            drawBars(s.bars, t.last() / f, x0, w, ph, c.of(s.kind), c.track, selected)
            drawContext.transform.translate(0f, -top)
            s.bars.forEachIndexed { i, bar ->
                if (bar.label.isNotEmpty()) {
                    val l = tm.measure(bar.label, style); val cx = x0 + (i + .5f) * w / s.bars.size
                    drawText(l, topLeft = Offset((cx - l.size.width / 2).coerceAtMost(size.width - l.size.width), h + 5.dp.toPx()))
                }
            }
        }
    }
    val rows = s.bars.filter { it.value != null }
    if (rows.isNotEmpty()) Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.card).padding(horizontal = 16.dp, vertical = 8.dp)) {
        rows.asReversed().forEachIndexed { i, b ->
            if (i > 0) HorizontalDivider(color = c.line)
            Row(Modifier.fillMaxWidth().padding(vertical = 10.dp)) { Text(b.long, Modifier.weight(1f)); Text(show(b.value!!), fontWeight = FontWeight.SemiBold) }
        }
    }
}
