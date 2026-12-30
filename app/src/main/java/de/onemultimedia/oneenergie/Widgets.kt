package de.onemultimedia.oneenergie

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.background
import androidx.glance.color.ColorProvider
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import java.time.LocalDate

/** Farben wie in der App, je nach Einstellung immer hell, immer dunkel oder wie das Handy. */
@Composable
private fun both(day: Palette.() -> androidx.compose.ui.graphics.Color): ColorProvider {
    val s = Settings(LocalContext.current); val c = s.colors
    return ColorProvider(day = c.palette(s.mode == Mode.DUNKEL).day(), night = c.palette(s.mode != Mode.HELL).day())
}
private val bg @Composable get() = both { card }
private val chip @Composable get() = both { track }
private val ink @Composable get() = both { ink }
private val ink2 @Composable get() = both { ink2 }

private val periodKey = stringPreferencesKey("zeitraum")
private val periodParam = ActionParameters.Key<String>("zeitraum")

class SetPeriod : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        updateAppWidgetState(context, glanceId) { it[periodKey] = parameters[periodParam] ?: Period.TAG.name }
        OverviewWidget().update(context, glanceId)
    }
}

class Refresh : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) = Sync.enqueue(context)
}

@Composable
private fun T(s: String, size: TextUnit, color: ColorProvider? = null, bold: Boolean = false, mod: GlanceModifier = GlanceModifier) =
    Text(s, mod, TextStyle(color = color ?: ink, fontSize = size, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal), maxLines = 1)

@Composable
private fun KindIcon(k: Kind) = Image(ImageProvider(k.icon), null, GlanceModifier.size(18.dp), colorFilter = ColorFilter.tint(both { of(k) }))

@Composable
private fun RefreshButton() = Box(GlanceModifier.size(40.dp).clickable(actionRunCallback<Refresh>()), contentAlignment = Alignment.Center) {
    Image(ImageProvider(R.drawable.i_refresh), "Aktualisieren", GlanceModifier.size(20.dp), colorFilter = ColorFilter.tint(ink2))
}

@Composable
private fun GlanceModifier.frame() = fillMaxSize().appWidgetBackground().background(bg).cornerRadius(22.dp).clickable(actionStartActivity<MainActivity>())

class OverviewWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact
    override suspend fun provideGlance(context: Context, id: GlanceId) = provideContent {
        val p = currentState(periodKey)?.let { n -> Period.entries.firstOrNull { it.name == n } } ?: Period.TAG
        OverviewContent(p)
    }
}

@Composable
internal fun OverviewContent(p: Period) {
    val ctx = LocalContext.current
    Column(GlanceModifier.frame().padding(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 12.dp)) {
        Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Period.entries.forEach { o ->
                Box(
                    GlanceModifier.height(40.dp).defaultWeight().clickable(actionRunCallback<SetPeriod>(actionParametersOf(periodParam to o.name))),
                    contentAlignment = Alignment.Center
                ) {
                    val m = GlanceModifier.fillMaxWidth().padding(vertical = 5.dp).cornerRadius(14.dp)
                    Box(if (o == p) m.background(chip) else m, contentAlignment = Alignment.Center) { T(o.title, 12.sp, if (o == p) ink else ink2, o == p) }
                }
            }
            RefreshButton()
        }
        Row(GlanceModifier.fillMaxWidth().defaultWeight(), verticalAlignment = Alignment.CenterVertically) {
            Kind.entries.forEach { k ->
                val s = Stats.summary(ctx, k, p, LocalDate.now())
                Column(GlanceModifier.defaultWeight()) {
                    Row(verticalAlignment = Alignment.CenterVertically) { KindIcon(k); Spacer(GlanceModifier.width(4.dp)); T(k.title, 12.sp, ink2) }
                    val (v, u) = s.total?.let { amount(k, it) } ?: ("–" to k.unit)
                    T(v, 24.sp, bold = true)
                    T(s.cost?.let { "$u · ${euro(it)}" } ?: u, 11.sp, ink2)
                }
            }
        }
    }
}

abstract class KindWidget(private val kind: Kind) : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact
    override suspend fun provideGlance(context: Context, id: GlanceId) = provideContent { KindContent(kind) }
}

@Composable
internal fun KindContent(kind: Kind) {
    val ctx = LocalContext.current
    val today = LocalDate.now()
    val db = Db.get(ctx)
    val meters = db.here(kind)
    val sums = HashMap<LocalDate, Double>()
    meters.forEach { m -> db.days(m, today.minusDays(6), today).forEach { (d, v) -> sums.merge(d, v, Double::plus) } }
    // Ohne Wert für heute (z. B. von Hand abgelesen) den jüngsten Tag zeigen und auch so benennen.
    val day = if (sums.containsKey(today)) today else sums.keys.maxOrNull()
    val now = if (kind == Kind.STROM) NowCalc.load(ctx) else null
    val live = now?.power?.takeIf { it.watt != null }
    Column(GlanceModifier.frame().padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 12.dp)) {
        Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            KindIcon(kind); Spacer(GlanceModifier.width(4.dp)); T(kind.title, 13.sp, ink2)
            now?.level?.let { l -> Spacer(GlanceModifier.width(6.dp)); Image(ImageProvider(R.drawable.punkt), l.usage, GlanceModifier.size(12.dp), colorFilter = ColorFilter.tint(both { of(l) })) }
            Spacer(GlanceModifier.defaultWeight()); RefreshButton()
        }
        val (v, u) = day?.let { amount(kind, sums.getValue(it)) } ?: ("–" to kind.unit)
        Row(verticalAlignment = Alignment.Bottom) { T(v, 26.sp, bold = true); T(" $u", 13.sp, ink2, mod = GlanceModifier.padding(bottom = 4.dp)) }
        T((day?.let { Period.TAG.label(it).substringBeforeLast(" 20") } ?: "Noch keine Daten") + (live?.let { (if (it.current) " · " else " · zuletzt ") + it.text } ?: "") + (now?.price?.let { " · ${num(it * 100, 0)} ct" } ?: ""), 12.sp, ink2)
        Spacer(GlanceModifier.height(6.dp))
        val size = LocalSize.current
        val w = (size.width.value - 28).coerceAtLeast(60f); val h = (size.height.value - 122)
        if (h >= 20) {
            val night = ctx.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK == android.content.res.Configuration.UI_MODE_NIGHT_YES
            val set = Settings(ctx); val pal = set.colors.palette(when (set.mode) { Mode.HANDY -> night; Mode.HELL -> false; Mode.DUNKEL -> true })
            val bmp = bars((6L downTo 0).map { sums[today.minusDays(it)] }, w, minOf(h, 120f), ctx.resources.displayMetrics.density, pal.of(kind).toArgb(), pal.track.toArgb())
            Image(ImageProvider(bmp), "Verbrauch der letzten 7 Tage", GlanceModifier.width(w.dp).height(minOf(h, 120f).dp), contentScale = ContentScale.FillBounds)
        }
    }
}

fun liveWatt(ctx: Context, meters: List<Meter>, now: Long = System.currentTimeMillis() / 1000): Double? {
    val s = Settings(ctx)
    return meters.mapNotNull { s.live(it.id) }.filter { now - it.second < 3600 }.takeIf { it.isNotEmpty() }?.sumOf { it.first }
}

/** „ca. 340 W“, wenn mindestens ein Teil aus dem Zählerstand gerechnet ist. */
fun wattText(ctx: Context, watt: Double, meters: List<Meter>) = (if (meters.any { Settings(ctx).liveApprox(it.id) }) "ca. " else "") + "${num(watt, 0)} W"

private fun bars(v: List<Double?>, w: Float, h: Float, d: Float, color: Int, empty: Int): Bitmap {
    val b = Bitmap.createBitmap((w * d).toInt(), (h * d).toInt(), Bitmap.Config.ARGB_8888)
    val c = Canvas(b); val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val max = v.filterNotNull().maxOrNull()?.takeIf { it > 0 } ?: 1.0
    val slot = b.width.toFloat() / v.size; val bw = minOf(slot - 4 * d, 22 * d); val r = 4 * d
    v.forEachIndexed { i, x ->
        paint.color = if (x == null) empty else color
        val bh = if (x == null) 2 * d else maxOf((x / max * b.height).toFloat(), 2 * d)
        val l = i * slot + (slot - bw) / 2; val rr = minOf(r, bh)
        c.drawPath(Path().apply { addRoundRect(l, b.height - bh, l + bw, b.height.toFloat(), floatArrayOf(rr, rr, rr, rr, 0f, 0f, 0f, 0f), Path.Direction.CW) }, paint)
    }
    return b
}

class StromWidget : KindWidget(Kind.STROM)
class HeizungWidget : KindWidget(Kind.HEIZUNG)
class WasserWidget : KindWidget(Kind.WASSER)

class OverviewReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget = OverviewWidget() }
class StromReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget = StromWidget() }
class HeizungReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget = HeizungWidget() }
class WasserReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget = WasserWidget() }
