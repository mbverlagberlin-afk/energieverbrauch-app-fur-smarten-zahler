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

/** Alle Seiten der App. [parent] ist die Seite, zu der „Zurück“ führt. */
enum class Route(val parent: Route?) {
    START(null), ZAEHLER(null), STATISTIK(null), ZUHAUSE(null), MEHR(null),
    TARIFE(ZUHAUSE), NEBENKOSTEN(ZUHAUSE), WOHNUNG(ZUHAUSE), AKTIVITAETEN(ZUHAUSE), RAEUME(ZUHAUSE),
    SMART(MEHR), ERINNERUNG(MEHR), DATEN(MEHR), KONTO(MEHR), AUSSEHEN(MEHR), TIPPS(MEHR), HILFE(MEHR);
    val tab: Route get() = parent ?: this
}

/** Auf Unterseiten zeigt [Title] damit einen Pfeil zurück. */
val LocalBack = androidx.compose.runtime.staticCompositionLocalOf<(() -> Unit)?> { null }

@Composable
fun Root() {
    var route by rememberSaveable { mutableStateOf(Route.START) }
    // Ein Tipp auf den offenen Reiter baut ihn neu auf und führt so von jeder Unterseite zurück.
    var fresh by rememberSaveable { mutableIntStateOf(0) }
    var detail by rememberSaveable { mutableStateOf<Kind?>(null) }
    var period by rememberSaveable { mutableStateOf(Period.TAG) }
    // null heißt „heute“, damit die App nach Mitternacht nicht beim alten Tag stehen bleibt.
    var day by rememberSaveable { mutableStateOf<String?>(null) }
    val version by Db.version.collectAsState()
    val anchor = remember(day, version) { day?.let(LocalDate::parse) ?: LocalDate.now() }
    // Woher eine Unterseite geöffnet wurde, wenn nicht aus ihrem eigenen Reiter. Dorthin führt „Zurück“.
    var from by rememberSaveable { mutableStateOf<Route?>(null) }
    val go = { r: Route -> from = route.takeIf { it.tab != r.tab && r.parent != null }; route = r }
    val back = { if (route != Route.START) { route = from ?: route.parent ?: Route.START; from = null } else detail = null }
    BackHandler(route != Route.START || detail != null, back)
    Scaffold(bottomBar = {
        NavigationBar {
            listOf(Triple(Route.START, "Übersicht", R.drawable.i_dashboard), Triple(Route.ZAEHLER, "Zähler", R.drawable.i_speed), Triple(Route.STATISTIK, "Statistik", R.drawable.i_bar_chart), Triple(Route.ZUHAUSE, "Zuhause", R.drawable.i_home), Triple(Route.MEHR, "Mehr", R.drawable.i_more)).forEach { (r, t, icon) ->
                NavigationBarItem(route.tab == r, { if (route.tab == r) { detail = null; fresh++ }; from = null; route = r }, { Icon(painterResource(icon), null) }, label = { Text(t, fontSize = 11.sp, letterSpacing = 0.sp, maxLines = 1, softWrap = false, overflow = androidx.compose.ui.text.style.TextOverflow.Visible) })
            }
        }
    }) { pad ->
        Box(Modifier.padding(pad)) {
            androidx.compose.runtime.CompositionLocalProvider(LocalBack provides back.takeIf { route.parent != null }) {
                androidx.compose.runtime.key(route, fresh) {
                    when (route) {
                        Route.START -> UsageScreen(detail, period, anchor, { detail = it }, { period = it }, { d -> day = d.toString().takeIf { d != LocalDate.now() } }, go)
                        Route.ZAEHLER -> ReadingScreen()
                        Route.STATISTIK -> StatsScreen(go)
                        Route.ZUHAUSE -> HomeScreen(go)
                        Route.MEHR -> MoreScreen(go)
                        Route.TARIFE -> TariffScreen()
                        Route.NEBENKOSTEN -> BillsScreen { go(Route.KONTO) }
                        Route.AKTIVITAETEN -> ActivityScreen()
                        Route.RAEUME -> RoomScreen()
                        Route.WOHNUNG -> PlaceScreen()
                        Route.SMART -> SettingsScreen()
                        Route.ERINNERUNG -> RemindScreen()
                        Route.DATEN -> DataScreen()
                        Route.KONTO -> AccountScreen { go(Route.NEBENKOSTEN) }
                        Route.AUSSEHEN -> LookScreen()
                        Route.TIPPS -> TipScreen()
                        Route.HILFE -> HelpScreen()
                    }
                }
            }
        }
    }
}
