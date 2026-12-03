package com.clearway.tv

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

fun NightUi.nightMix(): Float = 1f - (1f - a1()) * (1f - a2())

fun NightUi.amber(): Color = lerp(lerp(ALERT_AMBER_DAY, ALERT_AMBER_EARLY, a1()), ALERT_AMBER_DEEP, a2())

fun NightUi.sheetBg(): Color {
    val p = Theme.palette
    fun bottom(style: NightStyle) = when (style) {
        NightStyle.DARKER -> p.darker.bgBottom
        NightStyle.DARKEST -> p.darkest.bgBottom
        NightStyle.MOONLIT -> BG_NIGHT_MOON.bottom
        else -> BG_NIGHT_FOREST.bottom
    }
    return lerp(lerp(p.day.bgBottom, bottom(earlyStyle), a1()), bottom(deepStyle), a2())
}

private class WifiPainter(private val parts: List<Painter>, private val alphas: List<Float>) : Painter() {
    override val intrinsicSize = Size(24f, 24f)
    override fun DrawScope.onDraw() {
        parts.forEachIndexed { i, p ->
            with(p) { draw(size, alpha = alphas[i], colorFilter = ColorFilter.tint(Color.White)) }
        }
    }
}

@Composable
fun WifiIndicator(modifier: Modifier = Modifier) {
    if (!Prefs.wifiIndicator) return
    val net by NetStatus.state.collectAsState()
    val night = LocalNight.current
    val density = LocalDensity.current
    val arc1 = painterResource(R.drawable.ic_wifi_arc1)
    val arc2 = painterResource(R.drawable.ic_wifi_arc2)
    val arc3 = painterResource(R.drawable.ic_wifi_arc3)
    val dot = painterResource(R.drawable.ic_wifi_dot)
    val off = painterResource(R.drawable.ic_wifi_off)
    val level = when {
        net.transport == Transport.NONE || !net.internet -> -1
        net.transport == Transport.ETHERNET -> NET_WIFI_LEVELS - 1
        else -> net.level
    }
    val step by remember(night) { derivedStateOf { night.blendKey() } }
    val sizePx = with(density) { WIFI_SIZE.toPx() }
    val styled = remember(level, step, sizePx) {
        val c = night.t1AtKey(step)
        val color = c.copy(alpha = c.alpha * WIFI_GLYPH_ALPHA)
        fun a(lit: Boolean) = if (lit) 1f else WIFI_UNLIT_ALPHA
        val painter: Painter = if (level < 0) off
        else WifiPainter(listOf(arc1, arc2, arc3, dot), listOf(a(level >= 1), a(level >= 2), a(level >= 3), 1f))
        renderStyledGlyph(painter, Size(sizePx, sizePx), color, IconStyle.FROSTED_SHADOW)
    }
    Box(
        modifier.size(WIFI_SIZE).drawBehind {
            drawImage(styled.image, Offset(-styled.pad, -styled.pad))
        },
    )
}

@Composable
fun StandbyToast(modifier: Modifier = Modifier) {
    val night = LocalNight.current
    val secs = Standby.standbyWarning
    val last = remember { intArrayOf(STANDBY_WARNING_SECONDS) }
    if (secs > 0) last[0] = secs
    val a = animateFloatAsState(if (secs > 0) 1f else 0f, tween(STANDBY_TOAST_FADE_MS), label = "standbyToast")
    val accent = night.accent()
    val style = textStyle(STANDBY_TOAST_SP, TEXT_PRIMARY, lineHeight = STANDBY_TOAST_SP * 1.3f)
    Row(
        modifier
            .height(STANDBY_TOAST_HEIGHT)
            .graphicsLayer {
                alpha = a.value
                translationY = 6.dp.toPx() * (1f - a.value)
            }
            .glassPane(STANDBY_TOAST_CORNER, alpha = { night.dockGlassAlpha() })
            .padding(start = STANDBY_TOAST_PAD_START, end = STANDBY_TOAST_PAD_END),
        horizontalArrangement = Arrangement.spacedBy(STANDBY_TOAST_GAP),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Spacer(
            Modifier.size(STANDBY_RING_SIZE).drawBehind {
                val stroke = STANDBY_RING_STROKE.toPx()
                val inset = stroke / 2f
                val arcSize = Size(size.width - stroke, size.height - stroke)
                drawArc(Color.White.copy(alpha = STANDBY_RING_TRACK_ALPHA), 0f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(stroke))
                val frac = (Standby.standbyWarning.coerceAtLeast(1)).toFloat() / STANDBY_WARNING_SECONDS
                drawArc(night.accent(), -90f, 360f * frac.coerceIn(0f, 1f), false, Offset(inset, inset), arcSize, style = Stroke(stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round))
            },
        )
        BasicText(
            buildAnnotatedString {
                append(STANDBY_TOAST_PREFIX)
                withStyle(SpanStyle(color = accent, fontWeight = FontWeight.SemiBold)) { append("${last[0]}s") }
                append(STANDBY_TOAST_SUFFIX)
            },
            style = style, maxLines = 1, softWrap = false,
            color = { night.t1().scaled(STANDBY_TOAST_TEXT_ALPHA) },
        )
    }
}

@Composable
fun CornerToast(modifier: Modifier = Modifier) {
    val night = LocalNight.current
    val tick = BouncerInfo.celebrationTick
    val combo = KeyCombos.cornerToastTick
    val first = remember { tick }
    val lastCombo = remember { intArrayOf(combo) }
    var shown by remember { mutableStateOf(false) }
    var forced by remember { mutableStateOf(false) }
    LaunchedEffect(tick, combo) {
        if (tick == first && combo == lastCombo[0]) return@LaunchedEffect
        forced = combo != lastCombo[0]
        lastCombo[0] = combo
        shown = true
        delay(CORNER_TOAST_SECONDS * 1000L)
        shown = false
        forced = false
    }
    val a = animateFloatAsState(if (shown) 1f else 0f, tween(CORNER_TOAST_FADE_MS), label = "cornerToast")
    val icon = painterResource(R.drawable.ic_corner)
    if (!Prefs.showCornerCount && !forced) return
    Row(
        modifier
            .height(CORNER_TOAST_HEIGHT)
            .graphicsLayer {
                alpha = a.value
                translationY = 6.dp.toPx() * (1f - a.value)
            }
            .glassPane(CORNER_TOAST_HEIGHT / 2, alpha = { night.dockGlassAlpha() })
            .padding(start = CORNER_TOAST_PAD_START, end = CORNER_TOAST_PAD_END),
        horizontalArrangement = Arrangement.spacedBy(CORNER_TOAST_GAP),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Spacer(
            Modifier.size(CORNER_TOAST_ICON).drawBehind {
                with(icon) { draw(size, colorFilter = ColorFilter.tint(night.accent())) }
            },
        )
        BasicText(
            String.format(CORNER_TOAST_TEXT, BouncerInfo.cornerCount),
            style = textStyle(CORNER_TOAST_SP, TEXT_PRIMARY, lineHeight = CORNER_TOAST_SP * 1.3f, tabular = true),
            maxLines = 1, softWrap = false,
            color = { night.t1().scaled(CORNER_TOAST_TEXT_ALPHA) },
        )
    }
}

data class LineEntry(val key: String, val src: String, val text: String, val word: String? = null, val amber: Boolean = false)

object LineCursor {
    @Volatile var pos = 0
}

fun buildLineEntries(
    greeting: String, word: WordOfDay?, weather: List<LineItem>, onThisDay: LineItem?,
): Map<String, LineEntry> {
    val m = LinkedHashMap<String, LineEntry>()
    if (Prefs.greetingLine) m["greeting"] = LineEntry("greeting", "greeting", greeting)
    if (word != null) {
        m["wotd"] = LineEntry("wotd", "wotd", word.definition?.let { " \u2014 $it" }.orEmpty(), word = word.word)
        val ex = word.example
        if (Prefs.wotdExample && !ex.isNullOrBlank()) m["example"] = LineEntry("example", "example", "\u201C$ex\u201D")
    }
    for (w in weather.sortedByDescending { it.priority }) {
        val (slot, on) = when (w.priority) {
            LINE_PRIO_ALERT -> "alert" to Prefs.weatherAlerts
            LINE_PRIO_AQI -> "aqi" to Prefs.airQuality
            LINE_PRIO_UV -> "uv" to Prefs.airQuality
            else -> "forecast" to Prefs.forecastLine
        }
        if (on && slot !in m) m[slot] = LineEntry(slot, "wx${w.priority}", w.text, amber = slot == "alert")
    }
    if (Prefs.onThisDay && onThisDay != null) m["otd"] = LineEntry("otd", "otd", onThisDay.text)
    return m
}

fun nextLinePos(from: Int, avail: Map<String, LineEntry>): Int {
    val n = ROTATE_LINE_ORDER.size
    for (i in 1..n) {
        val p = (from + i) % n
        if (ROTATE_LINE_ORDER[p] in avail) return p
    }
    return -1
}

fun fmtMinutes(m: Int): String = if (m < 60) "${m}m" else "${m / 60}h ${"%02d".format(m % 60)}m".replace(" 00m", "")
