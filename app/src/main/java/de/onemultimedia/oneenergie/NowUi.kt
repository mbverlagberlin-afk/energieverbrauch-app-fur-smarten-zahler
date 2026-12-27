package de.onemultimedia.oneenergie

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val Level.word get() = when (this) { Level.GUT -> "günstig"; Level.MITTEL -> "normal"; Level.SCHLECHT -> "teuer" }

val Level.usage get() = when (this) { Level.GUT -> "Im grünen Bereich"; Level.MITTEL -> "Etwas zu viel"; Level.SCHLECHT -> "Zu viel verbraucht" }

@Composable
private fun Line(name: String, value: String, note: String? = null) {
    val c = LocalPalette.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(name, Modifier.weight(1f), color = c.ink2, fontSize = 14.sp)
        Text(value, fontWeight = FontWeight.SemiBold)
        note?.let { Text(" · $it", color = c.ink2, fontSize = 14.sp) }
    }
}

/** Zählerstand mit drei Nachkommastellen, damit man ihn laufen sieht. */
@Composable
fun StandLines(stands: List<Stand>, big: Boolean = false) {
    val c = LocalPalette.current
    stands.forEach { s ->
        Column(Modifier.fillMaxWidth()) {
            Text(if (stands.size > 1) "Zählerstand ${s.name}" else "Zählerstand", color = c.ink2, fontSize = 14.sp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${num(s.value, 3)} ${s.unit}", Modifier.weight(1f), fontWeight = FontWeight.Bold, fontSize = if (big) 26.sp else 16.sp)
                Text(s.time, color = c.ink2, fontSize = 13.sp)
            }
        }
    }
}

@Composable
fun NowCard(n: Now, onSettings: () -> Unit) {
    val c = LocalPalette.current
    CardBox {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(28.dp).clip(CircleShape).background(n.level?.let(c::of) ?: c.track))
            Column(Modifier.padding(start = 12.dp)) {
                Text(n.title, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                n.reason?.let { Text(it, color = c.ink2, fontSize = 14.sp) }
            }
        }
        StandLines(n.stands, big = true)
        n.noStand?.let { Text(it, color = c.ink2, fontSize = 14.sp) }
        if (n.used != null && n.usual != null) Line("Heute bis ${n.until} Uhr", "${num(n.used)} kWh", "üblich ${num(n.usual)}")
        n.wattText?.let { Line("Verbrauch jetzt", it, n.perHour?.let { e -> "${cent(e)} pro Stunde" }) }
        if (n.wattText != null && n.watt == null) Text("Dein Zähler meldet seine Leistung nicht und zählt zu grob, um sie auszurechnen.", color = c.ink2, fontSize = 13.sp)
        n.price?.let { Line(if (n.dynamic) "Dein Strompreis jetzt" else "Börsenpreis jetzt", "${cent(it)}/kWh", n.priceLevel?.word) }
        if (n.today.size > 1) PriceChart(n.today)
        n.tip?.let { Text(it, fontSize = 14.sp) }
        n.error?.let { Text(it, color = c.error, fontSize = 14.sp) }
        if (n.price != null && !n.dynamic) Text(
            "Ohne Steuern und Netzkosten. Dynamischen Tarif eintragen",
            Modifier.clickable(onClick = onSettings).padding(vertical = 4.dp), color = c.ink2, fontSize = 13.sp
        )
    }
}

@Composable
private fun PriceChart(hours: List<PriceHour>) {
    val c = LocalPalette.current
    var selected by remember(hours.size) { mutableStateOf<Int?>(null) }
    val tm = rememberTextMeasurer(); val style = TextStyle(color = c.ink2, fontSize = 11.sp)
    val b = selected?.let { hours.getOrNull(it) }
    Text(b?.let { "${it.hour}–${it.hour + 1} Uhr: ${cent(it.eur)}/kWh, ${it.level.word}" } ?: "Preise heute · Balken antippen", color = if (b == null) c.ink2 else c.ink, fontSize = 13.sp)
    Canvas(
        Modifier.fillMaxWidth().height(84.dp)
            .semantics { contentDescription = "Strompreise heute je Stunde" }
            .pointerInput(hours.size) { detectTapGestures { o -> val i = (o.x / (size.width / hours.size.toFloat())).toInt(); selected = i.takeIf { it in hours.indices && it != selected } } }
    ) {
        val h = size.height - 18.dp.toPx(); val slot = size.width / hours.size; val bw = slot - 2.dp.toPx()
        // Preise unter null zeigen nach unten.
        val top = maxOf(hours.maxOf { it.eur }, 0.0); val low = minOf(hours.minOf { it.eur }, 0.0); val span = (top - low).coerceAtLeast(1e-6)
        val zero = (top / span * h).toFloat()
        hours.forEachIndexed { i, p ->
            val y = ((top - p.eur) / span * h).toFloat(); val x = i * slot + 1.dp.toPx()
            val t = minOf(y, zero); val bh = maxOf(kotlin.math.abs(y - zero), 2.dp.toPx())
            val on = if (selected != null) selected == i else p.current
            drawRect(c.of(p.level), Offset(x, t), Size(bw, bh), alpha = if (on) 1f else .45f)
            if (p.current) drawRect(c.ink, Offset(x, h + 2.dp.toPx()), Size(bw, 2.dp.toPx()))
            if (p.hour % 6 == 0) drawText(tm.measure("${p.hour}", style), topLeft = Offset(x, h + 4.dp.toPx()))
        }
    }
}
