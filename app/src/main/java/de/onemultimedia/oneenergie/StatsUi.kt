package de.onemultimedia.oneenergie

import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt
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
import androidx.compose.material3.FilterChip
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke

private class StatsData(val kinds: List<Kind>, val trend: Trend?, val years: List<YearRow>, val place: Place, val meters: List<Share>)
class Share(val meter: Meter, val total: Double?)

/** Statistik: zwölf Monate gegen das Vorjahr, bei Heizung mit Außentemperatur, und die Kosten nach Jahren. */
@Composable
fun StatsPage(chosen: Kind?, onChoose: (Kind) -> Unit, onPlace: () -> Unit) {
    val c = LocalPalette.current
    val d = loaded(chosen) { x ->
        val db = Db.get(x); val here = db.here(); val kinds = Kind.entries.filter { k -> here.any { it.kind == k && it.type.counts } }
        val k = chosen?.takeIf { it in kinds } ?: kinds.firstOrNull()
        val today = LocalDate.now()
        StatsData(kinds, k?.let { Trends.trend(x, it) }, k?.let { Trends.years(x, it) }.orEmpty(), db.place(),
            here.filter { it.kind == k }.map { m -> Share(m, db.days(m, today.minusDays(365), today.minusDays(1)).values.takeIf { it.isNotEmpty() }?.sum()) })
    } ?: return
    val t = d.trend
    if (t == null) { CardBox { Text("Noch keine Zähler", fontSize = 18.sp, fontWeight = FontWeight.Bold); Text("Sobald du einen Zähler verbindest oder abliest, siehst du hier den Verlauf über das Jahr und die Kosten nach Jahren.", color = c.ink2) }; return }
    if (d.kinds.size > 1) Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
        d.kinds.forEach { k -> FilterChip(k == t.kind, { onChoose(k) }, { Text(k.title) }, leadingIcon = { Icon(painterResource(k.icon), null, Modifier.size(18.dp), tint = c.of(k)) }) }
    }
    TrendCard(t, d.place.region, onPlace)
    if (d.years.isNotEmpty()) YearsCard(t.kind, d.years)
    if (t.kind == Kind.HEIZUNG) d.place.area?.let { a -> d.meters.filter { it.meter.type.counts }.let { l -> if (l.all { it.total != null }) l.sumOf { it.total!! } else null }?.takeIf { t.now.all { v -> v != null } }?.let { AreaCard(it / a) } }
    if (d.meters.size > 1) SharesCard(t.kind, d.meters, "Deine Zähler in den letzten 12 Monaten")
}

private class Curve(val name: String, val values: List<Double?>, val color: Color, val dashed: Boolean)

@Composable
private fun TrendCard(t: Trend, region: String?, onPlace: () -> Unit) {
    val c = LocalPalette.current; val col = c.of(t.kind)
    var selected by remember(t.kind) { mutableStateOf<Int?>(null) }
    val long = t.months.map { it.atDay(1).format(de("MMMM yyyy")) }; val short = t.months.map { it.atDay(1).format(de("MMM")).take(1) }
    fun show(v: Double?) = v?.let { "${num(it, if (t.kind == Kind.WASSER) 1 else 0)} ${t.kind.unit}" } ?: "–"
    CardBox {
        Row(Modifier.fillMaxWidth()) {
            Text(selected?.let { long[it] } ?: "Letzte 12 Monate", Modifier.alignByBaseline().weight(1f), fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text(if (selected == null) "Monat antippen" else "Auswahl aufheben", Modifier.alignByBaseline().clickable(enabled = selected != null) { selected = null }, color = c.ink2, fontSize = 13.sp)
        }
        if (t.now.none { it != null }) { Text("Dafür braucht die App mindestens einen vollständig gemessenen Monat.", color = c.ink2, fontSize = 14.sp); return@CardBox }
        val i = selected
        if (i == null) summary(t)?.let { Text(it, fontSize = 14.sp) }
        val past = t.before.any { it != null }
        Legend(col, false, "Letzte 12 Monate", if (i != null) show(t.now[i]) else show(t.now.filterNotNull().sum()))
        if (past) Legend(c.ink2, true, "Jahr davor", if (i != null) show(t.before[i]) else show(t.before.filterNotNull().sum()))
        if (i != null && t.now[i] != null && (t.before[i] ?: 0.0) > 0) Text("${pc(t.now[i]!! / t.before[i]!! - 1)} als ein Jahr davor", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        LineChart("Verlauf ${t.kind.title}", listOfNotNull(if (past) Curve("Jahr davor", t.before, c.ink2, true) else null, Curve("Letzte 12 Monate", t.now, col, false)), short, selected, 150.dp, t.kind.unit, true) { selected = it }
        if (t.kind == Kind.HEIZUNG) {
            HorizontalDivider(color = c.line)
            if (t.warm.any { it != null }) {
                Text("Außentemperatur, $region", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                fun deg(v: Double?) = v?.let { num(it, 1).replace("-", "−") + " °C" } ?: "–"
                Legend(c.ink, false, "Letzte 12 Monate", if (i != null) deg(t.warm[i]) else "Ø " + deg(t.warm.filterNotNull().average()))
                if (t.warmBefore.any { it != null }) Legend(c.ink2, true, "Jahr davor", if (i != null) deg(t.warmBefore[i]) else "Ø " + deg(t.warmBefore.filterNotNull().average()))
                LineChart("Verlauf Außentemperatur", listOf(Curve("Jahr davor", t.warmBefore, c.ink2, true), Curve("Letzte 12 Monate", t.warm, c.ink, false)), short, selected, 100.dp, "°C", false) { selected = it }
                Text("Mittel im Bundesland. Quelle: Deutscher Wetterdienst", color = c.ink2, fontSize = 13.sp)
            } else if (region == null) {
                Text("Lag es am Wetter? Wähle dein Bundesland, dann siehst du hier auch die Außentemperatur.", color = c.ink2, fontSize = 14.sp)
                OutlinedButton(onPlace, Modifier.fillMaxWidth().height(48.dp)) { Text("Bundesland wählen") }
            } else Text("Die Außentemperatur für $region wird geholt, sobald du online bist.", color = c.ink2, fontSize = 14.sp)
        }
    }
}

internal fun pc(v: Double): String { val p = (abs(v) * 100).roundToInt(); return if (p == 0) "Gleich viel" else "$p % ${if (v > 0) "mehr" else "weniger"}" }
internal fun summary(t: Trend): String? {
    val a = t.change ?: return null
    val span = if (t.compared == 12) "" else " (${t.compared} ${if (t.compared == 1) "Monat" else "Monate"} verglichen)"
    val w = t.warmer
    val weather = if (w == null) "" else if (abs(w) < .1) ", bei gleichem Wetter" else ", dabei war es im Schnitt ${num(abs(w), 1)} °C ${if (w > 0) "wärmer" else "kälter"}"
    return "${pc(a)} als im Jahr davor$weather$span."
}

@Composable
private fun Legend(color: Color, dashed: Boolean, name: String, value: String) = Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    Canvas(Modifier.size(24.dp, 8.dp)) { drawLine(color, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), 2.dp.toPx(), StrokeCap.Round, if (dashed) dash(1.dp.toPx()) else null) }
    Text(name, Modifier.padding(start = 8.dp).weight(1f), color = LocalPalette.current.ink2, fontSize = 13.sp)
    Text(value, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
}
private fun dash(d: Float) = PathEffect.dashPathEffect(floatArrayOf(4 * d, 5 * d))

/** Linien mit gemeinsamer Achse. Lücken bleiben Lücken, ein einzelner Monat dazwischen wird ein Punkt. */
@Composable
private fun LineChart(name: String, curves: List<Curve>, labels: List<String>, selected: Int?, height: androidx.compose.ui.unit.Dp, unit: String, zero: Boolean, onSelect: (Int?) -> Unit) {
    val c = LocalPalette.current; val tm = rememberTextMeasurer(); val style = TextStyle(color = c.ink2, fontSize = 11.sp)
    val all = curves.flatMap { it.values.filterNotNull() }.ifEmpty { return }
    val low = if (zero) 0.0 else minOf(0.0, all.min()); val up = ticks(maxOf(all.max(), 0.0)); val step = up[1]
    val t = (if (low < 0) (kotlin.math.ceil(-low / step).toInt() downTo 1).map { -it * step } else emptyList()) + up
    val now by androidx.compose.runtime.rememberUpdatedState(selected)
    Canvas(Modifier.fillMaxWidth().height(height + 24.dp).semantics { contentDescription = "Diagramm $name" }.pointerInput(name) {
        detectTapGestures { o -> val x0 = 36.dp.toPx(); val i = floor((o.x - x0) / ((size.width - x0) / labels.size)).toInt(); onSelect(i.takeIf { it in labels.indices && it != now }) }
    }) {
        val x0 = 36.dp.toPx(); val top = 6.dp.toPx(); val h = height.toPx(); val slot = (size.width - x0) / labels.size
        val y = { v: Double -> top + ((t.last() - v) / (t.last() - t.first()) * h).toFloat() }; val x = { i: Int -> x0 + (i + .5f) * slot }
        t.forEach { v ->
            drawLine(c.line, Offset(x0, y(v)), Offset(size.width, y(v)), 1.dp.toPx())
            val l = tm.measure(num(v, if (step % 1.0 == 0.0) 0 else 1).replace("-", "−"), style); drawText(l, topLeft = Offset(x0 - 6.dp.toPx() - l.size.width, y(v) - l.size.height / 2))
        }
        selected?.let { drawLine(c.ink2, Offset(x(it), top), Offset(x(it), top + h), 1.dp.toPx()) }
        curves.forEach { k ->
            val path = Path(); var open = false
            k.values.forEachIndexed { i, v ->
                if (v == null) { open = false; return@forEachIndexed }
                if (open) path.lineTo(x(i), y(v)) else path.moveTo(x(i), y(v)); open = true
                if (k.values.getOrNull(i - 1) == null && k.values.getOrNull(i + 1) == null) drawCircle(k.color, 3.dp.toPx(), Offset(x(i), y(v)))
            }
            drawPath(path, k.color, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round, pathEffect = if (k.dashed) dash(1.dp.toPx()) else null))
            selected?.let { i -> k.values[i]?.let { v -> drawCircle(c.card, 6.dp.toPx(), Offset(x(i), y(v))); drawCircle(k.color, 4.dp.toPx(), Offset(x(i), y(v))) } }
        }
        labels.forEachIndexed { i, l -> val m = tm.measure(l, if (i == selected) style.copy(color = c.ink, fontWeight = FontWeight.Bold) else style); drawText(m, topLeft = Offset(x(i) - m.size.width / 2, top + h + 5.dp.toPx())) }
    }
}

/** Mehr zahlen ist rot mit Pfeil nach oben, weniger grün mit Pfeil nach unten. */
@Composable
private fun YearsCard(kind: Kind, years: List<YearRow>) {
    val c = LocalPalette.current; val max = years.maxOf { it.cost ?: 0.0 }; val euros = years.any { it.cost != null }; val most = years.maxOf { it.total }.coerceAtLeast(1e-9)
    CardBox {
        Text(if (euros) "Kosten nach Jahren" else "Verbrauch nach Jahren", fontSize = 18.sp, fontWeight = FontWeight.Bold)
        years.forEach { y ->
            Column(Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("${y.year}", fontWeight = FontWeight.SemiBold)
                        Text(listOfNotNull(y.note, if (euros) "${num(y.total, if (kind == Kind.WASSER) 1 else 0)} ${kind.unit}" else null).joinToString(" · "), color = c.ink2, fontSize = 13.sp)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(if (euros) y.cost?.let(::euro) ?: "–" else "${num(y.total, if (kind == Kind.WASSER) 1 else 0)} ${kind.unit}", fontWeight = FontWeight.Bold)
                        y.change?.let { v ->
                            val p = (abs(v) * 100).roundToInt()
                            Row { if (p > 0) Text(if (v > 0) "▲ " else "▼ ", color = if (v > 0) c.bad else c.good, fontSize = 13.sp)
                                Text(if (p == 0) "wie im Vorjahr" else "$p % ${if (y.byCost) (if (v > 0) "teurer" else "günstiger") else (if (v > 0) "mehr" else "weniger")}", color = c.ink2, fontSize = 13.sp) }
                        }
                    }
                }
                val part = if (euros) (y.cost ?: 0.0) / max.coerceAtLeast(1e-9) else y.total / most
                Box(Modifier.padding(top = 6.dp).fillMaxWidth(part.toFloat().coerceIn(.02f, 1f)).height(8.dp).clip(RoundedCornerShape(topEnd = 4.dp, bottomEnd = 4.dp)).background(c.of(kind)))
            }
        }
        Text((if (years.any { it.change != null }) "Verglichen werden immer dieselben Tage im Jahr davor. " else "") + (if (euros) "Gerechnet mit deinem eingetragenen Tarif, auch für frühere Jahre, wenn dort kein anderer Preis bekannt ist." else "Trage unter „Mehr“ deinen Preis ein, dann siehst du hier auch die Kosten."), color = c.ink2, fontSize = 13.sp)
    }
}

/** Heizung je Quadratmeter macht Wohnungen vergleichbar. */
@Composable
private fun AreaCard(v: Double) = CardBox {
    Text("${num(v, 0)} kWh je m²", fontSize = 18.sp, fontWeight = FontWeight.Bold)
    Text("So viel Heizenergie hast du in den letzten 12 Monaten je Quadratmeter Wohnfläche gebraucht.", color = LocalPalette.current.ink2, fontSize = 14.sp)
}

/** Alle Zähler einer Art, auch die, die nicht zur Summe zählen. */
@Composable
fun SharesCard(kind: Kind, list: List<Share>, title: String) {
    val c = LocalPalette.current; val sum = list.filter { it.meter.type.counts }.sumOf { it.total ?: 0.0 }
    CardBox {
        Text(title, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        list.sortedByDescending { it.meter.type.counts }.forEach { s ->
            val m = s.meter
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TypeTile(m.type)
                Column(Modifier.padding(horizontal = 12.dp).weight(1f)) {
                    Text(m.name, fontWeight = FontWeight.SemiBold)
                    Text(if (!m.type.counts) "Zählt nicht zur Summe" else if (sum > 0 && s.total != null) "${(s.total / sum * 100).roundToInt()} % vom Ganzen" else "Noch keine Werte", color = c.ink2, fontSize = 13.sp)
                }
                Column(horizontalAlignment = Alignment.End) {
                    val (v, u) = s.total?.let { amount(kind, it) } ?: ("–" to kind.unit); Text("$v $u", fontWeight = FontWeight.Bold)
                    if (m.credit > 0 && s.total != null) Text("−${euro(s.total * m.credit)}", color = c.ink2, fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
fun TypeTile(t: Type) {
    val col = LocalPalette.current.of(t.kind)
    Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(col.copy(alpha = .14f)), Alignment.Center) { Icon(painterResource(t.icon), null, Modifier.size(22.dp), tint = col) }
}
