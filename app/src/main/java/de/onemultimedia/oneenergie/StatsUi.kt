package de.onemultimedia.oneenergie

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.YearMonth
import kotlin.math.abs
import kotlin.math.roundToInt

private class Figures(val kind: Kind, val months: List<MonthValue>, val soFar: Pair<Double, Double>?, val year: Double?, val home: Household)

private fun show(k: Kind, v: Double) = amount(k, v).let { (n, u) -> "$n $u" }

/** Langer Blick zurück: Monate, Jahre und Einordnung. Der kurze steht in der Übersicht. */
@Composable
fun StatsScreen(onOpen: (Route) -> Unit) {
    val c = LocalPalette.current
    var chosen by rememberSaveable { mutableStateOf<Kind?>(null) }
    val kinds = loaded { x -> Kind.entries.filter { k -> Db.get(x).meters().any { it.kind == k } } }
    val kind = chosen?.takeIf { it in kinds.orEmpty() } ?: kinds?.firstOrNull()
    val data = loaded(kind) { x -> kind?.let { Figures(it, Stats.months(x, it), Stats.yearToDate(x, it), Stats.lastYear(x, it), Settings(x).household) } }
    Page("Statistik") {
        if (kinds == null) return@Page
        if (kind == null) {
            Text("Sobald ein Zähler Werte hat, siehst du hier deine Monate und Jahre im Vergleich.", color = c.ink2)
            Button({ onOpen(Route.ZAEHLER) }, Modifier.fillMaxWidth().height(48.dp)) { Text("Zähler anlegen") }
            return@Page
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            kinds.forEach { k -> FilterChip(k == kind, { chosen = k }, { Text(k.title) }, leadingIcon = { Icon(painterResource(k.icon), null, Modifier.size(18.dp), tint = c.of(k)) }) }
        }
        val d = data?.takeIf { it.kind == kind } ?: return@Page
        if (d.months.isEmpty()) { Text(if (kind == Kind.STROM) "Noch keine Werte. Nach dem ersten Abruf oder der zweiten Ablesung geht es los." else "Noch keine Werte. Nach der zweiten Ablesung geht es los.", color = c.ink2); return@Page }
        Glance(d); Months(d); Years(d); Comparison(d, onOpen)
    }
}

@Composable
private fun Line(name: String, value: String, note: String? = null) = Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) { Text(name); note?.let { Text(it, color = LocalPalette.current.ink2, fontSize = 13.sp) } }
    Text(value, fontWeight = FontWeight.Bold)
}

@Composable
private fun Glance(d: Figures) = CardBox {
    CardTitle("Auf einen Blick")
    val last = d.months.takeLast(12)
    d.soFar?.let { (now, before) ->
        val pc = ((now / before - 1) * 100).roundToInt()
        Line("Dieses Jahr bis gestern", if (pc == 0) "wie im Vorjahr" else "${if (pc > 0) "▲" else "▼"} ${abs(pc)} %", "${show(d.kind, now)}, im Vorjahr ${show(d.kind, before)}")
    }
    Line("Durchschnitt am Tag", show(d.kind, last.sumOf { it.value } / last.sumOf { it.days }), "aus ${last.sumOf { it.days }} Tagen mit Werten")
    val full = last.filter { it.complete }
    if (full.size >= 2) {
        val hi = full.maxBy { it.value / it.days }; val lo = full.minBy { it.value / it.days }
        Line("Höchster Monat", show(d.kind, hi.value), hi.month.atDay(1).format(de("MMMM yyyy")))
        Line("Niedrigster Monat", show(d.kind, lo.value), lo.month.atDay(1).format(de("MMMM yyyy")))
    }
}

/** Die letzten zwölf Monate, daneben blass derselbe Monat ein Jahr davor. */
@Composable
private fun Months(d: Figures) {
    val c = LocalPalette.current; val by = d.months.associateBy { it.month }
    val end = YearMonth.now(); val list = (11L downTo 0L).map { end.minusMonths(it) }
    var picked by remember(d.kind) { mutableStateOf<Int?>(null) }
    val tm = rememberTextMeasurer(); val style = TextStyle(color = c.ink2, fontSize = 11.sp); val col = c.of(d.kind)
    val hasOld = list.any { by[it.minusYears(1)] != null }
    CardBox {
        CardTitle("Letzte 12 Monate")
        val i = picked
        if (i == null) Text("Tippe einen Monat an", color = c.ink2, fontSize = 13.sp)
        else {
            val m = by[list[i]]; val o = by[list[i].minusYears(1)]
            Text("${list[i].atDay(1).format(de("MMMM yyyy"))}: ${m?.let { show(d.kind, it.value) + (it.cost?.let { e -> ", ${euro(e)}" } ?: "") } ?: "keine Daten"}", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            if (o != null) Text("Im Vorjahr ${show(d.kind, o.value)}", color = c.ink2, fontSize = 13.sp)
        }
        val top = list.maxOf { maxOf(by[it]?.value ?: 0.0, by[it.minusYears(1)]?.value ?: 0.0) }.coerceAtLeast(1e-9)
        Canvas(Modifier.fillMaxWidth().height(158.dp).semantics { contentDescription = "Diagramm letzte 12 Monate" }.pointerInput(d.kind) {
            detectTapGestures { o -> val n = (o.x / (size.width / 12f)).toInt().coerceIn(0, 11); picked = n.takeIf { it != picked } }
        }) {
            val h = 140.dp.toPx(); val slot = size.width / 12; val gap = 2.dp.toPx(); val bw = (slot - 3 * gap) / if (hasOld) 2 else 1
            fun bar(x: Float, v: Double, alpha: Float) { val bh = (v / top * h).toFloat().coerceAtLeast(2f); drawRoundRect(col, Offset(x, h - bh), Size(bw, bh), CornerRadius(3.dp.toPx()), alpha = alpha) }
            list.forEachIndexed { n, ym ->
                val f = if (picked == null || picked == n) 1f else .4f; val x = n * slot + gap
                if (hasOld) by[ym.minusYears(1)]?.let { bar(x, it.value, .35f * f) }
                by[ym]?.let { bar(if (hasOld) x + bw + gap / 2 else x, it.value, f) }
                val l = tm.measure(ym.atDay(1).format(de("MMM")).take(1), style); drawText(l, topLeft = Offset(n * slot + (slot - l.size.width) / 2, h + 3.dp.toPx()))
            }
            drawLine(c.line, Offset(0f, h), Offset(size.width, h), 1.dp.toPx())
        }
        if (hasOld) Text("Kräftig: diese 12 Monate. Blass: ein Jahr davor.", color = c.ink2, fontSize = 13.sp)
    }
}

/** Je Jahr eine Zeile, je Monat ein Feld. Verglichen wird der Verbrauch am Tag, damit der Februar nicht bevorzugt ist. */
@Composable
private fun Years(d: Figures) {
    val c = LocalPalette.current; val by = d.months.associateBy { it.month }; val col = c.of(d.kind)
    val years = d.months.map { it.month.year }.distinct().sortedDescending(); val top = d.months.maxOf { it.value / it.days }.coerceAtLeast(1e-9)
    var picked by remember(d.kind) { mutableStateOf<YearMonth?>(null) }
    CardBox {
        CardTitle("Jahre im Vergleich")
        Text(picked?.let { p -> "${p.atDay(1).format(de("MMMM yyyy"))}: ${show(d.kind, by.getValue(p).run { value / days })} am Tag" } ?: "Je kräftiger ein Feld, desto mehr Verbrauch am Tag. Tippe eins an.", color = c.ink2, fontSize = 13.sp)
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(Modifier.padding(start = 44.dp), Arrangement.spacedBy(3.dp)) { (1..12).forEach { Text(YearMonth.of(2000, it).atDay(1).format(de("MMM")).take(1), Modifier.weight(1f), color = c.ink2, fontSize = 11.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center) } }
            years.forEach { y ->
                Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("$y", Modifier.width(41.dp), fontSize = 13.sp)
                    (1..12).forEach { m ->
                        val ym = YearMonth.of(y, m); val v = by[ym]
                        val name = if (v == null) "" else "${ym.atDay(1).format(de("MMMM yyyy"))}, ${show(d.kind, v.value / v.days)} am Tag"
                        Box(Modifier.weight(1f).height(32.dp).clip(RoundedCornerShape(5.dp)).background(if (v == null) c.track.copy(alpha = .5f) else col.copy(alpha = (.12f + .88f * (v.value / v.days / top)).toFloat()))
                            .then(if (v == null) Modifier else Modifier.clickable { picked = ym }.semantics { contentDescription = name }))
                    }
                }
            }
        }
        years.forEach { y ->
            val l = d.months.filter { it.month.year == y }; val n = l.sumOf { it.days }; val costs = l.mapNotNull { it.cost }
            HorizontalDivider(color = c.line)
            Line("$y", show(d.kind, l.sumOf { it.value }) + if (costs.size == l.size) " · ${euro(costs.sum())}" else "", if (n < java.time.Year.of(y).length()) "Werte für $n Tage" else null)
        }
    }
}

@Composable
private fun Comparison(d: Figures, onOpen: (Route) -> Unit) {
    val c = LocalPalette.current; val h = d.home
    CardBox {
        CardTitle("Einordnung")
        if (d.year == null) { Text("Dafür braucht die App Werte aus fast einem ganzen Jahr.", color = c.ink2, fontSize = 14.sp); return@CardBox }
        if (h.people > 0) Line("Je Person im Jahr", show(d.kind, d.year / h.people))
        if (h.area > 0 && d.kind == Kind.HEIZUNG) Line("Je Quadratmeter im Jahr", show(d.kind, d.year / h.area))
        val typical = Typical.year(d.kind, h)
        if (typical != null) {
            val pc = ((d.year / typical - 1) * 100).roundToInt()
            Line("Üblich für deinen Haushalt", "ca. ${num(typical, 0)} ${d.kind.unit}", if (abs(pc) < 5) "Du liegst mit ${show(d.kind, d.year)} etwa gleichauf." else "Du liegst mit ${show(d.kind, d.year)} rund ${abs(pc)} % ${if (pc > 0) "darüber" else "darunter"}.")
            Text(if (d.kind == Kind.STROM) "Richtwert nach dem Stromspiegel von co2online, ohne elektrisches Warmwasser." else "Richtwert: 122 Liter je Person und Tag (BDEW, 2024).", color = c.ink2, fontSize = 13.sp)
        }
        if (h.people <= 0 || (d.kind == Kind.HEIZUNG && h.area <= 0)) {
            Text("Mit Personen und Wohnfläche kann die App deinen Verbrauch einordnen.", color = c.ink2, fontSize = 14.sp)
            OutlinedButton({ onOpen(Route.HAUSHALT) }, Modifier.fillMaxWidth().height(48.dp)) { Text("Haushalt eintragen") }
        }
    }
}
