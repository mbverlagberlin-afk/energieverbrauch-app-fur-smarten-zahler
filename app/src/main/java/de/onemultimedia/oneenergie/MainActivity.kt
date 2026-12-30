package de.onemultimedia.oneenergie

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val dark = isDark()
            // Uhr und Akku oben bleiben auch lesbar, wenn die App anders eingestellt ist als das Handy.
            androidx.compose.runtime.LaunchedEffect(dark) {
                val style = androidx.activity.SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT) { dark }
                enableEdgeToEdge(style, style)
            }
            AppTheme(dark) { Root() }
        }
        lifecycleScope.launch { repeatOnLifecycle(Lifecycle.State.STARTED) { while (true) { delay(15_000); Sync.live(this@MainActivity) } } }
    }

    override fun onStart() {
        super.onStart()
        Db.changed()
        Sync.now(this)
        Updater.search(this, manual = false)
    }

    override fun onStop() {
        super.onStop()
        Sync.refreshWidgets(this)
    }
}

@Composable
fun Root() {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var detail by rememberSaveable { mutableStateOf<Kind?>(null) }
    var period by rememberSaveable { mutableStateOf(Period.TAG) }
    // null heißt „heute“, damit die App nach Mitternacht nicht beim alten Tag stehen bleibt.
    var day by rememberSaveable { mutableStateOf<String?>(null) }
    val version by Db.version.collectAsState()
    val anchor = remember(day, version) { day?.let(LocalDate::parse) ?: LocalDate.now() }
    var stats by rememberSaveable { mutableStateOf(false) }
    // Woher die Seite „Wohnung“ geöffnet wurde, dorthin führt „Zurück“.
    var from by rememberSaveable { mutableIntStateOf(2) }
    fun place() { from = tab; tab = 5 }
    BackHandler(tab != 0 || detail != null || stats) { if (tab != 0) tab = 0 else if (detail != null) detail = null else stats = false }
    Scaffold(bottomBar = {
        NavigationBar {
            listOf(Triple(0, "Übersicht", R.drawable.i_bar_chart), Triple(1, "Ablesen", R.drawable.i_speed), Triple(3, "Nebenkosten", R.drawable.i_receipt), Triple(4, "Konto", R.drawable.i_person), Triple(2, "Mehr", R.drawable.i_settings)).forEach { (i, t, icon) ->
                NavigationBarItem(tab == i, { if (tab == i) { detail = null; stats = false }; tab = i }, { Icon(painterResource(icon), null) }, label = { Text(t, fontSize = 11.sp, letterSpacing = 0.sp, maxLines = 1, softWrap = false, overflow = androidx.compose.ui.text.style.TextOverflow.Visible) })
            }
        }
    }) { pad ->
        Box(Modifier.padding(pad)) {
            when (tab) {
                0 -> UsageScreen(detail, period, anchor, { detail = it }, { period = it }, { d -> day = d.toString().takeIf { d != LocalDate.now() } }, stats, { stats = it }, ::place, { tab = it })
                1 -> ReadingScreen()
                3 -> BillsScreen { tab = 4 }
                4 -> AccountScreen { tab = 3 }
                5 -> PlaceScreen { tab = from }
                else -> SettingsScreen(::place)
            }
        }
    }
}
