package de.onemultimedia.oneenergie

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/** Konto in „Nebenkosten“: anmelden, auslesen, abmelden. [problem] ist die Meldung vom letzten Abgleich. */
@Composable
fun AccountCard(problem: String?, onLogin: () -> Unit, onDelete: () -> Unit, onFound: (Found) -> Unit) {
    val ctx = LocalContext.current; val c = LocalPalette.current; val scope = rememberCoroutineScope(); val link = LocalUriHandler.current
    val state = loaded { Settings(it).run { Triple(account != null, accountMail, accountCredits) } } ?: return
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
    val (on, mail, credits) = state
    CardBox {
        if (!on) {
            Text("Abrechnung auslesen lassen", fontWeight = FontWeight.Bold, fontSize = 18.sp)
            Text("Mit einem Konto liest Zählerheld deine Abrechnung aus PDF oder Foto. Die erste ist gratis. Außerdem siehst du deine Abrechnungen auch auf der Webseite.", color = c.ink2, fontSize = 14.sp)
            problem?.let { Text(it, color = c.error, fontSize = 14.sp) }
            OutlinedButton(onLogin, Modifier.fillMaxWidth().height(48.dp)) { Text("Anmelden oder Konto anlegen") }
            return@CardBox
        }
        Text("Abrechnung auslesen", fontWeight = FontWeight.Bold, fontSize = 18.sp)
        if (busy) Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp)) { CircularProgressIndicator(); Text("Abrechnung wird gelesen …") }
        else if (credits > 0) {
            Text("Wähle das PDF oder Fotos aller Seiten. Die Datei bleibt auf dem Handy, nur der erkannte Text wird kurz ausgewertet und nicht gespeichert.", color = c.ink2, fontSize = 14.sp)
            OutlinedButton({ pick.launch(arrayOf("application/pdf", "image/*")) }, Modifier.fillMaxWidth().height(48.dp)) { Text("PDF oder Fotos wählen") }
            Text(if (credits == 1) "Noch 1 Auslesung frei" else "Noch $credits Auslesungen frei", color = c.ink2, fontSize = 13.sp)
        } else {
            Text("Deine Auslesungen sind aufgebraucht. Von Hand eintragen bleibt kostenlos.", color = c.ink2, fontSize = 14.sp)
            // Google Play erlaubt keinen Verweis auf einen Kauf außerhalb des Play Store.
            if (!BuildConfig.PLAY) OutlinedButton({ link.openUri(Account.PAGE) }, Modifier.fillMaxWidth().height(48.dp)) { Text("Weitere auf der Webseite kaufen") }
        }
        error?.let { Text(it, color = c.error, fontSize = 14.sp) }
        problem?.let { Text(it, color = c.error, fontSize = 14.sp) }
        Text("Angemeldet als $mail", color = c.ink2, fontSize = 13.sp)
        Row { TextButton({ scope.launch { Account.logout(ctx) } }, enabled = !busy) { Text("Abmelden") }; TextButton(onDelete, enabled = !busy) { Text("Konto löschen", color = c.error) } }
    }
}

@Composable
fun LoginPage(onClose: () -> Unit) {
    val ctx = LocalContext.current; val c = LocalPalette.current; val scope = rememberCoroutineScope(); val link = LocalUriHandler.current
    var mail by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    FormPage("Zählerheld-Konto", onClose, form = {
        Text("Nach dem Anmelden werden deine Nebenkostenabrechnungen mit dem Konto abgeglichen. Zählerstände und Verbrauch bleiben auf dem Handy.", color = c.ink2, fontSize = 14.sp)
        OutlinedTextField(mail, { mail = it }, Modifier.fillMaxWidth(), label = { Text("E-Mail") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email))
        OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth(), label = { Text("Passwort") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
        error?.let { Text(it, color = c.error, fontSize = 14.sp) }
    }) {
        Button({
            busy = true; error = null
            scope.launch {
                try { Account.login(ctx, mail.trim(), password); onClose() } catch (e: ProviderException) { error = e.message } catch (e: Account.Refused) { error = e.message }
                busy = false
            }
        }, Modifier.fillMaxWidth().height(48.dp), enabled = !busy && mail.isNotBlank() && password.isNotEmpty()) { Text(if (busy) "Einen Moment …" else "Anmelden") }
        OutlinedButton({ link.openUri(Account.PAGE + "#zhk-neu") }, Modifier.fillMaxWidth().height(48.dp)) { Text("Neues Konto anlegen") }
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
        Text(done ?: "Alle Abrechnungen und offenen Auslesungen im Konto werden endgültig gelöscht. Was auf diesem Handy steht, bleibt hier.")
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
