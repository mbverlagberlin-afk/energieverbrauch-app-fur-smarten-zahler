package de.onemultimedia.oneenergie

import android.content.Context
import android.net.Uri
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
fun SettingsScreen() {
    val ctx = LocalContext.current; val c = LocalPalette.current; val scope = rememberCoroutineScope()
    val data = loaded { Db.get(it).connections() to Db.get(it).meters() }
    var connecting by remember { mutableStateOf<Pair<Provider, Long?>?>(null) }
    var deleting by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) scope.launch { message = withContext(Dispatchers.IO) { exportCsv(ctx, uri) } }
    }
    connecting?.let { (p, id) -> ConnectPage(p, id) { connecting = null }; return }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(12.dp)) {
        Title("Einstellungen")
        val (connections, meters) = data ?: return@Column
        val s = Settings(ctx)
        CardBox {
            Text("Smarte Zähler", fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
            connections.forEach { con ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(con.provider.title, fontWeight = FontWeight.SemiBold)
                        meters.filter { it.connectionId == con.id }.forEach { Text("${it.kind.title}: ${it.name}", color = c.ink2, fontSize = 14.sp) }
                        val err = s.error(con.id); val last = s.lastSync(con.id)
                        if (err != null) Text(err, color = c.error, fontSize = 14.sp)
                        if (last > 0) Text("Zuletzt abgeholt: ${Instant.ofEpochSecond(last).atZone(zone).format(de("d. MMM, HH:mm"))} Uhr", color = c.ink2, fontSize = 14.sp)
                        if (err != null) TextButton({ connecting = con.provider to con.id }) { Text("Neu anmelden") }
                    }
                    IconButton({ deleting = "${con.provider.title} trennen? Die abgeholten Verbrauchsdaten werden vom Handy gelöscht." to { Db.get(ctx).deleteConnection(con.id) } }) {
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
        Prices(s)
        if (meters.any { it.kind == Kind.STROM }) Exchange(s)
        val manual = meters.filter { it.manual }
        if (manual.isNotEmpty()) CardBox {
            Text("Von Hand abgelesene Zähler", fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
            manual.forEach { m ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(painterResource(m.kind.icon), null, Modifier.size(20.dp), tint = c.of(m.kind))
                    Text("${m.name} (${m.unit})", Modifier.padding(start = 12.dp).weight(1f))
                    IconButton({ deleting = "„${m.name}“ mit allen Ablesungen löschen?" to { Db.get(ctx).deleteMeter(m.id) } }) { Icon(painterResource(R.drawable.i_delete), "Zähler löschen", tint = c.ink2) }
                }
            }
        }
        if (meters.isNotEmpty()) OutlinedButton({ export.launch("Zaehlerheld-${LocalDate.now()}.csv") }, Modifier.fillMaxWidth()) {
            Icon(painterResource(R.drawable.i_download), null, Modifier.size(20.dp)); Text(" Tageswerte als Tabelle speichern (CSV)")
        }
        message?.let { Text(it, color = c.ink2) }
        UpdateCard()
        Text("Deine Daten bleiben auf dem Handy und in deiner Android-Sicherung. Zugangsdaten werden verschlüsselt gespeichert und nur an den jeweiligen Anbieter geschickt.", color = c.ink2, fontSize = 13.sp)
        Spacer(Modifier.height(12.dp))
    }
    deleting?.let { (q, action) ->
        AlertDialog({ deleting = null }, text = { Text(q) },
            confirmButton = { TextButton({ scope.launch(Dispatchers.IO) { action(); Sync.refreshWidgets(ctx) }; deleting = null }) { Text("Löschen", color = c.error) } },
            dismissButton = { TextButton({ deleting = null }) { Text("Abbrechen") } })
    }
}

@Composable
private fun Prices(s: Settings) {
    val ctx = LocalContext.current
    // Strom und Heizung werden in Cent eingegeben, Wasser in Euro.
    fun scale(k: Kind) = if (k == Kind.WASSER) 1.0 else 100.0
    fun text(v: Double) = if (v > 0) plain(v) else ""
    val fields = remember { mutableStateMapOf<Kind, Pair<String, String>>().apply { Kind.entries.forEach { k -> s.price(k).let { put(k, text(it.perUnit * scale(k)) to text(it.basePerMonth)) } } } }
    var saved by remember { mutableStateOf(false) }
    CardBox {
        Text("Deine Preise", fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
        Kind.entries.forEach { k ->
            val (a, b) = fields.getValue(k)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumberField(a, { fields[k] = it to b; saved = false }, k.title, if (k == Kind.WASSER) "€/m³" else "ct/kWh", Modifier.weight(1f))
                NumberField(b, { fields[k] = a to it; saved = false }, "Grundpreis", "€/Monat", Modifier.weight(1f))
            }
        }
        val ok = fields.values.all { (a, b) -> listOf(a, b).all { it.isBlank() || parseNumber(it) != null } }
        Button({
            fields.forEach { (k, v) -> s.setPrice(k, Price((parseNumber(v.first) ?: 0.0) / scale(k), parseNumber(v.second) ?: 0.0)) }
            saved = true; Sync.refreshWidgets(ctx)
        }, enabled = ok) { Text(if (saved) "Gespeichert" else "Preise speichern") }
    }
}

@Composable
private fun Exchange(s: Settings) {
    val ctx = LocalContext.current; val c = LocalPalette.current
    var show by remember { mutableStateOf(s.boerse) }
    var dynamic by remember { mutableStateOf(s.dynamicSince != null) }
    var extra by remember { mutableStateOf(if (s.surcharge > 0) plain(s.surcharge * 100) else "") }
    var saved by remember { mutableStateOf(false) }
    CardBox {
        Text("Börsenstrompreis", fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
        Toggle("Börsenpreis anzeigen", show) { show = it; s.boerse = it; if (it) Sync.now(ctx) else Sync.refreshWidgets(ctx) }
        if (show) {
            Toggle("Ich habe einen dynamischen Tarif", dynamic) { dynamic = it; saved = false; if (!it) { s.setDynamic(false, s.surcharge); Sync.refreshWidgets(ctx) } }
            if (!dynamic) Text("Mit einem festen Tarif ändert der Börsenpreis deine Rechnung nicht. Er zeigt dann nur, wann Strom gerade günstig oder teuer ist.", color = c.ink2, fontSize = 14.sp)
            if (dynamic) {
                Text("Trag ein, was zum Börsenpreis dazukommt: Netz, Abgaben und Anbieter, mit Mehrwertsteuer. Das steht in deinem Vertrag. Die Mehrwertsteuer auf den Börsenpreis rechnet die App selbst dazu.", color = c.ink2, fontSize = 14.sp)
                NumberField(extra, { extra = it; saved = false }, "Aufschlag", "ct/kWh", Modifier.fillMaxWidth())
                Button({ s.setDynamic(true, (parseNumber(extra) ?: 0.0) / 100); saved = true; Sync.refreshWidgets(ctx) }, enabled = parseNumber(extra) != null) { Text(if (saved) "Gespeichert" else "Tarif speichern") }
                s.dynamicSince?.let { Text("Kosten rechnet die App ab ${it.format(de("d. MMMM yyyy"))} mit dem Börsenpreis, davor mit deinem festen Preis.", color = c.ink2, fontSize = 13.sp) }
            }
            Text("Preise für Deutschland. Daten: Bundesnetzagentur | SMARD.de (CC BY 4.0), abgerufen über Energy-Charts, ersatzweise aWATTar.", color = c.ink2, fontSize = 13.sp)
        }
    }
}

@Composable
private fun Toggle(text: String, on: Boolean, set: (Boolean) -> Unit) =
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
        Text(if (u != null) "Version ${u.version} ist da" else "Zählerheld ${BuildConfig.VERSION_NAME}", fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
        status?.let { Text(it, color = c.ink2, fontSize = 14.sp) }
        if (u != null) Button({ Updater.start(ctx, u) }, enabled = !busy) { Text("Aktualisieren") }
        else OutlinedButton({ Updater.search(ctx, manual = true) }, enabled = !busy) { Text("Nach Updates suchen") }
        val link = androidx.compose.ui.platform.LocalUriHandler.current
        androidx.compose.material3.TextButton({ link.openUri("https://oneberlinmedia.de/app-store/zaehlerheld-datenschutz-2/") }) { Text("Datenschutz") }
    }
}
