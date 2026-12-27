package de.onemultimedia.oneenergie

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val Level.word get() = when (this) { Level.GUT -> "günstig"; Level.MITTEL -> "normal"; Level.SCHLECHT -> "teuer" }

val Level.usage get() = when (this) { Level.GUT -> "Im grünen Bereich"; Level.MITTEL -> "Etwas zu viel"; Level.SCHLECHT -> "Zu viel verbraucht" }

/** Zählerstand mit drei Nachkommastellen, damit man ihn laufen sieht. */
@Composable
fun StandLines(stands: List<Stand>) {
    val c = LocalPalette.current
    stands.forEach { s ->
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if (stands.size > 1) "Zählerstand ${s.name}" else "Zählerstand", color = c.ink2, fontSize = 13.sp)
                Text("${num(s.value, 3)} ${s.unit}", fontWeight = FontWeight.SemiBold)
            }
            Text(s.time, color = c.ink2, fontSize = 13.sp)
        }
    }
}

private val heroInk = Color(0xFFFFFFFF)
private val heroInk2 = Color(0xFFA9C4BD)
private val heroLine = Color(0x26FFFFFF)

@Composable
private fun Stat(name: String, value: String, note: String?, modifier: Modifier) = Column(modifier) {
    Text(name, color = heroInk2, fontSize = 13.sp)
    Text(value, color = heroInk, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
    note?.let { Text(it, color = heroInk2, fontSize = 13.sp) }
}

/** Kopfkarte der Übersicht: was jetzt gerade am Stromzähler passiert. */
@Composable
fun NowCard(n: Now, onSettings: () -> Unit) {
    val c = LocalPalette.current
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.hero).padding(20.dp), Arrangement.spacedBy(14.dp)) {
        n.wattText?.let { w ->
            Column {
                Text("Verbrauch jetzt", color = heroInk2, fontSize = 14.sp)
                Row(Modifier.fillMaxWidth()) {
                    Text(w, Modifier.alignByBaseline().weight(1f), color = heroInk, fontSize = if (n.watt == null) 24.sp else 44.sp, fontWeight = FontWeight.Bold)
                    n.perHour?.let { Text("${cent(it)} pro Stunde", Modifier.alignByBaseline(), color = heroInk2, fontSize = 14.sp) }
                }
                n.wattSpan?.let { Text(it, color = heroInk2, fontSize = 13.sp) }
                if (n.watt == null) Text("Dein Zähler meldet seine Leistung nicht und zählt zu grob, um sie auszurechnen.", color = heroInk2, fontSize = 13.sp)
            }
        }
        Row(Modifier.clip(RoundedCornerShape(12.dp)).background(heroLine).fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(12.dp).clip(CircleShape).background(n.level?.let(DarkPalette::of) ?: heroInk2))
            Column(Modifier.padding(start = 12.dp)) {
                Text(n.title, color = heroInk, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                n.reason?.let { Text(it, color = heroInk2, fontSize = 13.sp) }
            }
        }
        if (n.used != null || n.price != null) Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            if (n.used != null && n.usual != null) Stat("Heute bis ${n.until} Uhr", "${num(n.used)} kWh", "üblich ${num(n.usual)} kWh", Modifier.weight(1f))
            n.price?.let { Stat(if (n.dynamic) "Dein Strompreis jetzt" else "Börsenpreis jetzt", "${cent(it)}/kWh", n.priceLevel?.word, Modifier.weight(1f)) }
        }
        n.tip?.let { Text(it, color = heroInk, fontSize = 14.sp) }
        n.error?.let { Text(it, color = Color(0xFFFFB4AB), fontSize = 14.sp) }
        if (n.price != null && !n.dynamic) Text(
            "Reiner Börsenpreis · Dynamischen Tarif eintragen", Modifier.clickable(onClick = onSettings), color = heroInk2, fontSize = 13.sp
        )
        if (n.stands.isNotEmpty() || n.noStand != null) Box(Modifier.fillMaxWidth().height(1.dp).background(heroLine))
        n.stands.forEach { s ->
            Column {
                Text(if (n.stands.size > 1) "Zählerstand ${s.name}" else "Zählerstand", color = heroInk2, fontSize = 13.sp)
                Row(Modifier.fillMaxWidth()) {
                    Text("${num(s.value, 3)} ${s.unit}", Modifier.alignByBaseline().weight(1f), color = heroInk, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                    Text(s.time, Modifier.alignByBaseline(), color = heroInk2, fontSize = 13.sp)
                }
            }
        }
        n.noStand?.let { Text(it, color = heroInk2, fontSize = 13.sp) }
    }
}
