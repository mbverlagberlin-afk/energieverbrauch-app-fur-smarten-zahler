package de.onemultimedia.oneenergie

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.launch

/** Steht dort, wo eine Funktion zu Zählerheld Plus gehört. Kommt jemand vom Bezahlen zurück, fragt die Karte das Konto neu ab und verschwindet dann von selbst. */
@Composable
fun PlusCard(title: String, text: String, onAccount: (() -> Unit)? = null) {
    val ctx = LocalContext.current; val c = LocalPalette.current; val link = LocalUriHandler.current; val scope = rememberCoroutineScope()
    val on = loaded { Settings(it).account != null } ?: return
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(owner, on) {
        // Beim Anhängen wird der laufende Zustand einmal nachgemeldet, das ist noch keine Rückkehr.
        var back = false
        val o = androidx.lifecycle.LifecycleEventObserver { _, e -> if (on && back && e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) scope.launch { Account.sync(ctx) } }
        owner.lifecycle.addObserver(o); back = true; onDispose { owner.lifecycle.removeObserver(o) }
    }
    CardBox {
        Text("Zählerheld Plus", color = c.ink2, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        Text(title, fontWeight = FontWeight.Bold, fontSize = 18.sp)
        Text(text, color = c.ink2, fontSize = 14.sp)
        // Google Play erlaubt keinen Verweis auf den Kauf außerhalb des Stores.
        if (!BuildConfig.PLAY) Button({ link.openUri(Account.PLUS) }, Modifier.fillMaxWidth().height(48.dp)) { Text("Plus und Preise ansehen") }
        if (!on && onAccount != null) OutlinedButton(onAccount, Modifier.fillMaxWidth().height(48.dp)) { Text("Zum Konto") }
        Text(if (on) "Plus gilt für das Konto, mit dem du hier angemeldet bist." else "Plus gehört zu deinem Konto. Melde dich unter „Mehr“ und „Konto“ an, dann wird es hier freigeschaltet.", color = c.ink2, fontSize = 13.sp)
    }
}

/** Auslesen in „Nebenkosten“. [problem] ist die Meldung vom letzten Abgleich. */
@Composable
fun ReadCard(problem: String?, onAccount: () -> Unit, onFound: (Found) -> Unit) {
    val ctx = LocalContext.current; val c = LocalPalette.current; val scope = rememberCoroutineScope()
    val (on, credits, plus) = loaded { Settings(it).run { Triple(account != null, accountCredits, plus) } } ?: return
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { files: List<Uri> ->
        if (files.isNotEmpty()) scope.launch {
            busy = true; error = null
            try { onFound(Account.read(ctx, files)) } catch (e: ProviderException) { error = e.message } catch (e: Account.Refused) { error = e.message }
            catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { error = "Das Dokument konnte nicht gelesen werden. Bitte trage die Werte von Hand ein." }
            busy = false
        }
    }
    if (!plus && !(on && credits > 0)) {
        PlusCard("Abrechnung auslesen lassen", "Zählerheld liest deine Abrechnung aus PDF oder Foto. Von Hand eintragen ist kostenlos.", onAccount)
        problem?.let { Text(it, color = c.error, fontSize = 14.sp) }
        return
    }
    CardBox {
        Text("Abrechnung auslesen lassen", fontWeight = FontWeight.Bold, fontSize = 18.sp)
        if (busy) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) { CircularProgressIndicator(); Text("Abrechnung wird gelesen …") }
        else if (credits > 0) {
            Text("Wähle das PDF oder Fotos aller Seiten. Die Datei bleibt auf dem Handy, nur der erkannte Text wird kurz ausgewertet und nicht gespeichert.", color = c.ink2, fontSize = 14.sp)
            OutlinedButton({ pick.launch(arrayOf("application/pdf", "image/*")) }, Modifier.fillMaxWidth().height(48.dp)) { Text("PDF oder Fotos wählen") }
            Text(creditText(credits), color = c.ink2, fontSize = 13.sp)
        } else {
            Text("Mehr Auslesungen sind in diesen zwölf Monaten nicht möglich. Von Hand eintragen geht weiter.", color = c.ink2, fontSize = 14.sp)
        }
        error?.let { Text(it, color = c.error, fontSize = 14.sp) }
        problem?.let { Text(it, color = c.error, fontSize = 14.sp) }
    }
}

private fun creditText(n: Int) = if (n == 1) "Noch 1 Auslesung frei" else "Noch $n Auslesungen frei"

/** Werbebanner aus dem Werbebereich der Webseite: eigene und die von Firmen mit Werbe-Abo. Es läuft so, wie es dort angelegt ist, siehe [AdView]. */
@Composable
fun AdBanner() {
    val c = LocalPalette.current; val link = LocalUriHandler.current
    // Neu fragen, wenn sich Anmeldung oder Zählerheld Plus ändern.
    val ctx = LocalContext.current; val state = loaded { x -> Settings(x).run { (account != null) to accountPlus } } ?: return
    val offer by produceState<Account.Banner?>(null, state) {
        value = Account.offer(ctx)
        val a = generateSequence(ctx) { (it as? android.content.ContextWrapper)?.baseContext }.filterIsInstance<android.app.Activity>().firstOrNull()
        if (a != null) Account.takeWindow()?.let { AdView.window(a, it, link::openUri, Account::count) }
    }
    val ad = offer ?: return
    var height by remember(ad.page) { mutableStateOf(0) }
    LaunchedEffect(ad.ad, height > 0) { if (height > 0) Account.seen(ad.ad) }
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp)) {
        if (height > 0) Text(ad.label, color = c.ink2, fontSize = 12.sp)
        key(ad.page) {
            AndroidView({ x -> AdView.web(x, ad.page, { link.openUri(ad.url) }, { height = it }) ?: android.view.View(x) },
                Modifier.fillMaxWidth().height(maxOf(1, height).dp).semantics { contentDescription = ad.title }, onRelease = { (it as? android.webkit.WebView)?.destroy() })
        }
    }
}

/** Konto unter „Mehr“: ohne Anmeldung gleich mit Formular, sonst Guthaben, Abrechnungen und Abmelden. */
@Composable
fun AccountScreen(onBills: () -> Unit) {
    val ctx = LocalContext.current; val c = LocalPalette.current; val scope = rememberCoroutineScope(); val link = LocalUriHandler.current
    val state = loaded { x -> Settings(x).run { Triple(account != null, accountMail, accountCredits) } to Db.get(x).bills().size }
    var problem by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf(false) }
    val on = state?.first?.first
    LaunchedEffect(on) { if (on == true) problem = Account.sync(ctx) }
    if (deleting) { DeleteAccountPage { deleting = false }; return }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(12.dp)) {
        Title("Konto")
        val (who, count) = state ?: return@Column
        val (_, mail, credits) = who
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.hero).padding(20.dp), Arrangement.spacedBy(6.dp)) {
            val soft = LocalPalette.current.soft
            if (on == true) {
                Text("Angemeldet als", color = soft, fontSize = 14.sp)
                Text(mail.orEmpty(), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                if (credits > 0) Text(creditText(credits), color = soft, fontSize = 14.sp)
                Settings(ctx).run { if (plus) Text("Zählerheld Plus bis $accountPlus", color = Color.White, fontSize = 14.sp) }
            } else {
                Text("Dein Zählerheld-Konto", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Text("Mit dem Konto siehst du deine Nebenkostenabrechnungen auch auf der Webseite. Für Zählerheld Plus brauchst du es auch.", color = soft)
            }
        }
        if (on != true) { AccountForm(); problem?.let { Text(it, color = c.error, fontSize = 14.sp) }; Spacer(Modifier.height(12.dp)); return@Column }
        problem?.let { Text(it, color = c.error, fontSize = 14.sp) }
        CardBox {
            Text("Deine Abrechnungen", fontWeight = FontWeight.Bold, fontSize = 18.sp)
            Text(when (count) { 0 -> "Noch keine Abrechnung gespeichert."; 1 -> "1 Abrechnung ist mit dem Konto abgeglichen."; else -> "$count Abrechnungen sind mit dem Konto abgeglichen." }.let { if (problem == null || count == 0) it else "Der Abgleich hat gerade nicht geklappt." }, color = c.ink2, fontSize = 14.sp)
            Button(onBills, Modifier.fillMaxWidth().height(48.dp)) { Text(if (count == 0) "Abrechnung hinzufügen" else "Abrechnungen ansehen") }
            OutlinedButton({ link.openUri(Account.PAGE) }, Modifier.fillMaxWidth().height(48.dp)) { Text("Konto auf der Webseite öffnen") }
        }
        DevicesCard()
        AdBanner()
        CardBox {
            Row { TextButton({ scope.launch { Account.logout(ctx) } }) { Text("Abmelden") }; TextButton({ deleting = true }) { Text("Konto löschen", color = c.error) } }
        }
        Spacer(Modifier.height(12.dp))
    }
}

/** Zählerdaten auf mehreren Geräten. Aus, bis es jemand einschaltet. */
@Composable
private fun DevicesCard() {
    val ctx = LocalContext.current; val c = LocalPalette.current; val scope = rememberCoroutineScope()
    val (on, plus) = loaded { Settings(it).run { devices to plus } } ?: return
    // Wer schon abgleicht, behält die Karte, um die Daten im Konto löschen zu können.
    if (!plus) PlusCard("Zähler auf allen Geräten", "Handy und Tablet zeigen dieselben Zähler, Ablesungen, Wohnungen und Verträge. Zu Plus gehören auch der Vergleich mit dem Vorjahr, das Auslesen der Nebenkosten und die App ohne Werbung.")
    if (!plus && !on) return
    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    var bad by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf(false) }
    fun run(text: String, block: suspend () -> String?) { scope.launch { busy = true; note = null; val e = try { block() } catch (x: ProviderException) { x.message } catch (x: Account.Refused) { x.message }; bad = e != null; note = e ?: text; busy = false } }
    CardBox {
        Text("Zähler auf allen Geräten", fontWeight = FontWeight.Bold, fontSize = 18.sp)
        Toggle("Zählerdaten abgleichen", on) { v ->
            if (!busy) { if (v) run("Alles ist auf dem neuesten Stand.") { Account.enableDevices(ctx) } else { Settings(ctx).devices = false; note = null } }
        }
        Text("Handy und Tablet zeigen dann dieselben Zähler, Ablesungen, Tageswerte, Räume, Wohnungen, Verträge und Preise. Dafür liegen sie in deinem Konto auf unserer Webseite. Zugangsdaten zu deinen Anbietern bleiben auf diesem Gerät.", color = c.ink2, fontSize = 14.sp)
        if (busy) Text("Wird abgeglichen …", color = c.ink2, fontSize = 14.sp)
        note?.let { Text(it, color = if (bad) c.error else c.ink2, fontSize = 14.sp) }
        if (on) TextButton({ asking = true }, enabled = !busy) { Text("Zählerdaten im Konto löschen", color = c.error) }
    }
    if (asking) androidx.compose.material3.AlertDialog({ asking = false }, text = { Text("Zählerdaten aus dem Konto löschen? Auf deinen Geräten bleibt alles, der Abgleich wird überall ausgeschaltet.") },
        confirmButton = { TextButton({ asking = false; run("Die Zählerdaten im Konto sind gelöscht.") { Account.clearDevices(ctx); null } }) { Text("Löschen", color = c.error) } }, dismissButton = { TextButton({ asking = false }) { Text("Abbrechen") } })
}

@Composable
private fun AccountForm() {
    val ctx = LocalContext.current; val c = LocalPalette.current; val scope = rememberCoroutineScope(); val link = LocalUriHandler.current
    var new by rememberSaveable { mutableStateOf(true) }
    var mail by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var agreed by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    CardBox {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            listOf(true to "Neues Konto", false to "Anmelden").forEachIndexed { i, (v, t) -> SegmentedButton(new == v, { new = v; error = null }, SegmentedButtonDefaults.itemShape(i, 2), icon = {}) { Text(t) } }
        }
        OutlinedTextField(mail, { mail = it }, Modifier.fillMaxWidth(), label = { Text("E-Mail") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email))
        OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth(), label = { Text("Passwort") }, supportingText = if (new) { { Text("Mindestens 10 Zeichen") } } else null, singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
        if (new) Row(Modifier.fillMaxWidth().toggleable(agreed, role = Role.Checkbox, onValueChange = { agreed = it }).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(agreed, null); Text("Ich habe die Datenschutzerklärung gelesen.", Modifier.padding(start = 12.dp), fontSize = 14.sp)
        }
        error?.let { Text(it, color = c.error, fontSize = 14.sp) }
        Button({
            busy = true; error = null
            scope.launch {
                try { if (new) Account.register(ctx, mail.trim(), password) else Account.login(ctx, mail.trim(), password) } catch (e: ProviderException) { error = e.message } catch (e: Account.Refused) { error = e.message }
                busy = false; Db.changed()
            }
        }, Modifier.fillMaxWidth().height(48.dp), enabled = !busy && mail.isNotBlank() && if (new) password.length >= 10 && agreed else password.isNotEmpty()) { Text(if (busy) "Einen Moment …" else if (new) "Konto anlegen" else "Jetzt anmelden") }
        Row {
            TextButton({ link.openUri(Account.PRIVACY) }) { Text("Datenschutz") }
            if (!new) TextButton({ link.openUri(Account.PAGE + "#zhk-login") }) { Text("Passwort vergessen?") }
        }
    }
}

@Composable
fun DeleteAccountPage(onClose: () -> Unit) {
    val ctx = LocalContext.current; val c = LocalPalette.current; val scope = rememberCoroutineScope()
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var done by remember { mutableStateOf<String?>(null) }
    FormPage("Konto löschen", onClose, form = {
        Text(done ?: "Alle Abrechnungen, Zählerdaten und offenen Auslesungen im Konto werden endgültig gelöscht. Was auf diesem Handy steht, bleibt hier.")
        if (done == null) OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth(), label = { Text("Passwort") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
        error?.let { Text(it, color = c.error, fontSize = 14.sp) }
    }) {
        if (done != null) Button(onClose, Modifier.fillMaxWidth().height(48.dp)) { Text("Fertig") }
        else Button({
            busy = true; error = null
            scope.launch {
                try { done = if (Account.delete(ctx, password)) "Dein Konto ist gelöscht." else "Deine Zählerheld-Daten sind gelöscht. Dein Kundenkonto auf der Webseite bleibt bestehen, weil Einkäufe oder andere Bereiche daran hängen." }
                catch (e: ProviderException) { error = e.message } catch (e: Account.Refused) { error = e.message }
                busy = false
            }
        }, Modifier.fillMaxWidth().height(48.dp), enabled = !busy && password.isNotEmpty()) { Text("Endgültig löschen") }
    }
}
