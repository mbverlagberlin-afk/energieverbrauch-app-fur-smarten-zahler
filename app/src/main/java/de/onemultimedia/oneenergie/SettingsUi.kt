package de.onemultimedia.oneenergie

import android.content.Context
import android.net.Uri
import androidx.compose.material3.SegmentedButton
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate

@Composable
fun SettingsScreen(onPlace: () -> Unit) {
    val ctx = LocalContext.current; val c = LocalPalette.current; val scope = rememberCoroutineScope()
    val data = loaded { x -> Db.get(x).let { Triple(it.connections(), it.meters(), it.places()) } }
    var meter by remember { mutableStateOf<Meter?>(null) }
    meter?.let { m -> MeterForm(m, data?.third.orEmpty()) { meter = null }; return }
    var connecting by remember { mutableStateOf<Pair<Provider, Long?>?>(null) }
    var deleting by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) scope.launch { message = withContext(Dispatchers.IO) { exportCsv(ctx, uri) } }
    }
    var picking by remember { mutableStateOf<Kind?>(null) }
    picking?.let { k -> TariffPage(k) { picking = null }; return }
    connecting?.let { (p, id) -> ConnectPage(p, id) { connecting = null }; return }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(12.dp)) {
        Title("Einstellungen")
        val (connections, meters, places) = data ?: return@Column
        val s = Settings(ctx)
        fun where(m: Meter) = if (places.size > 1) places.firstOrNull { it.uid == m.place }?.let { ", ${it.name}" }.orEmpty() else ""
        CardBox {
            Row(Modifier.fillMaxWidth().clickable(onClick = onPlace), verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.i_home), null, tint = c.ink)
                Column(Modifier.padding(horizontal = 12.dp).weight(1f)) {
                    Text("Wohnung und Verträge", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Text(if (places.size > 1) places.joinToString(", ") { it.name } else "Wohnfläche, Bundesland, Kosten im Monat und Kündigungstermine", color = c.ink2, fontSize = 14.sp)
                }
                Icon(painterResource(R.drawable.i_chevron_right), null, tint = c.ink2)
            }
        }
        CardBox {
            Text("Smarte Zähler", fontWeight = FontWeight.Bold, fontSize = 18.sp)
            connections.forEach { con ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(con.provider.title, fontWeight = FontWeight.SemiBold)
                        meters.filter { it.connectionId == con.id }.forEach { m ->
                            Row(Modifier.fillMaxWidth().clickable { meter = m }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("${m.type.title}: ${m.name}${where(m)}", Modifier.weight(1f), color = c.ink2, fontSize = 14.sp); Icon(painterResource(R.drawable.i_edit), "Zähler bearbeiten", Modifier.size(18.dp), tint = c.ink2)
                            }
                        }
                        val err = s.error(con.id); val last = s.lastSync(con.id)
                        if (err != null) Text(err, color = c.error, fontSize = 14.sp)
                        if (last > 0) Text("Zuletzt abgeholt: ${Instant.ofEpochSecond(last).atZone(zone).format(de("d. MMM, HH:mm"))} Uhr", color = c.ink2, fontSize = 14.sp)
                        if (err != null) TextButton({ connecting = con.provider to con.id }) { Text("Neu anmelden") }
                    }
                    IconButton({ deleting = "${con.provider.title} trennen? Die abgeholten Verbrauchsdaten werden vom Handy gelöscht${if (s.devices) " und auch auf deinen anderen Geräten" else ""}." to { Db.get(ctx).deleteConnection(con.id) } }) {
                        Icon(painterResource(R.drawable.i_delete), "Verbindung trennen", tint = c.ink2)
                    }
                }
            }
            Text("Anbieter verbinden", color = c.ink2, fontSize = 14.sp)
            Provider.entries.filter { it != Provider.MANUELL }.forEach { p ->
                Row(Modifier.fillMaxWidth().clickable { connecting = p to null }.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(painterResource(R.drawable.i_link), null, Modifier.size(20.dp), tint = c.ink2)
                    Column(Modifier.padding(start = 12.dp).weight(1f)) {
                        Text(p.title)
                        if (p == Provider.HOMEASSISTANT) Text("Auch für Shelly, Tasmota-Lesekopf und viele andere", color = c.ink2, fontSize = 13.sp)
                    }
                    Icon(painterResource(R.drawable.i_chevron_right), null, tint = c.ink2)
                }
            }
        }
        TariffCard(s) { picking = it }
        if (meters.any { it.kind == Kind.STROM && it.type.counts }) Exchange(s)
        LookCard(s)
        val manual = meters.filter { it.manual }
        if (manual.isNotEmpty()) CardBox {
            Text("Von Hand abgelesene Zähler", fontWeight = FontWeight.Bold, fontSize = 18.sp)
            manual.forEach { m ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TypeTile(m.type)
                    Column(Modifier.padding(start = 12.dp).weight(1f)) { Text(m.name); Text("${m.type.title} in ${m.unit}${where(m)}", color = c.ink2, fontSize = 13.sp) }
                    IconButton({ meter = m }) { Icon(painterResource(R.drawable.i_edit), "Zähler bearbeiten", tint = c.ink2) }
                    IconButton({ deleting = "„${m.name}“ mit allen Ablesungen löschen?" to { Db.get(ctx).deleteMeter(m.id) } }) { Icon(painterResource(R.drawable.i_delete), "Zähler löschen", tint = c.ink2) }
                }
            }
        }
        val shared = meters.filter { it.shared }
        if (shared.isNotEmpty()) CardBox {
            Text("Von deinen anderen Geräten", fontWeight = FontWeight.Bold, fontSize = 18.sp)
            shared.forEach { m ->
                Row(verticalAlignment = Alignment.CenterVertically) { TypeTile(m.type); Column(Modifier.padding(start = 12.dp).weight(1f)) { Text(m.name); Text("${m.type.title}${where(m)}", color = c.ink2, fontSize = 13.sp) } }
            }
            Text("Diese Zähler sind auf einem anderen Gerät verbunden, ihre Tageswerte kommen über dein Konto. Verbindest du denselben Anbieter auch hier, siehst du zusätzlich Stundenwerte.", color = c.ink2, fontSize = 13.sp)
        }
        if (meters.isNotEmpty()) OutlinedButton({ export.launch("Zaehlerheld-${LocalDate.now()}.csv") }, Modifier.fillMaxWidth()) {
            Icon(painterResource(R.drawable.i_download), null, Modifier.size(20.dp)); Text(" Tageswerte als Tabelle speichern (CSV)")
        }
        message?.let { Text(it, color = c.ink2) }
        UpdateCard()
        Text("Deine Daten bleiben auf dem Handy und in deiner Android-Sicherung. Nur mit einem Zählerheld-Konto werden deine Nebenkostenabrechnungen mit unserer Webseite abgeglichen, und deine Zählerdaten nur, wenn du das dort einschaltest. Zugangsdaten werden verschlüsselt gespeichert und nur an den jeweiligen Anbieter geschickt.", color = c.ink2, fontSize = 13.sp)
        Spacer(Modifier.height(12.dp))
    }
    deleting?.let { (q, action) ->
        AlertDialog({ deleting = null }, text = { Text(q) },
            confirmButton = { TextButton({ scope.launch(Dispatchers.IO) { action(); Sync.refreshWidgets(ctx) }; deleting = null }) { Text("Löschen", color = c.error) } },
            dismissButton = { TextButton({ deleting = null }) { Text("Abbrechen") } })
    }
}

/** Hell oder dunkel und die Farben für Strom, Heizung und Wasser. Gilt sofort, auch für die Widgets. */
@Composable
private fun LookCard(s: Settings) {
    val ctx = LocalContext.current; val c = LocalPalette.current; val dark = isDark()
    CardBox {
        Text("Aussehen", fontWeight = FontWeight.Bold, fontSize = 18.sp)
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
}

@Composable
private fun Exchange(s: Settings) {
    val ctx = LocalContext.current; val c = LocalPalette.current
    val dynamic = s.dynamicSince
    var show by remember { mutableStateOf(s.boerse) }
    CardBox {
        Text("Börsenstrompreis", fontWeight = FontWeight.Bold, fontSize = 18.sp)
        // Ein dynamischer Tarif lässt sich ohne Börsenpreis nicht berechnen.
        if (dynamic == null) Toggle("Börsenpreis anzeigen", show) { show = it; s.boerse = it; if (it) Sync.now(ctx) else Sync.refreshWidgets(ctx) }
        Text(if (dynamic != null) "Kosten rechnet die App ab ${dynamic.format(de("d. MMMM yyyy"))} mit dem Börsenpreis, davor mit deinem festen Preis."
            else "Mit einem festen Tarif ändert der Börsenpreis deine Rechnung nicht. Er zeigt dann nur, wann Strom gerade günstig oder teuer ist.", color = c.ink2, fontSize = 14.sp)
        Text("Preise für Deutschland. Daten: Bundesnetzagentur | SMARD.de (CC BY 4.0), abgerufen über Energy-Charts, ersatzweise aWATTar.", color = c.ink2, fontSize = 13.sp)
    }
}

@Composable
internal fun Toggle(text: String, on: Boolean, set: (Boolean) -> Unit) =
    Row(Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = set), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f)); Switch(on, null)
    }

@Composable
private fun ConnectPage(p: Provider, existing: Long?, onClose: () -> Unit) {
    val ctx = LocalContext.current; val c = LocalPalette.current; val scope = rememberCoroutineScope()
    var url by remember { mutableStateOf("http://homeassistant.local:8123") }
    var user by remember { mutableStateOf("") }
    var secret by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var found by remember { mutableStateOf<List<RemoteMeter>?>(null) }
    val picked = remember { mutableStateMapOf<String, Kind>() }
    val login = p == Provider.INEXOGY || p == Provider.POWERFOX
    fun json() = JSONObject().apply {
        if (login) { put("user", user.trim()); put("password", secret) } else put("token", secret.trim())
        if (p == Provider.HOMEASSISTANT) put("url", url.trim())
    }
    fun save(list: Map<String, Kind>) = scope.launch {
        withContext(Dispatchers.IO) {
            val db = Db.get(ctx); val sealed = Vault.seal(json().toString()); val label = p.title
            if (existing != null) db.updateSecret(existing, label, sealed)
            else {
                val id = db.addConnection(p, label, sealed)
                found.orEmpty().filter { it.id in list }.forEach { m ->
                    val k = list.getValue(m.id)
                    db.addMeter(k, m.name, m.unit, if (k == Kind.HEIZUNG && m.unit == "m³") 10.0 else 1.0, id, m.id)
                }
            }
        }
        Sync.now(ctx); onClose()
    }
    FormPage(p.title, onClose, form = {
            val list = found
            if (list == null) {
                Text(when (p) {
                    Provider.INEXOGY -> "Melde dich mit denselben Daten an wie im Inexogy-Portal."
                    Provider.POWERFOX -> "Melde dich mit deinem Powerfox-Konto an."
                    Provider.TIBBER -> "Erstelle unter developer.tibber.com einen Zugangstoken und füge ihn hier ein."
                    else -> "Erstelle in Home Assistant in deinem Profil unter Sicherheit einen langlebigen Zugangstoken."
                }, color = c.ink2, fontSize = 14.sp)
                if (p == Provider.HOMEASSISTANT) {
                    OutlinedTextField(url, { url = it }, Modifier.fillMaxWidth(), label = { Text("Adresse") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                    if (url.trim().startsWith("http://")) Text("Ohne https nur im eigenen Heimnetz verwenden.", color = c.ink2, fontSize = 13.sp)
                }
                if (login) OutlinedTextField(user, { user = it }, Modifier.fillMaxWidth(), label = { Text("E-Mail") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email))
                OutlinedTextField(secret, { secret = it }, Modifier.fillMaxWidth(), label = { Text(if (login) "Passwort" else "Zugangstoken") }, singleLine = true,
                    visualTransformation = if (login) PasswordVisualTransformation() else VisualTransformation.None, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
            } else {
                Text(if (list.any { it.kind == null }) "Wähle die Zähler aus und sag, was sie messen." else "Diese Zähler wurden gefunden:", color = c.ink2, fontSize = 14.sp)
                list.forEach { m ->
                    Text(m.name, fontWeight = FontWeight.SemiBold)
                    Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) {
                        val kinds = m.kind?.let { listOf(it) } ?: if (m.unit == "m³") listOf(Kind.WASSER, Kind.HEIZUNG) else listOf(Kind.STROM, Kind.HEIZUNG)
                        kinds.forEach { k ->
                            FilterChip(picked[m.id] == k, { if (picked[m.id] == k) picked.remove(m.id) else picked[m.id] = k }, { Text(if (k == Kind.HEIZUNG && m.unit == "m³") "Gasheizung" else k.title) })
                        }
                    }
                }
            }
            error?.let { Text(it, color = c.error, fontSize = 14.sp) }
    }) {
        if (found == null) Button({
            busy = true; error = null
            scope.launch {
                try {
                    val l = withContext(Dispatchers.IO) { sourceFor(p, json()).meters() }
                    if (existing != null) save(emptyMap())
                    else if (l.isEmpty()) error = "In diesem Konto wurde kein passender Zähler gefunden."
                    else { l.forEach { m -> m.kind?.let { picked[m.id] = it } }; found = l }
                } catch (e: ProviderException) { error = e.message } finally { busy = false }
            }
        }, enabled = !busy && secret.isNotBlank() && (!login || user.isNotBlank())) { Text(if (busy) "Verbinde …" else "Verbinden") }
        else Button({ busy = true; save(picked.toMap()) }, enabled = picked.isNotEmpty() && !busy) { Text("Übernehmen") }
    }
}

private fun exportCsv(ctx: Context, uri: Uri): String = try {
    val db = Db.get(ctx); val meters = db.meters(); val today = LocalDate.now()
    val per = meters.map { db.days(it, LocalDate.of(2000, 1, 1), today) }
    val out = ctx.contentResolver.openOutputStream(uri, "wt") ?: throw java.io.IOException()
    out.bufferedWriter().use { w ->
        // BOM, damit Excel die Umlaute richtig anzeigt.
        w.write("\uFEFFDatum;" + meters.joinToString(";") { "\"${it.name.replace("\"", "\"\"")} (${it.kind.unit})\"" } + "\r\n")
        per.flatMap { it.keys }.toSortedSet().forEach { d ->
            w.write("$d;" + per.joinToString(";") { m -> m[d]?.let { num(it, 3).replace(".", "") } ?: "" } + "\r\n")
        }
    }
    "Tabelle gespeichert."
} catch (e: java.io.IOException) { "Die Tabelle konnte nicht gespeichert werden." }

/** Auf der Übersicht nur sichtbar, wenn es eine neue Version gibt; in den Einstellungen immer. */
@Composable
fun UpdateCard() {
    val ctx = LocalContext.current; val c = LocalPalette.current
    val update by Updater.available.collectAsState()
    val status by Updater.status.collectAsState()
    val busy by Updater.busy.collectAsState()
    CardBox {
        val u = update
        Text(if (u != null) "Version ${u.version} ist da" else "Zählerheld ${BuildConfig.VERSION_NAME}", fontWeight = FontWeight.Bold, fontSize = 18.sp)
        status?.let { Text(it, color = c.ink2, fontSize = 14.sp) }
        if (u != null) Button({ Updater.start(ctx, u) }, enabled = !busy) { Text("Aktualisieren") }
        else OutlinedButton({ Updater.search(ctx, manual = true) }, enabled = !busy) { Text("Nach Updates suchen") }
        val link = androidx.compose.ui.platform.LocalUriHandler.current
        androidx.compose.material3.TextButton({ link.openUri("https://oneberlinmedia.de/app-store/zaehlerheld-datenschutz-2/") }) { Text("Datenschutz") }
    }
}
