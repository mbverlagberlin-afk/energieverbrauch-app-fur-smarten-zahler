package de.onemultimedia.oneenergie

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

@Composable
fun MoreScreen(onOpen: (Route) -> Unit) {
    val c = LocalPalette.current
    val d = loaded { x -> val s = Settings(x); val cons = Db.get(x).connections(); Triple(if (cons.isEmpty()) "Inexogy, Tibber, Powerfox oder Home Assistant" else cons.joinToString(", ") { it.provider.title }, s, if (s.account != null) s.accountMail else "Nicht angemeldet") }
    Page("Mehr") {
        val (smart, s, account) = d ?: return@Page
        CardBox {
            MenuRow(R.drawable.i_link, "Smarte Zähler", smart) { onOpen(Route.SMART) }
            MenuRow(R.drawable.i_notifications, "Ablese-Erinnerung", s.remind.title) { onOpen(Route.ERINNERUNG) }
            MenuRow(R.drawable.i_save, "Daten sichern", "Sicherung und Tabelle") { onOpen(Route.DATEN) }
        }
        CardBox {
            MenuRow(R.drawable.i_person, "Konto", account) { onOpen(Route.KONTO) }
            MenuRow(R.drawable.i_palette, "Aussehen", "${s.mode.title}, ${s.colors.title}") { onOpen(Route.AUSSEHEN) }
        }
        CardBox {
            MenuRow(R.drawable.i_lightbulb, "Tipps zum Sparen", null) { onOpen(Route.TIPPS) }
            MenuRow(R.drawable.i_help, "Hilfe", "Antworten auf häufige Fragen") { onOpen(Route.HILFE) }
        }
        UpdateCard()
        Text("Deine Daten bleiben auf dem Handy und in deiner Android-Sicherung. Nur mit einem Zählerheld-Konto werden deine Nebenkostenabrechnungen mit unserer Webseite abgeglichen, und deine Zählerdaten nur, wenn du das dort einschaltest.", color = c.ink2, fontSize = 13.sp)
    }
}

@Composable
private fun <T> Choice(all: List<T>, now: T, title: (T) -> String, set: (T) -> Unit) = all.forEach { v ->
    Row(Modifier.fillMaxWidth().selectable(v == now, role = Role.RadioButton) { set(v) }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) { RadioButton(v == now, null); Text(title(v), Modifier.padding(start = 12.dp)) }
}

/** Hell oder dunkel und die Farben für Strom, Heizung und Wasser. Gilt sofort, auch für die Widgets. */
@Composable
fun LookScreen() {
    val ctx = LocalContext.current; val version by Db.version.collectAsState(); val s = remember(version) { Settings(ctx) }
    val c = LocalPalette.current; val dark = isDark()
    Page("Aussehen") { CardBox {
        androidx.compose.material3.SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            Mode.entries.forEachIndexed { i, m ->
                SegmentedButton(s.mode == m, { s.mode = m; Sync.refreshWidgets(ctx) }, androidx.compose.material3.SegmentedButtonDefaults.itemShape(i, Mode.entries.size), Modifier.weight(if (m == Mode.HANDY) 1.7f else 1f), icon = {}) { Text(m.title, maxLines = 1) }
            }
        }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
            Colors.entries.forEach { o ->
                val p = o.palette(dark); val on = s.colors == o; val shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp)
                Column(Modifier.weight(1f).clip(shape).border(if (on) 2.dp else 1.dp, if (on) c.ink else c.line, shape)
                    .selectable(on, role = Role.RadioButton) { s.colors = o; Sync.refreshWidgets(ctx) }.padding(vertical = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
                    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) { listOf(p.hero, p.strom, p.heizung, p.wasser).forEach { Box(Modifier.size(11.dp, 24.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(3.dp)).background(it)) } }
                    Text(o.title, fontSize = 13.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal)
                }
            }
        }
    }
        Text("Gilt auch für die Widgets.", color = c.ink2, fontSize = 13.sp)
    }
}

@Composable
fun RemindScreen() {
    val ctx = LocalContext.current; val c = LocalPalette.current
    val now = loaded { Settings(it).remind to Db.get(it).meters().any { m -> m.manual && !m.old } } ?: return
    var allowed by remember { mutableStateOf(Reminder.allowed(ctx)) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = Reminder.allowed(ctx) }
    Page("Ablese-Erinnerung") {
        CardBox {
            Choice(Remind.entries, now.first, Remind::title) {
                Settings(ctx).remind = it; Reminder.schedule(ctx)
                if (it != Remind.AUS && !allowed && android.os.Build.VERSION.SDK_INT >= 33) ask.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        if (now.first != Remind.AUS && !allowed) Text("Benachrichtigungen sind für Zählerheld ausgeschaltet. Erlaube sie in den Android-Einstellungen unter „Apps“.", color = c.error, fontSize = 14.sp)
        if (!now.second) Text("Du hast gerade keinen Zähler, der von Hand abgelesen wird.", color = c.ink2, fontSize = 14.sp)
        Text("Hast du schon abgelesen, bleibt die Erinnerung aus. Sonst kommt sie tagsüber, höchstens einmal in der Woche.", color = c.ink2, fontSize = 13.sp)
    }
}

@Composable
fun DataScreen() {
    val ctx = LocalContext.current; val c = LocalPalette.current; val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var file by remember { mutableStateOf<android.net.Uri?>(null) }
    fun work(block: () -> String) { busy = true; scope.launch { message = withContext(Dispatchers.IO) { block() }; busy = false } }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) work {
            try { (ctx.contentResolver.openOutputStream(uri, "wt") ?: throw java.io.IOException()).bufferedWriter().use { it.write(Backup.export(ctx)) }; "Sicherung gespeichert." }
            catch (e: java.io.IOException) { "Die Sicherung konnte nicht gespeichert werden." }
        }
    }
    val table = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri -> if (uri != null) work { exportCsv(ctx, uri) } }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { file = it }
    Page("Daten sichern") {
        CardBox {
            CardTitle("Sicherung")
            Text("Enthält Wohnungen, Verträge, Zähler, Ablesungen, Verbrauch, Räume, Aktivitäten, Tarife und Nebenkosten. Passwörter und Zugangstoken sind nicht dabei, smarte Zähler verbindest du auf einem neuen Handy neu.", color = c.ink2, fontSize = 14.sp)
            Button({ save.launch("Zaehlerheld-Sicherung-${LocalDate.now()}.json") }, Modifier.fillMaxWidth().height(48.dp), enabled = !busy) { Text("Sicherung speichern") }
            OutlinedButton({ pick.launch(arrayOf("application/json", "application/octet-stream", "text/plain")) }, Modifier.fillMaxWidth().height(48.dp), enabled = !busy) { Text("Sicherung einspielen") }
        }
        CardBox {
            CardTitle("Tabelle")
            Text("Tageswerte aller Zähler zum Öffnen in Excel oder LibreOffice.", color = c.ink2, fontSize = 14.sp)
            OutlinedButton({ table.launch("Zaehlerheld-${LocalDate.now()}.csv") }, Modifier.fillMaxWidth().height(48.dp), enabled = !busy) { Text("Als CSV speichern") }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        message?.let { Text(it) }
    }
    file?.let { uri ->
        AlertDialog({ file = null }, title = { Text("Sicherung einspielen?") }, text = { Text("Wohnungen, Verträge, Zähler, Ablesungen, Räume, Aktivitäten und Tarife auf diesem Handy werden durch die Sicherung ersetzt. Nebenkostenabrechnungen werden ergänzt." + if (Settings(ctx).devices) " Der Abgleich mit deinen anderen Geräten ist danach ausgeschaltet." else "") },
            confirmButton = { TextButton({
                file = null
                work {
                    try {
                        val t = (ctx.contentResolver.openInputStream(uri) ?: throw java.io.IOException()).bufferedReader().use { it.readText() }
                        Backup.import(ctx, t); Sync.now(ctx); "Sicherung eingespielt."
                    } catch (e: Backup.Invalid) { e.message!! } catch (e: java.io.IOException) { "Die Datei konnte nicht gelesen werden." }
                }
            }) { Text("Ersetzen", color = c.error) } }, dismissButton = { TextButton({ file = null }) { Text("Abbrechen") } })
    }
}

@Composable
private fun Fold(title: String, text: String) {
    val c = LocalPalette.current; var open by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clickable { open = !open }.padding(vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) { Text(title, Modifier.weight(1f), fontWeight = FontWeight.SemiBold); Text(if (open) "−" else "+", color = c.ink2, fontSize = 20.sp) }
        if (open) Text(text, Modifier.padding(top = 6.dp), color = c.ink2, fontSize = 15.sp)
    }
}

@Composable
private fun Folds(groups: List<Pair<String, List<Pair<String, String>>>>) = groups.forEach { (g, l) -> CardBox { CardTitle(g); Column { l.forEachIndexed { i, (t, x) -> if (i > 0) HorizontalDivider(color = LocalPalette.current.line); Fold(t, x) } } } }

@Composable
fun TipScreen() = Page("Tipps zum Sparen") {
    Folds(listOf(
        "Strom" to listOf(
            "Dauerläufer finden" to "Schau in der Übersicht auf einen Tag und dort auf die Nachtstunden. Was da läuft, läuft immer. 50 Watt weniger sind im Jahr rund 440 kWh.",
            "Waschen mit 30 oder 40 Grad" to "Der meiste Strom geht beim Waschen ins Aufheizen. Miss zwei Wäschen als Aktivität und vergleiche.",
            "Eco-Programm nutzen" to "Es läuft länger, braucht aber weniger Strom und Wasser, weil es weniger stark aufheizt.",
            "Mit dynamischem Tarif verschieben" to "Die Karte „Jetzt“ zeigt die günstigsten Stunden. Lohnend sind Auto, Trockner und Spülmaschine. Lass Geräte mit Wasser oder Hitze nicht unbeaufsichtigt laufen."
        ),
        "Heizung" to listOf(
            "Ein Grad weniger" to "Als Faustregel spart ein Grad weniger Raumtemperatur rund sechs Prozent Heizenergie. Zu kalt sollte es nicht werden, sonst droht Schimmel.",
            "Stoßlüften statt kippen" to "Mehrmals am Tag wenige Minuten weit öffnen und das Ventil dabei zudrehen. Gekippte Fenster kühlen die Wände aus.",
            "Heizkörper frei lassen" to "Vorhänge und Möbel davor halten die Wärme fest. Gluckert es, sollte entlüftet werden."
        ),
        "Wasser" to listOf(
            "Läuft etwas heimlich?" to "Lies abends und morgens ab, ohne dazwischen Wasser zu nutzen. Hat sich der Stand geändert, tropft irgendwo etwas, oft der Spülkasten.",
            "Kürzer duschen" to "Miss einmal Duschen als Aktivität. Ein Sparduschkopf senkt Wasser und Energie, weil weniger erwärmt werden muss."
        ),
        "Nebenkosten für Mieter" to listOf(
            "Frist für die Abrechnung" to "Der Vermieter muss spätestens zwölf Monate nach Ende des Abrechnungszeitraums abrechnen. Danach kann er in der Regel nichts mehr nachfordern (§ 556 Absatz 3 BGB).",
            "Fehler melden" to "Einwände musst du dem Vermieter spätestens zwölf Monate nach Erhalt der Abrechnung mitteilen (§ 556 Absatz 3 BGB).",
            "Belege ansehen" to "Du darfst die Rechnungen hinter der Abrechnung einsehen. Der Vermieter kann sie dir auch elektronisch geben (§ 556 Absatz 4 BGB)."
        )
    ))
    Text("Die Hinweise sind allgemein und ersetzen keine Rechtsberatung.", color = LocalPalette.current.ink2, fontSize = 13.sp)
}

@Composable
fun HelpScreen() = Page("Hilfe") {
    Folds(listOf(
        "Zähler" to listOf(
            "Mein Zähler wurde getauscht" to "Trage zuerst den letzten Stand des alten Zählers ein. Tippe dann auf den Stift, schalte „Zähler ist ausgebaut“ ein und lege einen neuen Zähler mit seinem Anfangsstand an. Alte Werte bleiben in der Statistik.",
            "Wie lösche ich einen Zähler?" to "Unter „Zähler“ den Zähler antippen, dann den Stift und „Zähler löschen“. Smarte Zähler verschwinden, wenn du unter „Mehr“ den Anbieter trennst.",
            "Warum rechnet die App Gas in kWh um?" to "Gas wird in Kubikmetern gezählt, aber in Kilowattstunden abgerechnet. Der Faktor ist Brennwert mal Zustandszahl und steht auf deiner Rechnung. Du kannst ihn beim Zähler ändern.",
            "Warum sehe ich mal Liter und mal Kubikmeter?" to "Unter einem Kubikmeter zeigt die App Liter. 230 Liter sagen mehr als 0,23 m³."
        ),
        "Kosten und Prognose" to listOf(
            "Mein Preis hat sich geändert" to "Trägst du unter „Zuhause“ einen eigenen Preis neu ein, gilt er auch für vergangene Tage. Tarife aus der Liste kennen ihre Preisänderungen selbst.",
            "Wie entsteht die Prognose?" to "Für den laufenden Monat zählt, was gemessen ist, der Rest kommt aus deinem Schnitt der letzten Wochen. Für zwölf Monate nimmt die App das letzte Jahr, sonst die letzten zwei Monate.",
            "Woher kommt der Vergleich mit anderen?" to "Strom: Stromspiegel von co2online. Wasser: durchschnittlich 122 Liter je Person und Tag laut BDEW. Beides sind Richtwerte."
        ),
        "Daten" to listOf(
            "Handy und Tablet" to "Melde dich auf beiden mit demselben Konto an und schalte unter „Mehr“ und „Konto“ den Abgleich der Zählerdaten ein. Aktivitäten und Stundenwerte bleiben auf dem Gerät.",
            "Neues Handy" to "Speichere unter „Mehr“ eine Sicherung und spiele sie auf dem neuen Handy ein. Danach verbindest du deine smarten Zähler neu, sie finden zu ihren alten Werten zurück.",
            "Die Erinnerung kommt nicht" to "Prüfe, ob Benachrichtigungen für Zählerheld erlaubt sind. Hast du vor Kurzem abgelesen, bleibt sie absichtlich aus."
        )
    ))
}
