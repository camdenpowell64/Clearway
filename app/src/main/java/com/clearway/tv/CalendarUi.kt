package com.clearway.tv

import android.util.Log
import android.view.KeyEvent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

private const val TAG = "Clearway"
private val HmFmt12 = DateTimeFormatter.ofPattern("h:mm", Locale.US)
private val HmFmt24 = DateTimeFormatter.ofPattern("HH:mm", Locale.US)
private val TitleDayFmt = DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US)
private val FullDayFmt = DateTimeFormatter.ofPattern("EEEE, MMMM d", Locale.US)

private fun fmtMs(ms: Long, use24h: Boolean = UserConfig.use24HourClock): String =
    (if (use24h) HmFmt24 else HmFmt12).format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))

private fun longMin(d: Long): String = if (d < 60) "$d min" else if (d % 60 != 0L) "${d / 60} h ${d % 60} min" else "${d / 60} h"

@Composable
internal fun rememberMinuteMs(): State<Long> {
    val t = remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            t.longValue = System.currentTimeMillis()
            delay(60_000L - System.currentTimeMillis() % 60_000L + 50L)
        }
    }
    return t
}

object CalPill {
    var visible by mutableStateOf(false)
    var focused by mutableStateOf(false)
    val requester = FocusRequester()
    var returnTick by mutableIntStateOf(0)
    fun returnToDock() { returnTick++ }
}

object CalAgenda {
    var isOpen by mutableStateOf(false)
        private set

    val warm = SheetWarm()
    val startDayOffset: Int get() = warm.variant

    fun open(dayOffset: Int = 0) {
        if (isOpen) return
        warm.onOpen(dayOffset)
        isOpen = true
        Log.i(TAG, "[cal] agenda open")
    }

    fun close() {
        if (!isOpen) return
        isOpen = false
        Log.i(TAG, "[cal] agenda close")
    }
}

private val CAL_PILL_DAY_FMT = java.time.format.DateTimeFormatter.ofPattern("EEE")

private class PillInfo(val caption: String, val title: String, val time: String?, val soon: Boolean, val dayOffset: Int = 0)

private fun upcomingInfo(snap: CalSnapshot, nowMs: Long, use24h: Boolean): PillInfo? {
    val today = Instant.ofEpochMilli(nowMs).atZone(ZoneId.systemDefault()).toLocalDate()
    for (offset in 1..7) {
        val date = today.plusDays(offset.toLong())
        val o = snap.anyDay(date)?.timed?.firstOrNull() ?: continue
        val prefix = if (offset == 1) CAL_PILL_TOMORROW_PREFIX else "${date.format(CAL_PILL_DAY_FMT)} \u00B7 "
        return PillInfo(prefix + fmtMs(o.startMs, use24h), o.title, null, false, dayOffset = offset)
    }
    return null
}

private fun pillInfo(snap: CalSnapshot, nowMs: Long, use24h: Boolean): PillInfo? {
    val today = Instant.ofEpochMilli(nowMs).atZone(ZoneId.systemDefault()).toLocalDate()
    val day = snap.anyDay(today)
    val nowMin = nowMs / 60_000L * 60_000L
    fun endOf(o: CalOcc) = if (o.endMs > o.startMs) o.endMs else o.startMs + CAL_NOW_GRACE_MINUTES * 60_000L
    var current: CalOcc? = null
    var next: CalOcc? = null
    if (day != null) {
        for (o in day.timed) {
            if (endOf(o) <= nowMin) continue
            if (o.startMs <= nowMin) {
                if (o.endMs - o.startMs <= CAL_PILL_MAX_INPROGRESS_MINUTES * 60_000L) current = o
            } else if (next == null) next = o
        }
    }
    if (current != null && next != null && next.startMs - nowMin <= CAL_SOON_MINUTES * 60_000L) current = null
    current?.let { o ->
        val caption = if (o.endMs > o.startMs) CAL_PILL_NOW_PREFIX + fmtMs(o.endMs, use24h) else "Now"
        return PillInfo(caption, o.title, null, false)
    }
    val o = next ?: return upcomingInfo(snap, nowMs, use24h)
    val minutes = (o.startMs - nowMin + 59_999L) / 60_000L
    return if (minutes <= CAL_COUNTDOWN_MAX_MINUTES) PillInfo(CAL_PILL_IN_PREFIX + longMin(minutes), o.title, fmtMs(o.startMs, use24h), minutes <= CAL_SOON_MINUTES)
    else PillInfo(CAL_PILL_AT_PREFIX + fmtMs(o.startMs, use24h), o.title, null, false)
}

private val SOON_FILL_POS = floatArrayOf(0f, 1f)

internal fun Modifier.calPillOverlay(soon: Boolean, focused: Boolean, accent: () -> Color): Modifier = drawWithCache {
    val outline = RoundedCornerShape(50).createOutline(size, layoutDirection, this)
    val path = Path().apply { addOutline(outline) }
    val w = size.width
    val h = size.height
    val rimStroke = Stroke(RIM_WIDTH.toPx() * 2f)
    onDrawBehind {
        if (focused || !soon) return@onDrawBehind
        val c = accent()
        val glowA = PILL_GLOW_ALPHA * CAL_PILL_SOON_GLOW_ALPHA
        val step = CAL_PILL_GLOW_STEP.toPx()
        if (!drawGlassGlow(step, CAL_PILL_GLOW_RINGS, glowA, c)) {
            for (k in 1..CAL_PILL_GLOW_RINGS) {
                val f = 1f - k / (CAL_PILL_GLOW_RINGS + 1f)
                val o = step * (k - 0.5f)
                drawRoundRect(
                    c.scaled(glowA * f * f), Offset(-o, -o), Size(w + 2 * o, h + 2 * o),
                    CornerRadius(h / 2f + o), style = Stroke(step),
                )
            }
        }
        drawGlassFill(
            SOON_FILL_POS, floatArrayOf(CAL_PILL_SOON_FILL_TOP * c.alpha, CAL_PILL_SOON_FILL_BOTTOM * c.alpha), h / 2f, outline,
            Brush.verticalGradient(listOf(c.scaled(CAL_PILL_SOON_FILL_TOP), c.scaled(CAL_PILL_SOON_FILL_BOTTOM)), 0f, h),
            tint = c.copy(alpha = 1f),
        )
        clipPath(path) {
            val rim = Brush.linearGradient(
                colorStops = Array(RIM_POS.size) { RIM_POS[it] to c.scaled(CAL_PILL_SOON_RIM_ALPHA[it]) }, start = Offset.Zero, end = Offset(w, h),
            )
            drawOutline(outline, rim, style = rimStroke)
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun CalendarPill(modifier: Modifier = Modifier) {
    val snap by CalendarFeed.snapshot.collectAsState()
    val nowMs by rememberMinuteMs()
    val use24h = UserConfig.use24HourClock
    val enabled = CalendarFeed.enabled && Prefs.calendarLine
    val info = remember(snap, nowMs, enabled, use24h) { if (enabled) pillInfo(snap, nowMs, use24h) else null }
    val visible = info != null
    LaunchedEffect(snap) { withContext(Dispatchers.Default) { AgendaCache.warm(snap) } }
    SideEffect { if (CalPill.visible != visible) CalPill.visible = visible; CalAgenda.warm.predicted = info?.dayOffset ?: 0 }
    LaunchedEffect(visible) {
        if (!visible && CalPill.focused) {
            CalPill.focused = false
            CalPill.returnToDock()
        }
    }
    val wasOpen = remember { booleanArrayOf(false) }
    LaunchedEffect(CalAgenda.isOpen) {
        if (wasOpen[0] && !CalAgenda.isOpen) {
            val ok = CalPill.visible && runCatching { CalPill.requester.requestFocus() }.isSuccess
            if (!ok) CalPill.returnToDock()
        }
        wasOpen[0] = CalAgenda.isOpen
    }
    if (info == null) return

    val night = LocalNight.current
    var focused by remember { mutableStateOf(false) }
    val icon = painterResource(R.drawable.ic_calendar)
    val interaction = remember { MutableInteractionSource() }
    val capStyle = textStyle(CAL_PILL_CAPTION_SP, TEXT_PRIMARY, lineHeight = CAL_PILL_CAPTION_SP * 1.3f)
    val titleStyle = textStyle(CAL_PILL_TITLE_SP, TEXT_PRIMARY, lineHeight = CAL_PILL_TITLE_SP * 1.3f)
    Row(
        modifier
            .height(CAL_PILL_HEIGHT)
            .widthIn(max = CAL_PILL_MAX_WIDTH)
            .glassPane(CAL_PILL_HEIGHT / 2, alpha = { night.dockGlassAlpha() })
            .calPillOverlay(info.soon, focused) { night.accent() }
            .focusRequester(CalPill.requester)
            .focusProperties {
                up = FocusRequester.Cancel
                left = FocusRequester.Cancel
                right = FocusRequester.Cancel
                down = FocusRequester.Cancel
            }
            .onFocusChanged {
                focused = it.isFocused
                CalPill.focused = it.isFocused
            }
            .onPreviewKeyEvent { e ->
                val k = e.nativeKeyEvent
                if (k.keyCode != KeyEvent.KEYCODE_DPAD_DOWN) return@onPreviewKeyEvent false
                if (k.action == KeyEvent.ACTION_DOWN && k.repeatCount == 0) {
                    if (!(SetupPill.visible && runCatching { SetupPill.requester.requestFocus() }.isSuccess)) CalPill.returnToDock()
                }
                true
            }
            .clickable(interactionSource = interaction, indication = null) { CalAgenda.open(info.dayOffset) }
            .padding(start = CAL_PILL_PAD_START, end = CAL_PILL_PAD_END),
        horizontalArrangement = Arrangement.spacedBy(CAL_PILL_GAP),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Spacer(
            Modifier.size(CAL_PILL_ICON).drawBehind {
                val tint = when {
                    info.soon -> night.accent()
                    focused -> night.t1()
                    else -> night.t1().scaled(CAL_PILL_ICON_ALPHA)
                }
                with(icon) { draw(size, colorFilter = ColorFilter.tint(tint)) }
            },
        )
        Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
            BasicText(
                info.caption, style = capStyle, maxLines = 1, softWrap = false,
                color = { if (info.soon) night.accent() else if (focused) night.t1().scaled(CAL_PILL_CAPTION_FOCUS_ALPHA) else night.t2() },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                BasicText(
                    info.title, modifier = Modifier.widthIn(max = CAL_PILL_TITLE_MAX_WIDTH), style = titleStyle,
                    maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                    color = { night.t1().scaled(if (focused) 1f else CAL_PILL_TITLE_ALPHA) },
                )
                info.time?.let { t ->
                    BasicText(t, style = titleStyle, maxLines = 1, softWrap = false, color = { night.t1().scaled(CAL_PILL_TIME_ALPHA) })
                }
            }
        }
    }
}

private class DayLayout(
    val x0: Int, val x1: Int, val heightDp: Float,
    val tops: FloatArray, val heights: FloatArray, val ppm: Float = CAL_AG_DP_PER_MINUTE,
) {
    fun y(min: Float) = (min - x0) * ppm + CAL_AG_GRID_PAD_V.value
}

private fun localMinutes(ms: Long, zone: ZoneId): Int {
    val t = Instant.ofEpochMilli(ms).atZone(zone).toLocalTime()
    return t.hour * 60 + t.minute
}

private fun buildLayout(day: CalDay): DayLayout? {
    if (day.timed.isEmpty()) return null
    val zone = ZoneId.systemDefault()
    val n = day.timed.size
    val sm = IntArray(n) { val o = day.timed[it]; if (o.startMs <= day.startMs) 0 else localMinutes(o.startMs, zone) }
    val em = IntArray(n) { val o = day.timed[it]; if (o.endMs >= day.endMs) 1440 else localMinutes(o.endMs, zone) }
    val x0 = (sm.min() - CAL_AG_WINDOW_MARGIN_MINUTES).coerceAtLeast(0)
    val x1 = (em.max() + CAL_AG_WINDOW_MARGIN_MINUTES).coerceAtMost(1440)
    val pad = CAL_AG_GRID_PAD_V.value
    val minH = CAL_AG_MIN_BLOCK_HEIGHT.value
    val tops = FloatArray(n)
    val heights = FloatArray(n)
    for (i in 0 until n) {
        tops[i] = (sm[i] - x0) * CAL_AG_DP_PER_MINUTE + pad + 1f
        heights[i] = maxOf(minH, (em[i] - sm[i]) * CAL_AG_DP_PER_MINUTE) - 2f
    }
    return DayLayout(x0, x1, (x1 - x0) * CAL_AG_DP_PER_MINUTE + 2 * pad, tops, heights)
}

private fun initialSel(day: CalDay, nowMs: Long, today: Boolean): Int {
    if (day.timed.isEmpty()) return -1
    if (!today) return 0
    val cur = day.timed.indexOfFirst { it.startMs <= nowMs && nowMs < it.endMs }
    if (cur >= 0) return cur
    val next = day.timed.indexOfFirst { it.startMs > nowMs }
    return if (next >= 0) next else day.timed.lastIndex
}

private fun dayTitle(date: LocalDate, today: LocalDate): String = when (date) {
    today -> "Today"
    today.plusDays(1) -> "Tomorrow"
    else -> TitleDayFmt.format(date)
}

@Composable
fun AgendaHost() {
    SheetReveal(CalAgenda.isOpen, CalAgenda.isOpen || CalPill.focused, CalAgenda.warm, { TopPills.cal }, CAL_WK_LEFT, CAL_WK_TOP, CAL_WK_WIDTH, CAL_WK_HEIGHT, CAL_AG_CORNER) { active ->
        androidx.compose.runtime.key(CalAgenda.warm.session) {
            DisposableEffect(Unit) { CalAgenda.warm.composed = true; onDispose { CalAgenda.warm.composed = false } }
            AgendaSheet(active)
        }
    }
}

private object AgendaCache {
    @Volatile private var snap: CalSnapshot? = null
    @Volatile private var byDate: Map<LocalDate, DayLayout?> = emptyMap()
    @Volatile private var weeks: Map<Int, WeekLayout?> = emptyMap()

    fun warm(s: CalSnapshot) {
        if (snap === s || (s.days.isEmpty() && s.monthDays.isEmpty())) return
        val map = HashMap<LocalDate, DayLayout?>(s.days.size + s.monthDays.size)
        for (day in s.days) map[day.date] = buildLayout(day)
        for (day in s.monthDays) if (day.date !in map) map[day.date] = buildLayout(day)
        val w = listOf(0, 7).associateWith { m -> if (s.days.size >= m + 5) buildWeekLayout(s.days.subList(m, m + 5)) else null }
        byDate = map; weeks = w; snap = s
    }
    fun day(s: CalSnapshot, d: CalDay?): DayLayout? =
        if (d == null) null else if (snap === s && d.date in byDate) byDate[d.date] else buildLayout(d)
    fun week(s: CalSnapshot, monday: Int): WeekLayout? =
        if (snap === s) weeks[monday] else if (s.days.size >= monday + 5) buildWeekLayout(s.days.subList(monday, monday + 5)) else null
}

private enum class AgView { DAY, WEEK, MONTH }

private class WeekLayout(val axis: DayLayout, val tops: List<FloatArray>, val heights: List<FloatArray>)

private fun clipMinutes(day: CalDay, zone: ZoneId): Pair<IntArray, IntArray> {
    val sm = IntArray(day.timed.size) { val o = day.timed[it]; if (o.startMs <= day.startMs) 0 else localMinutes(o.startMs, zone) }
    val em = IntArray(day.timed.size) { val o = day.timed[it]; if (o.endMs >= day.endMs) 1440 else localMinutes(o.endMs, zone) }
    return sm to em
}

private fun buildWeekLayout(days: List<CalDay>): WeekLayout {
    val zone = ZoneId.systemDefault()
    val clips = days.map { clipMinutes(it, zone) }
    var lo = CAL_WK_DEFAULT_START_HOUR
    var hi = CAL_WK_DEFAULT_END_HOUR
    for ((sm, em) in clips) {
        for (m in sm) lo = minOf(lo, m / 60)
        for (m in em) hi = maxOf(hi, (m + 59) / 60)
    }
    val x0 = lo * 60
    val x1 = hi * 60
    val ppm = (CAL_WK_AVAIL_HEIGHT.value / (x1 - x0)).coerceIn(CAL_WK_MIN_DP_PER_MINUTE, CAL_WK_MAX_DP_PER_MINUTE)
    val pad = CAL_AG_GRID_PAD_V.value
    val tops = clips.map { (sm, _) -> FloatArray(sm.size) { (sm[it] - x0) * ppm + pad + 1f } }
    val heights = clips.map { (sm, em) -> FloatArray(sm.size) { maxOf(CAL_WK_MIN_BLOCK_HEIGHT.value, (em[it] - sm[it]) * ppm) - 2f } }
    return WeekLayout(DayLayout(x0, x1, (x1 - x0) * ppm + 2 * pad, FloatArray(0), FloatArray(0), ppm), tops, heights)
}

private fun minuteOfDay(o: CalOcc, day: CalDay): Int = if (o.startMs <= day.startMs) 0 else localMinutes(o.startMs, ZoneId.systemDefault())

private fun nearestIdx(day: CalDay, minute: Int): Int =
    day.timed.indices.minByOrNull { abs(minuteOfDay(day.timed[it], day) - minute) } ?: -1

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun AgendaSheet(active: State<Boolean>) {
    val night = LocalNight.current
    val density = LocalDensity.current.density
    val snap by CalendarFeed.snapshot.collectAsState()
    val nowMs by rememberMinuteMs()
    val use24h = UserConfig.use24HourClock
    val todayDate = remember(nowMs) { Instant.ofEpochMilli(nowMs).atZone(ZoneId.systemDefault()).toLocalDate() }
    val allDays = remember(snap) { (snap.days + snap.monthDays).distinctBy { it.date }.sortedBy { it.date } }
    var dayDate by remember { mutableStateOf(todayDate.plusDays(CalAgenda.startDayOffset.toLong())) }
    val dayIdx = remember(allDays, dayDate) { allDays.indexOfFirst { it.date == dayDate }.takeIf { it >= 0 } ?: 0 }
    val day = allDays.getOrNull(dayIdx)
    val isToday = day != null && day.date == todayDate
    val layout = remember(snap, day) { AgendaCache.day(snap, day) }
    var selRaw by remember { mutableIntStateOf(if (day == null) -1 else initialSel(day, nowMs, isToday)) }
    val sel = if (day == null || day.timed.isEmpty()) -1 else selRaw.coerceIn(0, day.timed.lastIndex)

    val todayIdx = snap.indexOf(todayDate)
    val mondayIdx = if (todayIdx >= 5) 7 else 0
    val weekDays = remember(snap, mondayIdx) { if (snap.days.size >= mondayIdx + 5) snap.days.subList(mondayIdx, mondayIdx + 5) else emptyList() }
    val wLayout = remember(weekDays) { if (weekDays.size == 5) AgendaCache.week(snap, mondayIdx) else null }
    val monthDays = snap.monthDays
    var view by remember { mutableStateOf(AgView.DAY) }
    var onSwitch by remember { mutableStateOf(false) }
    var wDay by remember { mutableIntStateOf(0) }
    var wSelRaw by remember { mutableIntStateOf(-1) }
    val wd = weekDays.getOrNull(wDay)
    val wSel = if (wd == null || wd.timed.isEmpty()) -1 else wSelRaw.coerceIn(0, wd.timed.lastIndex)
    var mIdx by remember { mutableIntStateOf(snap.monthIndexOf(dayDate).takeIf { it >= 0 } ?: snap.monthIndexOf(todayDate).coerceAtLeast(0)) }
    LaunchedEffect(monthDays.size) {
        if (monthDays.isNotEmpty() && mIdx !in monthDays.indices) {
            mIdx = snap.monthIndexOf(todayDate).coerceIn(0, monthDays.lastIndex)
        }
    }
    val md = monthDays.getOrNull(mIdx)

    val scroll = rememberScrollState()
    val wScroll = rememberScrollState()
    var viewH by remember { mutableIntStateOf(0) }
    var wViewH by remember { mutableIntStateOf(0) }
    var wGridTop by remember { mutableFloatStateOf(0f) }
    val panes = remember { PaneImages() }
    var paneSize by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    val appCtx = androidx.compose.ui.platform.LocalContext.current.applicationContext
    val fontScale = LocalDensity.current.fontScale
    val pc = PaneColors(night.t1().toArgb(), night.t2().toArgb(), night.accent().toArgb())
    val paneStamp = ((((nowMs / 60_000L).toInt() * 31 + pc.t1) * 31 + pc.t2) * 31 + pc.accent) * 31 + (if (use24h) 1 else 0)
    val anchored = remember { arrayOfNulls<Any>(2) }
    val fr = remember { FocusRequester() }
    var stage by remember { mutableIntStateOf(0) }
    val firstStage = remember { booleanArrayOf(true) }
    val topPadPx = CAL_AG_GRID_TOP_PAD.value * density

    LaunchedEffect(Unit) {
        awaitActive(active)
        withFrameNanos { }
        runCatching { fr.requestFocus() }
    }
    LaunchedEffect(day, paneSize, paneStamp, sel, view) {
        val d = day ?: return@LaunchedEffect
        if (view != AgView.DAY || paneSize.width == 0 || d.timed.isEmpty() || sel < 0) return@LaunchedEffect
        val stamp = paneStamp * 31 + paneSize.width * 7 + paneSize.height
        val order = d.timed.indices.filter { abs(it - sel) <= PANE_PRERENDER_RADIUS }.sortedBy { abs(it - sel) }
        val keep = order.map { occKey(d.timed[it], 'd') }.toSet()
        panes.map.keys.filter { it.startsWith("d|") && it !in keep }.forEach { panes.map.remove(it) }
        withContext(Dispatchers.Default) {
            for (i in order) {
                val o = d.timed[i]
                if (panes.map[occKey(o, 'd')]?.stamp == stamp) continue
                panes.map[occKey(o, 'd')] = PaneImg(stamp, renderDetail(appCtx, o, d, nowMs, isToday, use24h, paneSize.width, paneSize.height, density, fontScale, pc))
            }
        }
    }
    LaunchedEffect(weekDays, paneStamp, wDay, view) {
        if (view != AgView.WEEK || weekDays.size != 5) return@LaunchedEffect
        val stamp = paneStamp * 31 + 1
        val cols = (wDay - 1..wDay + 1).filter { it in 0..4 }.sortedBy { abs(it - wDay) }
        val keep = cols.flatMap { c -> weekDays[c].timed.map { occKey(it, 'w') } }.toSet()
        panes.map.keys.filter { it.startsWith("w|") && it !in keep }.forEach { panes.map.remove(it) }
        withContext(Dispatchers.Default) {
            for (c in cols) for (o in weekDays[c].timed) {
                if (panes.map[occKey(o, 'w')]?.stamp == stamp) continue
                panes.map[occKey(o, 'w')] = PaneImg(stamp, renderCard(appCtx, o, weekDays[c], todayDate, use24h, density, fontScale, pc))
            }
        }
    }
    LaunchedEffect(view) {
        if (firstStage[0]) { firstStage[0] = false; withFrameNanos { } }
        stage = 1
        withFrameNanos { }
        stage = 2
        withFrameNanos { }
        stage = 3
    }
    LaunchedEffect(day, viewH, stage, view) {
        if (view != AgView.DAY || viewH == 0 || stage < 2 || layout == null || day == null) return@LaunchedEffect
        val nowMin = localMinutes(nowMs, ZoneId.systemDefault())
        val anchorDp = if (isToday && nowMin in layout.x0..layout.x1) layout.y(nowMin.toFloat()) else layout.tops.getOrElse(sel) { 0f }
        val target = anchorDp * density + topPadPx - viewH * CAL_AG_NOW_FRACTION
        scroll.scrollTo(target.roundToInt().coerceIn(0, scroll.maxValue))
        anchored[0] = day
    }
    LaunchedEffect(sel) {
        if (view != AgView.DAY || viewH == 0 || layout == null || day == null || anchored[0] !== day || sel !in layout.tops.indices) return@LaunchedEffect
        val margin = CAL_AG_SCROLL_MARGIN.value * density
        val top = layout.tops[sel] * density + topPadPx
        val bottom = top + layout.heights[sel] * density
        var want = scroll.value.toFloat()
        if (top - margin < want) want = top - margin else if (bottom + margin > want + viewH) want = bottom + margin - viewH
        scroll.animateScrollTo(want.roundToInt().coerceIn(0, scroll.maxValue))
    }
    LaunchedEffect(weekDays, wViewH, stage, view) {
        if (view != AgView.WEEK || wViewH == 0 || stage < 3 || wLayout == null) return@LaunchedEffect
        val todayCol = todayIdx - mondayIdx
        val nowMin = localMinutes(nowMs, ZoneId.systemDefault())
        val anchorDp = if (todayCol in 0..4 && nowMin in wLayout.axis.x0..wLayout.axis.x1) wLayout.axis.y(nowMin.toFloat())
            else wLayout.tops.getOrNull(wDay)?.getOrNull(wSel) ?: 0f
        val target = anchorDp * density + topPadPx - wViewH * CAL_AG_NOW_FRACTION
        wScroll.scrollTo(target.roundToInt().coerceIn(0, wScroll.maxValue))
        anchored[1] = weekDays
    }
    LaunchedEffect(wDay, wSel) {
        if (view != AgView.WEEK || wViewH == 0 || wLayout == null || anchored[1] !== weekDays) return@LaunchedEffect
        val t = wLayout.tops.getOrNull(wDay)?.getOrNull(wSel) ?: return@LaunchedEffect
        val h = wLayout.heights[wDay][wSel]
        val margin = CAL_AG_SCROLL_MARGIN.value * density
        val top = t * density + topPadPx
        val bottom = top + h * density
        var want = wScroll.value.toFloat()
        if (top - margin < want) want = top - margin else if (bottom + margin > want + wViewH) want = bottom + margin - wViewH
        wScroll.animateScrollTo(want.roundToInt().coerceIn(0, wScroll.maxValue))
    }

    fun move(d: Int) {
        when (view) {
            AgView.DAY -> {
                if (day == null || day.timed.isEmpty()) return
                selRaw = (sel + d).coerceIn(0, day.timed.lastIndex)
            }
            AgView.WEEK -> {
                if (wd == null || wd.timed.isEmpty()) return
                wSelRaw = (wSel + d).coerceIn(0, wd.timed.lastIndex)
            }
            AgView.MONTH -> {
                if (monthDays.isEmpty()) return
                val next = mIdx + d * 7
                if (next in monthDays.indices) mIdx = next
            }
        }
    }
    fun changeDay(d: Int) {
        if (allDays.isEmpty()) return
        val n = (dayIdx + d).coerceIn(0, allDays.lastIndex)
        if (n == dayIdx) return
        val nd = allDays[n]
        dayDate = nd.date
        selRaw = initialSel(nd, nowMs, nd.date == todayDate)
    }
    fun weekStep(dir: Int) {
        val cur = wd ?: return
        val curMin = if (wSel >= 0) minuteOfDay(cur.timed[wSel], cur) else 0
        var c = wDay + dir
        while (c in 0..4 && weekDays[c].timed.isEmpty()) c += dir
        if (c !in 0..4) return
        wDay = c
        wSelRaw = nearestIdx(weekDays[c], curMin)
    }
    fun enterWeek() {
        if (weekDays.size != 5) return
        val activeDate = when (view) {
            AgView.MONTH -> md?.date ?: todayDate
            else -> day?.date ?: todayDate
        }
        val col = snap.indexOf(activeDate) - mondayIdx
        val base = col.coerceIn(0, 4)
        val best = (0..4).filter { weekDays[it].timed.isNotEmpty() }.minWithOrNull(compareBy({ abs(it - base) }, { -it }))
        wDay = best ?: base
        val bd = weekDays[wDay]
        wSelRaw = when {
            bd.timed.isEmpty() -> -1
            view == AgView.DAY && wDay == col && sel >= 0 -> sel
            bd.date == todayDate -> initialSel(bd, nowMs, true)
            else -> nearestIdx(bd, if (view == AgView.DAY && sel >= 0 && day != null) minuteOfDay(day.timed[sel], day) else 0)
        }
        view = AgView.WEEK
    }
    fun enterMonth() {
        if (monthDays.isEmpty()) return
        val targetDate = when (view) {
            AgView.WEEK -> wd?.date ?: todayDate
            AgView.DAY -> day?.date ?: todayDate
            AgView.MONTH -> return
        }
        mIdx = snap.monthIndexOf(targetDate).takeIf { it >= 0 }
            ?: snap.monthIndexOf(todayDate).coerceIn(0, monthDays.lastIndex)
        view = AgView.MONTH
    }
    fun enterDay(fromDate: LocalDate? = null, keepSel: Int? = null) {
        val target = fromDate ?: when (view) {
            AgView.WEEK -> wd?.date ?: todayDate
            AgView.MONTH -> md?.date ?: todayDate
            AgView.DAY -> return
        }
        dayDate = target
        val nd = snap.anyDay(target)
        selRaw = keepSel ?: if (nd == null) -1 else initialSel(nd, nowMs, nd.date == todayDate)
        view = AgView.DAY
    }
    fun stepSwitch(dir: Int) {
        val order = AgView.values()
        val next = order[(view.ordinal + dir).coerceIn(0, order.lastIndex)]
        when (next) {
            AgView.DAY -> enterDay()
            AgView.WEEK -> enterWeek()
            AgView.MONTH -> enterMonth()
        }
    }

    val week = view == AgView.WEEK
    val month = view == AgView.MONTH
    val wide = week || month
    val sheetLeft = if (wide) CAL_WK_LEFT else CAL_AG_LEFT
    val sheetTop = if (wide) CAL_WK_TOP else CAL_AG_TOP
    val sheetW = if (wide) CAL_WK_WIDTH else CAL_AG_WIDTH
    val sheetH = if (wide) CAL_WK_HEIGHT else CAL_AG_HEIGHT
    val gridW = CAL_AG_WIDTH * CAL_AG_GRID_FRACTION

    // Wide views intentionally omit a full-screen scrim to stay within the TV GPU frame budget.
    Box(Modifier.fillMaxSize().then(if (wide || !SheetHasScrim) Modifier else Modifier.background(Color.Black.copy(alpha = SET_SCRIM_ALPHA)))) {
        SheetLens(CAL_AG_LEFT, CAL_AG_TOP, CAL_AG_WIDTH, CAL_AG_HEIGHT, CAL_AG_CORNER)
        SheetLens(CAL_WK_LEFT, CAL_WK_TOP, CAL_WK_WIDTH, CAL_WK_HEIGHT, CAL_WK_CORNER)
        Box(Modifier.offset(sheetLeft, sheetTop).size(sheetW, sheetH)) {
            Column(
                Modifier
                    .fillMaxSize()
                    .sheetPane(if (wide) CAL_WK_CORNER else CAL_AG_CORNER, night, CAL_AG_BASE_ALPHA, sheetLeft, sheetTop)
                    .focusRequester(fr)
                    .focusProperties { canFocus = active.value }
                    .onPreviewKeyEvent { e ->
                        val k = e.nativeKeyEvent
                        val down = k.action == KeyEvent.ACTION_DOWN
                        when (k.keyCode) {
                            KeyEvent.KEYCODE_BACK -> { if (down && k.repeatCount == 0) CalAgenda.close(); true }
                            KeyEvent.KEYCODE_DPAD_UP -> {
                                if (down && !onSwitch) {
                                    val atTop = when (view) {
                                        AgView.DAY -> sel <= 0
                                        AgView.WEEK -> wSel <= 0
                                        AgView.MONTH -> mIdx < 7
                                    }
                                    if (atTop) onSwitch = true else move(-1)
                                }
                                true
                            }
                            KeyEvent.KEYCODE_DPAD_DOWN -> { if (down) { if (onSwitch) onSwitch = false else move(1) }; true }
                            KeyEvent.KEYCODE_DPAD_LEFT -> {
                                if (down) {
                                    if (onSwitch) stepSwitch(-1)
                                    else when (view) {
                                        AgView.DAY -> changeDay(-1)
                                        AgView.WEEK -> weekStep(-1)
                                        AgView.MONTH -> if (mIdx > 0) mIdx--
                                    }
                                }
                                true
                            }
                            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                if (down) {
                                    if (onSwitch) stepSwitch(1)
                                    else when (view) {
                                        AgView.DAY -> changeDay(1)
                                        AgView.WEEK -> weekStep(1)
                                        AgView.MONTH -> if (mIdx + 1 < monthDays.size) mIdx++
                                    }
                                }
                                true
                            }
                            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                                if (down && k.repeatCount == 0) {
                                    if (onSwitch) {
                                        when (view) {
                                            AgView.DAY -> enterWeek()
                                            AgView.WEEK -> enterMonth()
                                            AgView.MONTH -> enterDay()
                                        }
                                    } else if (week && wSel >= 0) {
                                        enterDay(wd?.date, wSel)
                                    } else if (month && md != null) {
                                        enterDay(md.date, null)
                                    }
                                }
                                true
                            }
                            else -> false
                        }
                    }
                    .focusable(),
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(start = CAL_AG_HEADER_PAD_H, end = CAL_AG_HEADER_PAD_H, top = CAL_AG_HEADER_PAD_TOP, bottom = CAL_AG_HEADER_PAD_BOTTOM),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val title: String
                    val hint: String
                    when (view) {
                        AgView.WEEK -> {
                            val mon = weekDays.firstOrNull()?.date ?: todayDate
                            title = if (mondayIdx > 0) "Next week" else "This week"
                            hint = "${HeadDayFmt.format(mon)} \u2013 ${HeadDayFmt.format(mon.plusDays(4))}"
                        }
                        AgView.MONTH -> {
                            title = MonthNameFmt.format(todayDate)
                            hint = todayDate.year.toString()
                        }
                        AgView.DAY -> {
                            val date = day?.date ?: todayDate
                            title = dayTitle(date, todayDate)
                            hint = FullDayFmt.format(date)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.Bottom) {
                        BasicText(
                            title,
                            style = textStyle(CAL_AG_TITLE_SP, TEXT_PRIMARY, lineHeight = CAL_AG_TITLE_SP * 1.23f, letterSpacing = (-0.3).sp).copy(fontWeight = FontWeight.SemiBold),
                            color = { night.t1() },
                        )
                        BasicText(hint, style = textStyle(CAL_AG_HINT_SP, TEXT_SECONDARY, lineHeight = CAL_AG_HINT_SP * 1.4f), color = { night.t2() })
                    }
                    ViewSwitch(view, onSwitch, night)
                }
                when (view) {
                    AgView.DAY -> {
                        Row(Modifier.weight(1f).fillMaxWidth()) {
                            Column(Modifier.width(gridW).fillMaxHeight()) {
                                if (day != null && day.allDay.isNotEmpty()) {
                                    Row(
                                        Modifier.fillMaxWidth().clipToBounds().padding(start = CAL_AG_GRID_PAD_H, end = CAL_AG_GRID_PAD_H, top = 2.dp, bottom = 8.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) { day.allDay.forEach { AllDayChip(it, night) } }
                                }
                                if (day == null || layout == null) {
                                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                                        BasicText(CAL_AG_EMPTY, style = textStyle(17.sp, TEXT_PRIMARY, lineHeight = 22.sp), color = { night.t2() })
                                    }
                                } else {
                                    Box(Modifier.weight(1f).fillMaxWidth().onSizeChanged { viewH = it.height }.fadedEdges(scroll)) {
                                        Box(Modifier.fillMaxSize().verticalScroll(scroll, enabled = false)) {
                                            if (stage >= 1) Box(Modifier.padding(top = CAL_AG_GRID_TOP_PAD)) {
                                                val model = remember(day, layout, gridW) { dayModelOf(day, layout, gridW.value - 2 * CAL_AG_GRID_PAD_H.value) }
                                                GridCanvas(model, nowMs, use24h, if (isToday) 0 else -1, 0, if (onSwitch) -1 else sel, night, Modifier.padding(horizontal = CAL_AG_GRID_PAD_H))
                                            }
                                        }
                                    }
                                }
                            }
                            if (stage >= 2) DetailPane(day?.timed?.getOrNull(sel), panes) { paneSize = it }
                        }
                    }
                    AgView.WEEK -> {
                        Column(Modifier.weight(1f).fillMaxWidth()) {
                            val todayCol = todayIdx - mondayIdx
                            if (stage >= 1) {
                                WeekHeader(weekDays, todayCol, if (onSwitch) -1 else wDay, nowMs, night)
                                if (weekDays.any { it.allDay.isNotEmpty() }) WeekAllDay(weekDays, night)
                            }
                            if (wLayout == null) {
                                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                                    BasicText(CAL_AG_EMPTY, style = textStyle(17.sp, TEXT_PRIMARY, lineHeight = 22.sp), color = { night.t2() })
                                }
                            } else {
                                Box(
                                    Modifier.weight(1f).fillMaxWidth()
                                        .onSizeChanged { wViewH = it.height }
                                        .onGloballyPositioned { wGridTop = it.positionInParent().y }
                                        .fadedEdges(wScroll),
                                ) {
                                    Box(Modifier.fillMaxSize().verticalScroll(wScroll, enabled = false)) {
                                        if (stage >= 2) Box(Modifier.padding(top = CAL_AG_GRID_TOP_PAD)) {
                                            val model = remember(weekDays, wLayout) { weekModelOf(weekDays, wLayout, CAL_WK_WIDTH.value - 2 * CAL_WK_PAD_H.value) }
                                            GridCanvas(model, nowMs, use24h, if (todayCol in 0..4) todayCol else -1, wDay, if (onSwitch) -1 else wSel, night, Modifier.padding(horizontal = CAL_WK_PAD_H))
                                        }
                                    }
                                }
                            }
                        }
                    }
                    AgView.MONTH -> {
                        MonthContent(
                            monthDays = monthDays,
                            todayDate = todayDate,
                            focusIdx = if (onSwitch) -1 else mIdx,
                            selectedDay = md,
                            nowMs = nowMs,
                            use24h = use24h,
                            night = night,
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                        )
                    }
                }
                Row(
                    Modifier.fillMaxWidth().padding(start = CAL_AG_HEADER_PAD_H, end = CAL_AG_HEADER_PAD_H, top = CAL_AG_FOOTER_PAD_TOP, bottom = CAL_AG_FOOTER_PAD_BOTTOM),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    val s = textStyle(CAL_AG_HINT_SP, TEXT_SECONDARY, lineHeight = CAL_AG_HINT_SP * 1.4f)
                    BasicText(
                        when (view) {
                            AgView.WEEK -> CAL_WK_HINT
                            AgView.MONTH -> CAL_MO_HINT
                            AgView.DAY -> CAL_AG_HINT
                        },
                        style = s, color = { night.t2() },
                    )
                    val total = day?.timed?.size ?: 0
                    val left = if (isToday && day != null) day.timed.count { it.endMs > nowMs } else 0
                    val mTotal = (md?.allDay?.size ?: 0) + (md?.timed?.size ?: 0)
                    BasicText(
                        when (view) {
                            AgView.WEEK -> CAL_WK_FOOTER_RIGHT
                            AgView.MONTH -> when (mTotal) {
                                0 -> CAL_AG_EMPTY
                                1 -> "1 event"
                                else -> "$mTotal events"
                            }
                            AgView.DAY -> if (total == 0) "" else {
                                val unit = if (total == 1) "event" else "events"
                                if (isToday) "$total $unit \u00B7 $left left" else "$total $unit"
                            }
                        },
                        style = s, color = { night.t2() },
                    )
                }
            }
            val cardImg = if (week && wd != null && wSel >= 0) panes.get(wd.timed[wSel], 'w') else null
            if (week && stage >= 3 && !onSwitch && wd != null && wLayout != null && wSel >= 0 && cardImg != null) {
                val colW = (CAL_WK_WIDTH - CAL_WK_PAD_H * 2 - CAL_AG_AXIS_WIDTH) / 5
                val cardH = cardImg.img.height
                WeekCard(
                    cardImg.img, wd.timed[wSel], night,
                    Modifier.offset {
                        val colLeft = (CAL_WK_PAD_H + CAL_AG_AXIS_WIDTH + colW * wDay).roundToPx()
                        val cw = CAL_WK_CARD_WIDTH.roundToPx()
                        val gap = CAL_WK_CARD_GAP.roundToPx()
                        val edge = 14.dp.roundToPx()
                        var x = colLeft + colW.roundToPx() + gap
                        if (x + cw > CAL_WK_WIDTH.roundToPx() - edge) x = colLeft - cw - gap
                        x = maxOf(edge, x)
                        val mid = wGridTop + topPadPx + (wLayout.tops[wDay][wSel] + wLayout.heights[wDay][wSel] / 2f) * this.density - wScroll.value
                        val y = (mid - cardH / 2f).coerceIn(wGridTop + 4.dp.toPx(), maxOf(wGridTop + 4.dp.toPx(), CAL_WK_HEIGHT.toPx() - cardH - 40.dp.toPx()))
                        IntOffset(x, y.roundToInt())
                    },
                )
            }
        }
    }
}

private val HeadDayFmt = DateTimeFormatter.ofPattern("MMM d", Locale.US)
private val WeekdayFmt = DateTimeFormatter.ofPattern("EEE", Locale.US)
private val MonthNameFmt = DateTimeFormatter.ofPattern("MMMM", Locale.US)
private val MonthDayHeadFmt = DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US)
private val MonthWeekdays = listOf("SUN", "MON", "TUE", "WED", "THU", "FRI", "SAT")

internal fun Modifier.fadedEdges(scroll: ScrollState): Modifier = this
    .clipToBounds()
    .drawWithContent {
        if (scroll.value >= scroll.maxValue) { drawContent(); return@drawWithContent }
        val h = size.height
        val fb = CAL_AG_FADE_BOTTOM.toPx().coerceAtMost(h * 0.4f)
        val outer = this
        clipRect(0f, 0f, size.width, h - fb) { outer.drawContent() }
        drawIntoCanvas { canvas ->
            val strip = androidx.compose.ui.geometry.Rect(0f, h - fb, size.width, h)
            canvas.saveLayer(strip, androidx.compose.ui.graphics.Paint())
            clipRect(0f, h - fb, size.width, h) { outer.drawContent() }
            drawRect(
                Brush.verticalGradient(listOf(Color.Black, Color.Transparent), startY = h - fb, endY = h),
                Offset(0f, h - fb), Size(size.width, fb), blendMode = BlendMode.DstIn,
            )
            canvas.restore()
        }
    }

@Composable
private fun ViewSwitch(view: AgView, focused: Boolean, night: NightUi) {
    val style = remember { textStyle(14.sp, TEXT_PRIMARY, lineHeight = 18.sp) }
    val density = LocalDensity.current.density
    val sprite = HlSprites.get(HlStyles.SWITCH, density)
    val hl = remember { SpringHL() }
    val focusP = animateFloatAsState(if (focused) 1f else 0f, tween(FOCUS_ANIM_MS), label = "switchFocus")
    val segW = remember { intArrayOf(0, 0, 0) }
    var measured by remember { mutableIntStateOf(0) }
    val pad = 3.dp
    val gap = 2.dp
    val segH = 28.dp
    val idx = view.ordinal
    LaunchedEffect(idx, measured) {
        if (segW[0] == 0 || segW[1] == 0 || segW[2] == 0) return@LaunchedEffect
        val p = pad.value * density
        val g = gap.value * density
        var x = p
        for (i in 0 until idx) x += segW[i] + g
        val w = segW[idx].toFloat()
        if (!hl.placed) { hl.snap(x, p, w, segH.value * density); hl.a.snapTo(1f) }
        else hl.moveTo(x, p, w, segH.value * density)
    }
    val labels = remember { listOf(AgView.DAY to "Day", AgView.WEEK to "Week", AgView.MONTH to "Month") }
    Row(
        Modifier
            .drawBehind {
                val r = size.height / 2f
                drawRoundRect(Color.White.copy(alpha = 0.06f), cornerRadius = CornerRadius(r, r))
                val i = 0.5.dp.toPx()
                drawRoundRect(Color.White.copy(alpha = 0.10f), Offset(i, i), Size(size.width - 2 * i, size.height - 2 * i), CornerRadius(r - i, r - i), style = Stroke(2 * i))
                val ar = hl.a.value
                if (!hl.placed) return@drawBehind
                val f = focusP.value
                if (f < 1f) {
                    drawRoundRect(
                        Color.White.copy(alpha = 0.12f * (1f - f) * ar), Offset(hl.x.value, hl.y.value), Size(hl.w.value, hl.h.value),
                        CornerRadius(hl.h.value / 2f, hl.h.value / 2f),
                    )
                }
                if (f > 0f) drawSpringHL(hl, sprite, night.accent(), alphaMul = f)
            }
            .padding(pad),
        horizontalArrangement = Arrangement.spacedBy(gap),
    ) {
        for ((opt, label) in labels) {
            val on = opt == view
            val i = opt.ordinal
            Box(
                Modifier
                    .height(segH)
                    .onSizeChanged { if (segW[i] != it.width) { segW[i] = it.width; measured++ } }
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                BasicText(label, style = style, maxLines = 1, softWrap = false, color = { night.t1().scaled(if (on) 1f else 0.6f) })
            }
        }
    }
}

@Composable
private fun MonthContent(
    monthDays: List<CalDay>,
    todayDate: LocalDate,
    focusIdx: Int,
    selectedDay: CalDay?,
    nowMs: Long,
    use24h: Boolean,
    night: NightUi,
    modifier: Modifier = Modifier,
) {
    if (monthDays.isEmpty()) {
        Box(modifier, contentAlignment = Alignment.Center) {
            BasicText(CAL_AG_EMPTY, style = textStyle(17.sp, TEXT_PRIMARY, lineHeight = 22.sp), color = { night.t2() })
        }
        return
    }
    val rows = (monthDays.size + 6) / 7
    val curMonth = todayDate.monthValue
    val density = LocalDensity.current.density
    val hl = remember { SpringHL().apply { maxStretch = 0.08f } }
    val sprite = HlSprites.get(HlStyles.BLOCK, density)
    var gridSize by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }

    LaunchedEffect(focusIdx, gridSize, rows) {
        if (gridSize.width <= 0 || gridSize.height <= 0 || rows <= 0) return@LaunchedEffect
        if (focusIdx !in monthDays.indices) {
            hl.fadeTo(0f, HL_FADE_MS)
            return@LaunchedEffect
        }
        val cw = gridSize.width.toFloat() / 7f
        val ch = gridSize.height.toFloat() / rows
        val r = focusIdx / 7
        val c = focusIdx % 7
        val inset = 2f * density
        val x = c * cw + inset
        val y = r * ch + inset
        val w = (cw - inset * 2f).coerceAtLeast(1f)
        val h = (ch - inset * 2f).coerceAtLeast(1f)
        if (!hl.placed) {
            hl.snap(x, y, w, h)
            hl.a.snapTo(1f)
        } else {
            coroutineScope {
                launch { hl.moveTo(x, y, w, h) }
                launch { hl.fadeTo(1f, HL_FADE_MS) }
            }
        }
    }

    val wdStyle = remember { textStyle(11.sp, TEXT_SECONDARY, lineHeight = 14.sp, letterSpacing = 0.9.sp).copy(fontWeight = FontWeight.SemiBold) }
    val numStyle = remember { textStyle(13.sp, TEXT_PRIMARY, lineHeight = 16.sp, tabular = true).copy(fontWeight = FontWeight.SemiBold) }
    val chipStyle = remember { textStyle(9.5.sp, TEXT_PRIMARY, lineHeight = 12.sp) }
    val moreStyle = remember { textStyle(9.sp, TEXT_SECONDARY, lineHeight = 11.sp, tabular = true) }
    val maxChips = if (rows <= 5) 2 else 1

    Row(modifier.padding(horizontal = CAL_WK_PAD_H, vertical = 2.dp)) {
        Column(Modifier.weight(1f).fillMaxHeight()) {
            Row(Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
                for (name in MonthWeekdays) {
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        BasicText(name, style = wdStyle, maxLines = 1, softWrap = false, color = { night.t2().scaled(0.85f) })
                    }
                }
            }
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .onSizeChanged { gridSize = it }
                    .drawBehind {
                        val cw = size.width / 7f
                        val ch = size.height / rows
                        val lineC = Color.White.copy(alpha = 0.06f)
                        for (c in 1 until 7) {
                            val x = c * cw
                            drawLine(lineC, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
                        }
                        for (r in 1 until rows) {
                            val y = r * ch
                            drawLine(lineC, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                        }
                        if (hl.placed && hl.a.value > 0.005f) {
                            drawSpringHL(hl, sprite, night.accent())
                        }
                    },
            ) {
                for (r in 0 until rows) {
                    Row(Modifier.weight(1f).fillMaxWidth()) {
                        for (c in 0 until 7) {
                            val idx = r * 7 + c
                            val d = monthDays.getOrNull(idx)
                            val inMonth = d != null && d.date.monthValue == curMonth
                            val isToday = d != null && d.date == todayDate
                            val focused = idx == focusIdx
                            val past = d != null && d.endMs <= nowMs && !isToday
                            val cellItems = remember(d) { if (d == null) emptyList() else d.allDay + d.timed }
                            Column(
                                Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .padding(horizontal = 5.dp, vertical = 4.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Box(
                                        Modifier
                                            .size(20.dp)
                                            .drawBehind {
                                                if (isToday) {
                                                    drawCircle(night.accent().copy(alpha = 0.28f), radius = size.minDimension / 2f)
                                                    drawCircle(night.accent().copy(alpha = 0.72f), radius = size.minDimension / 2f - 0.75.dp.toPx(), style = Stroke(1.2.dp.toPx()))
                                                }
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (d != null) {
                                            val numAlpha = when {
                                                !inMonth -> 0.28f
                                                focused || isToday -> 1f
                                                past -> 0.50f
                                                else -> 0.88f
                                            }
                                            BasicText(
                                                d.date.dayOfMonth.toString(),
                                                style = numStyle,
                                                maxLines = 1,
                                                softWrap = false,
                                                color = { (if (isToday) night.accent() else night.t1()).scaled(numAlpha) },
                                            )
                                        }
                                    }
                                    if (cellItems.size > maxChips) {
                                        BasicText(
                                            "+${cellItems.size - maxChips}",
                                            style = moreStyle,
                                            maxLines = 1,
                                            softWrap = false,
                                            color = { night.t2().scaled(if (inMonth) 0.85f else 0.4f) },
                                        )
                                    }
                                }
                                for (ev in cellItems.take(maxChips)) {
                                    val barAlpha = when {
                                        !inMonth -> 0.30f
                                        past && !focused -> 0.45f
                                        else -> 0.90f
                                    }
                                    Box(
                                        Modifier
                                            .fillMaxWidth()
                                            .drawBehind {
                                                val accent = if (ev.secondaryColor) night.amber() else night.accent()
                                                val cr = 4.dp.toPx()
                                                drawRoundRect(accent.copy(alpha = 0.14f * barAlpha), cornerRadius = CornerRadius(cr, cr))
                                                drawRoundRect(
                                                    accent.copy(alpha = 0.85f * barAlpha),
                                                    topLeft = Offset.Zero,
                                                    size = Size(2.dp.toPx(), size.height),
                                                    cornerRadius = CornerRadius(1.dp.toPx(), 1.dp.toPx()),
                                                )
                                            }
                                            .padding(start = 5.dp, end = 3.dp, top = 1.dp, bottom = 1.dp),
                                    ) {
                                        BasicText(
                                            ev.title,
                                            style = chipStyle,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            color = { night.t1().scaled(barAlpha) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.width(12.dp))
        Box(Modifier.fillMaxHeight().width(1.dp).padding(vertical = 8.dp).background(Color.White.copy(alpha = 0.10f)))
        Spacer(Modifier.width(14.dp))
        MonthDayPreview(
            day = selectedDay,
            todayDate = todayDate,
            nowMs = nowMs,
            use24h = use24h,
            night = night,
            modifier = Modifier.width(248.dp).fillMaxHeight(),
        )
    }
}

@Composable
private fun MonthDayPreview(
    day: CalDay?,
    todayDate: LocalDate,
    nowMs: Long,
    use24h: Boolean,
    night: NightUi,
    modifier: Modifier = Modifier,
) {
    val headStyle = remember { textStyle(17.sp, TEXT_PRIMARY, lineHeight = 22.sp).copy(fontWeight = FontWeight.SemiBold) }
    val subStyle = remember { textStyle(12.sp, TEXT_SECONDARY, lineHeight = 16.sp) }
    val timeStyle = remember { textStyle(12.sp, TEXT_SECONDARY, lineHeight = 16.sp, tabular = true).copy(fontWeight = FontWeight.SemiBold) }
    val titleStyle = remember { textStyle(13.5.sp, TEXT_PRIMARY, lineHeight = 17.sp) }

    Column(modifier.padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (day == null) return@Column
        val isToday = day.date == todayDate
        val count = day.allDay.size + day.timed.size
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicText(
                MonthDayHeadFmt.format(day.date),
                style = headStyle,
                maxLines = 1,
                softWrap = false,
                color = { if (isToday) night.accent() else night.t1() },
            )
            if (isToday) {
                Box(
                    Modifier
                        .drawBehind {
                            val r = size.height / 2f
                            drawRoundRect(night.accent().copy(alpha = 0.22f), cornerRadius = CornerRadius(r, r))
                        }
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    BasicText("Today", style = subStyle.copy(fontWeight = FontWeight.SemiBold), color = { night.accent() })
                }
            }
        }
        if (day.allDay.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                for (a in day.allDay.take(2)) AllDayChip(a, night)
            }
        }
        if (count == 0) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                BasicText(CAL_AG_EMPTY, style = textStyle(14.sp, TEXT_SECONDARY, lineHeight = 18.sp), color = { night.t2() })
            }
        } else {
            val maxVisible = if (day.allDay.isNotEmpty()) 6 else 7
            Column(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (ev in day.timed.take(maxVisible)) {
                    val past = ev.endMs <= nowMs && !isToday
                    val a = if (past) 0.55f else 0.94f
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .drawBehind {
                                val accent = if (ev.secondaryColor) night.amber() else night.accent()
                                val cr = 10.dp.toPx()
                                drawRoundRect(Color.White.copy(alpha = 0.055f), cornerRadius = CornerRadius(cr, cr))
                                drawRoundRect(
                                    accent.copy(alpha = 0.85f * a),
                                    topLeft = Offset(0f, 6.dp.toPx()),
                                    size = Size(2.5.dp.toPx(), (size.height - 12.dp.toPx()).coerceAtLeast(4f)),
                                    cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
                                )
                            }
                            .padding(start = 10.dp, end = 10.dp, top = 6.dp, bottom = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BasicText(
                            fmtMs(ev.startMs, use24h),
                            style = timeStyle,
                            maxLines = 1,
                            softWrap = false,
                            color = { (if (ev.secondaryColor) night.amber() else night.accent()).scaled(a) },
                        )
                        BasicText(
                            ev.title,
                            style = titleStyle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = { night.t1().scaled(a) },
                        )
                    }
                }
                if (day.timed.size > maxVisible) {
                    BasicText(
                        "+${day.timed.size - maxVisible} more \u00B7 Select to open",
                        style = subStyle,
                        maxLines = 1,
                        color = { night.t2() },
                    )
                }
            }
        }
    }
}

@Composable
private fun WeekHeader(days: List<CalDay>, todayCol: Int, focusCol: Int, nowMs: Long, night: NightUi) {
    val labelStyle = textStyle(CAL_WK_HEAD_LABEL_SP, TEXT_SECONDARY, lineHeight = 14.sp, letterSpacing = 0.9.sp).copy(fontWeight = FontWeight.SemiBold)
    val dateStyle = textStyle(CAL_WK_HEAD_DATE_SP, TEXT_PRIMARY, lineHeight = 22.sp, tabular = true).copy(fontWeight = FontWeight.SemiBold)
    Row(Modifier.fillMaxWidth().padding(horizontal = CAL_WK_PAD_H)) {
        Spacer(Modifier.width(CAL_AG_AXIS_WIDTH))
        days.forEachIndexed { c, d ->
            val today = c == todayCol
            val past = d.endMs <= nowMs && !today
            Column(
                Modifier
                    .weight(1f).height(CAL_WK_HEAD_HEIGHT)
                    .graphicsLayer { alpha = if (past) 0.5f else 1f }
                    .drawBehind {
                        if (!today) return@drawBehind
                        val c1 = night.accent()
                        val r = 12.dp.toPx()
                        drawRoundRect(Brush.verticalGradient(listOf(c1.scaled(0.22f), c1.scaled(0.07f))), size = Size(size.width, size.height), cornerRadius = CornerRadius(r, r))
                    },
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                BasicText(
                    WeekdayFmt.format(d.date).uppercase(Locale.US), style = labelStyle, maxLines = 1,
                    color = { if (today) night.accent() else if (c == focusCol) night.t1() else night.t2() },
                )
                BasicText(d.date.dayOfMonth.toString(), style = dateStyle, maxLines = 1, color = { if (today) night.accent() else night.t1().scaled(0.88f) })
            }
        }
    }
}

@Composable
private fun WeekAllDay(days: List<CalDay>, night: NightUi) {
    Row(Modifier.fillMaxWidth().height(CAL_WK_ALLDAY_HEIGHT).padding(start = CAL_WK_PAD_H, end = CAL_WK_PAD_H, top = 3.dp)) {
        Spacer(Modifier.width(CAL_AG_AXIS_WIDTH))
        days.forEach { d ->
            Box(Modifier.weight(1f).padding(horizontal = 2.dp)) {
                d.allDay.firstOrNull()?.let { o ->
                    Box(
                        Modifier
                            .fillMaxWidth().height(22.dp)
                            .drawBehind {
                                val r = size.height / 2f
                                drawRoundRect(Color.White.copy(alpha = 0.07f), cornerRadius = CornerRadius(r, r))
                                val i = 0.5.dp.toPx()
                                drawRoundRect(Color.White.copy(alpha = 0.12f), Offset(i, i), Size(size.width - 2 * i, size.height - 2 * i), CornerRadius(r - i, r - i), style = Stroke(2 * i))
                                val bar = if (o.secondaryColor) night.amber() else night.accent()
                                drawRoundRect(bar.scaled(0.9f), Offset(5.dp.toPx(), 5.dp.toPx()), Size(2.dp.toPx(), size.height - 10.dp.toPx()), CornerRadius(1.dp.toPx()))
                            }
                            .padding(start = 12.dp, end = 6.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        BasicText(o.title, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, style = textStyle(12.sp, TEXT_PRIMARY, lineHeight = 15.sp), color = { night.t1().scaled(0.85f) })
                    }
                }
            }
        }
    }
}

@Composable
private fun WeekCard(img: ImageBitmap, o: CalOcc, night: NightUi, modifier: Modifier) {
    val density = LocalDensity.current.density
    Box(
        modifier
            .width(CAL_WK_CARD_WIDTH)
            .height((img.height / density).dp)
            .glassPane(20.dp, SET_SHEET_FILL, base = { night.sheetBg() }, baseAlpha = 0.97f)
            .drawBehind {
                val bar = if (o.secondaryColor) night.amber() else night.accent()
                drawRoundRect(bar, Offset(9.dp.toPx(), 12.dp.toPx()), Size(3.dp.toPx(), size.height - 24.dp.toPx()), CornerRadius(1.5.dp.toPx()))
                drawImage(img)
            },
    )
}

private fun CalOcc.timeRange(use24h: Boolean) = "${fmtMs(startMs, use24h)} \u2013 ${fmtMs(endMs, use24h)}"

@Composable
private fun AllDayChip(o: CalOcc, night: NightUi) {
    Row(
        Modifier
            .height(CAL_AG_CHIP_HEIGHT)
            .widthIn(max = CAL_AG_CHIP_MAX_WIDTH)
            .drawBehind {
                val r = size.height / 2f
                drawRoundRect(Color.White.copy(alpha = 0.07f), cornerRadius = CornerRadius(r, r))
                val i = 0.5.dp.toPx()
                drawRoundRect(Color.White.copy(alpha = 0.12f), Offset(i, i), Size(size.width - 2 * i, size.height - 2 * i), CornerRadius(r - i, r - i), style = Stroke(2 * i))
                val bar = if (o.secondaryColor) night.amber() else night.accent()
                drawRoundRect(bar.scaled(0.9f), Offset(6.dp.toPx(), 6.dp.toPx()), Size(2.dp.toPx(), size.height - 12.dp.toPx()), CornerRadius(1.dp.toPx()))
            }
            .padding(start = 16.dp, end = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(
            "ALL DAY", maxLines = 1, softWrap = false, color = { night.t2() },
            style = textStyle(10.5.sp, TEXT_SECONDARY, lineHeight = 16.sp, letterSpacing = 0.7.sp).copy(fontWeight = FontWeight.SemiBold),
        )
        BasicText(
            o.title, modifier = Modifier.weight(1f, fill = false), maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
            style = textStyle(13.sp, TEXT_PRIMARY, lineHeight = 16.sp), color = { night.t1().scaled(0.85f) },
        )
    }
}

private fun detailStatus(o: CalOcc, day: CalDay?, nowMs: Long, isToday: Boolean): Pair<String, Boolean> = when {
    isToday && o.endMs <= nowMs -> "Ended" to true
    isToday && o.startMs <= nowMs -> (if (o.endMs - nowMs < 60_000L) CAL_ENDING_NOW_TEXT else "In progress \u00B7 ${longMin(((o.endMs - nowMs) / 60_000L).coerceAtLeast(0))} left") to false
    isToday -> "Starts in ${longMin(((o.startMs - nowMs + 59_999L) / 60_000L))}" to false
    day != null && day.endMs <= nowMs -> "Ended" to true
    else -> "Upcoming" to true
}

private class PaneImg(val stamp: Int, val img: ImageBitmap)

private class PaneImages {
    val map = androidx.compose.runtime.mutableStateMapOf<String, PaneImg>()
    fun get(o: CalOcc, tag: Char): PaneImg? = map[occKey(o, tag)]
}

private fun occKey(o: CalOcc, tag: Char) = "$tag|${o.startMs}|${o.endMs}|${o.source}|${o.title}"

private fun argbA(c: Int, k: Float) = android.graphics.Color.argb((android.graphics.Color.alpha(c) * k).toInt().coerceIn(0, 255), android.graphics.Color.red(c), android.graphics.Color.green(c), android.graphics.Color.blue(c))

private fun drawTextBlock(c: android.graphics.Canvas, text: String, paint: android.text.TextPaint, x: Float, y: Float, w: Int, lineH: Float, maxLines: Int): Float {
    if (maxLines <= 0 || w <= 0 || text.isEmpty()) return 0f
    val l = android.text.StaticLayout.Builder.obtain(text, 0, text.length, paint, w)
        .setMaxLines(maxLines).setEllipsize(android.text.TextUtils.TruncateAt.END).setIncludePad(false).build()
    val fm = paint.fontMetrics
    val glyphH = fm.descent - fm.ascent
    for (i in 0 until l.lineCount) {
        val target = y + i * lineH + (lineH - glyphH) / 2f - fm.ascent
        c.save()
        c.clipRect(x - 4f, y + i * lineH, x + w + 4f, y + (i + 1) * lineH)
        c.translate(x, target - l.getLineBaseline(i))
        l.draw(c)
        c.restore()
    }
    return l.lineCount * lineH
}

private class PaneColors(val t1: Int, val t2: Int, val accent: Int)

private fun textPaint(face: android.graphics.Typeface, sizeSp: Float, sp: Float, color: Int, letterSpacingSp: Float = 0f, tabular: Boolean = false) =
    android.text.TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = face; textSize = sizeSp * sp; this.color = color
        if (letterSpacingSp != 0f) letterSpacing = letterSpacingSp / sizeSp
        if (tabular) fontFeatureSettings = "tnum"
    }

private fun renderDetail(
    ctx: android.content.Context, o: CalOcc, day: CalDay?, nowMs: Long, isToday: Boolean, use24h: Boolean, wPx: Int, hPx: Int, density: Float, fontScale: Float, col: PaneColors,
): ImageBitmap {
    val med = GridFonts.medium(ctx)
    val semi = GridFonts.semibold(ctx)
    val sp = density * fontScale
    val bmp = android.graphics.Bitmap.createBitmap(wPx, hPx, android.graphics.Bitmap.Config.ARGB_8888)
    val c = android.graphics.Canvas(bmp)
    val left = CAL_AG_DETAIL_PAD_START.value * density
    val w = (wPx - left - CAL_AG_DETAIL_PAD_END.value * density).toInt()
    val gap = CAL_AG_DETAIL_GAP.value * density
    val bottom = hPx - 8f * density
    var y = 6f * density
    val (status, dim) = detailStatus(o, day, nowMs, isToday)
    y += drawTextBlock(c, status.uppercase(Locale.US), textPaint(semi, 12f, sp, if (dim) col.t2 else col.accent, 0.8f), left, y, w, 16f * sp, 1) + gap
    y += drawTextBlock(c, o.title, textPaint(semi, CAL_AG_DETAIL_TITLE_SP.value, sp, col.t1, -0.2f), left, y, w, 28f * sp, 2) + gap
    val mins = (o.endMs - o.startMs) / 60_000L
    y += drawTextBlock(c, if (mins > 0) "${o.timeRange(use24h)} \u00B7 ${longMin(mins)}" else fmtMs(o.startMs, use24h), textPaint(med, CAL_AG_DETAIL_TIME_SP.value, sp, argbA(col.t1, 0.82f), 0f, true), left, y, w, 22f * sp, 1) + gap
    run {
        val p = textPaint(semi, 11.5f, sp, argbA(col.t1, 0.62f), 0.7f)
        val label = o.source.uppercase(Locale.US)
        val tw = p.measureText(label)
        val bw = tw + 18f * density
        val bh = 16f * sp + 4f * density
        val r = bh / 2f
        val fill = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = argbA(0xFFFFFFFF.toInt(), 0.05f) }
        c.drawRoundRect(left, y, left + bw, y + bh, r, r, fill)
        val i = 0.5f * density
        val ring = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = argbA(0xFFFFFFFF.toInt(), 0.16f); style = android.graphics.Paint.Style.STROKE; strokeWidth = 2 * i }
        c.drawRoundRect(left + i, y + i, left + bw - i, y + bh - i, r - i, r - i, ring)
        drawTextBlock(c, label, p, left + 9f * density, y + 2f * density, tw.toInt() + 2, 16f * sp, 1)
        y += bh + gap
    }
    val label = textPaint(semi, CAL_AG_DETAIL_LABEL_SP.value, sp, col.t2, 0.8f)
    val value = textPaint(med, CAL_AG_DETAIL_VALUE_SP.value, sp, argbA(col.t1, 0.85f))
    o.location?.let { loc ->
        y += drawTextBlock(c, "LOCATION", label, left, y, w, 14f * sp, 1) + 2f * density
        y += drawTextBlock(c, loc, value, left, y, w, 20f * sp, 2) + gap
    }
    o.organizer?.let { org ->
        y += drawTextBlock(c, "ORGANIZER", label, left, y, w, 14f * sp, 1) + 2f * density
        y += drawTextBlock(c, org, value, left, y, w, 20f * sp, 1) + gap
    }
    o.notes?.let { n ->
        val lineH = (CAL_NOTES_SP.value + 4f) * sp
        val fit = ((bottom - y - 14f * sp - 2f * density) / lineH).toInt()
        val lines = minOf(CAL_NOTES_MAX_LINES, fit)
        if (lines > 0) {
            y += drawTextBlock(c, "NOTES", label, left, y, w, 14f * sp, 1) + 2f * density
            drawTextBlock(c, n, textPaint(med, CAL_NOTES_SP.value, sp, argbA(col.t1, CAL_NOTES_ALPHA)), left, y, w, lineH, lines)
        }
    }
    return bmp.asImageBitmap()
}

private fun renderCard(ctx: android.content.Context, o: CalOcc, day: CalDay, today: LocalDate, use24h: Boolean, density: Float, fontScale: Float, col: PaneColors): ImageBitmap {
    val med = GridFonts.medium(ctx)
    val semi = GridFonts.semibold(ctx)
    val sp = density * fontScale
    val wPx = (CAL_WK_CARD_WIDTH.value * density).toInt()
    val left = 20f * density
    val w = (wPx - left - 14f * density).toInt()
    val gap = 3f * density
    fun pass(c: android.graphics.Canvas?): Float {
        val cv = c ?: android.graphics.Canvas(android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888))
        var y = 12f * density
        y += drawTextBlock(cv, dayTitle(day.date, today).uppercase(Locale.US), textPaint(semi, 11f, sp, col.t2, 0.8f), left, y, w, 14f * sp, 1) + gap
        y += drawTextBlock(cv, o.title, textPaint(semi, 16f, sp, col.t1), left, y, w, 20f * sp, 2) + gap
        val mins = (o.endMs - o.startMs) / 60_000L
        y += drawTextBlock(cv, if (mins > 0) "${o.timeRange(use24h)} \u00B7 ${longMin(mins)}" else fmtMs(o.startMs, use24h), textPaint(med, 13f, sp, argbA(col.t1, 0.8f), 0f, true), left, y, w, 17f * sp, 1)
        o.location?.let { y += gap + drawTextBlock(cv, it, textPaint(med, 13f, sp, col.t2), left, y, w, 17f * sp, 1) }
        return y + 13f * density
    }
    val h = Math.ceil(pass(null).toDouble()).toInt().coerceAtLeast(1)
    val bmp = android.graphics.Bitmap.createBitmap(wPx, h, android.graphics.Bitmap.Config.ARGB_8888)
    pass(android.graphics.Canvas(bmp))
    return bmp.asImageBitmap()
}

@Composable
private fun DetailPane(o: CalOcc?, images: PaneImages, onSize: (androidx.compose.ui.unit.IntSize) -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .onSizeChanged(onSize)
            .drawBehind {
                drawRect(Color.White.copy(alpha = 0.08f), Offset.Zero, Size(1.dp.toPx(), size.height))
                o?.let { images.get(it, 'd') }?.let { drawImage(it.img) }
            },
    )
}

object GridFonts {
    @Volatile private var med: android.graphics.Typeface? = null
    @Volatile private var semi: android.graphics.Typeface? = null

    fun warm(ctx: android.content.Context) {
        if (med == null) med = ctx.resources.getFont(R.font.inter_medium)
        if (semi == null) semi = ctx.resources.getFont(R.font.inter_semibold)
    }
    fun medium(ctx: android.content.Context): android.graphics.Typeface { warm(ctx); return med ?: android.graphics.Typeface.DEFAULT }
    fun semibold(ctx: android.content.Context): android.graphics.Typeface { warm(ctx); return semi ?: android.graphics.Typeface.DEFAULT_BOLD }
}

private class BlockSpec(val o: CalOcc, val x: Float, val y: Float, val w: Float, val h: Float, val lanes: Int, val col: Int, val idx: Int)

private class GridModel(
    val widthDp: Float, val heightDp: Float, val axisDp: Float, val cols: Int, val colW: Float, val compact: Boolean,
    val layout: DayLayout, val ticks: List<Int>, val blocks: List<BlockSpec>,
)

private fun ticksOf(l: DayLayout): List<Int> = (ceil(l.x0 / 30f).toInt() * 30..l.x1 step 30).toList()

private fun dayModelOf(day: CalDay, layout: DayLayout, widthDp: Float): GridModel {
    val axis = CAL_AG_AXIS_WIDTH.value
    val colW = widthDp - axis
    val blocks = day.timed.mapIndexed { i, o ->
        val n = day.laneCount[i].coerceAtLeast(1)
        val lw = colW / n
        BlockSpec(o, axis + lw * day.lane[i] + 1f, layout.tops[i], lw - 3f, layout.heights[i], n, 0, i)
    }
    return GridModel(widthDp, layout.heightDp, axis, 1, colW, false, layout, ticksOf(layout), blocks)
}

private fun weekModelOf(days: List<CalDay>, wl: WeekLayout, widthDp: Float): GridModel {
    val axis = CAL_AG_AXIS_WIDTH.value
    val colW = (widthDp - axis) / days.size
    val blocks = ArrayList<BlockSpec>()
    days.forEachIndexed { c, d ->
        d.timed.forEachIndexed { i, o ->
            val n = d.laneCount[i].coerceAtLeast(1)
            val lw = colW / n
            blocks.add(BlockSpec(o, axis + colW * c + lw * d.lane[i] + 2f, wl.tops[c][i], lw - 4f, wl.heights[c][i], n, c, i))
        }
    }
    return GridModel(widthDp, wl.axis.heightDp, axis, days.size, colW, true, wl.axis, ticksOf(wl.axis), blocks)
}

private class BlockText(val title: android.text.StaticLayout, val titleDx: Float, val titleDy: Float, val time: android.text.StaticLayout?, val timeDx: Float, val timeDy: Float)

private fun buildTexts(ctx: android.content.Context, model: GridModel, use24h: Boolean, density: Float, fontScale: Float): List<BlockText> {
    val face = GridFonts.medium(ctx)
    val titleSp = (if (model.compact) CAL_WK_BLOCK_TITLE_SP else CAL_AG_BLOCK_TITLE_SP).value
    val timeSp = (if (model.compact) CAL_WK_BLOCK_TIME_SP else CAL_AG_BLOCK_TIME_SP).value
    val tp = android.text.TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { typeface = face; textSize = titleSp * density * fontScale }
    val mp = android.text.TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { typeface = face; textSize = timeSp * density * fontScale; fontFeatureSettings = "tnum" }
    fun layout(text: String, paint: android.text.TextPaint, width: Int, lines: Int) =
        android.text.StaticLayout.Builder.obtain(text, 0, text.length, paint, width.coerceAtLeast(1))
            .setMaxLines(lines).setEllipsize(android.text.TextUtils.TruncateAt.END).setIncludePad(false).build()
    return model.blocks.map { b ->
        val padL = 15f * density
        val avail = (b.w * density - padL - 9f * density).toInt()
        val range = b.o.timeRange(use24h)
        if (b.h >= CAL_AG_BLOCK_TALL.value) {
            val title = layout(b.o.title, tp, avail, if (b.h >= CAL_AG_BLOCK_TITLE2.value) 2 else 1)
            val time = layout(range, mp, avail, 1)
            val ty = 5f * density
            BlockText(title, padL, ty, time, padL, ty + title.height + density)
        } else {
            val timeW = if (b.lanes == 1) mp.measureText(range) else 0f
            val titleAvail = avail - (if (b.lanes == 1) (timeW + 8f * density).toInt() else 0)
            val title = layout(b.o.title, tp, titleAvail, 1)
            val time = if (b.lanes == 1) layout(range, mp, timeW.toInt() + 2, 1) else null
            val hPx = b.h * density
            BlockText(title, padL, (hPx - title.height) / 2f, time, padL + title.getLineWidth(0) + 8f * density, (hPx - (time?.height ?: 0)) / 2f)
        }
    }
}

private fun renderTextBitmap(
    ctx: android.content.Context, model: GridModel, texts: List<BlockText>, use24h: Boolean, density: Float, fontScale: Float,
    nowMs: Long, nowMin: Int, nowIn: Boolean, t1: Int, t2: Int,
): ImageBitmap {
    val w = ceil(model.widthDp * density).toInt().coerceAtLeast(1)
    val h = ceil(model.heightDp * density).toInt().coerceAtLeast(1)
    val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
    val nc = android.graphics.Canvas(bmp)
    val hour = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        typeface = GridFonts.medium(ctx); textAlign = android.graphics.Paint.Align.RIGHT
        textSize = CAL_AG_HOUR_SP.value * density * fontScale; fontFeatureSettings = "tnum"; color = t2
    }
    val fm = hour.fontMetrics
    val layout = model.layout
    for (t in model.ticks) {
        if (t % 60 != 0) continue
        if (nowIn && abs(t - nowMin) * layout.ppm < 11f) continue
        val h24 = (t / 60) % 24
        val label = if (use24h) "%02d".format(h24) else (h24 % 12).let { if (it == 0) 12 else it }.toString()
        nc.drawText(label, (model.axisDp - 10f) * density, layout.y(t.toFloat()) * density - (fm.ascent + fm.descent) / 2f, hour)
    }
    fun withAlpha(c: Int, k: Float) = android.graphics.Color.argb((android.graphics.Color.alpha(c) * k).toInt(), android.graphics.Color.red(c), android.graphics.Color.green(c), android.graphics.Color.blue(c))
    model.blocks.forEachIndexed { bi, b ->
        val bt = texts.getOrNull(bi) ?: return@forEachIndexed
        val k = if (b.o.endMs <= nowMs) CAL_AG_PAST_ALPHA else 1f
        val bx = b.x * density
        val by = b.y * density
        bt.title.paint.color = withAlpha(t1, k)
        nc.save(); nc.translate(bx + bt.titleDx, by + bt.titleDy); bt.title.draw(nc); nc.restore()
        bt.time?.let { tl ->
            tl.paint.color = withAlpha(t2, k)
            nc.save(); nc.translate(bx + bt.timeDx, by + bt.timeDy); tl.draw(nc); nc.restore()
        }
    }
    return bmp.asImageBitmap()
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawBlockGlass(b: BlockSpec, past: Boolean, cur: Boolean, focused: Boolean, night: NightUi) {
    val d = density
    val k = if (past) (if (focused) CAL_AG_PAST_FOCUS_ALPHA else CAL_AG_PAST_ALPHA) else 1f
    val tl = Offset(b.x * d, b.y * d)
    val sz = Size(b.w * d, b.h * d)
    val rad = CAL_AG_BLOCK_CORNER.toPx()
    val cr = CornerRadius(rad, rad)
    val c = night.accent()
    val fill: Brush = when {
        cur && focused -> Brush.verticalGradient(listOf(c.scaled(0.32f), c.scaled(0.14f)), tl.y, tl.y + sz.height)
        cur -> Brush.verticalGradient(listOf(c.scaled(0.26f), c.scaled(0.10f)), tl.y, tl.y + sz.height)
        focused -> Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.22f), Color.White.copy(alpha = 0.09f), Color.White.copy(alpha = 0.12f)), tl.y, tl.y + sz.height)
        else -> Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.12f), Color.White.copy(alpha = 0.05f)), tl.y, tl.y + sz.height)
    }
    drawRoundRect(fill, tl, sz, cr, alpha = k)
    val i = 0.625.dp.toPx()
    val rTl = Offset(tl.x + i, tl.y + i)
    val rSz = Size(sz.width - 2 * i, sz.height - 2 * i)
    val rCr = CornerRadius(rad - i, rad - i)
    if (cur) drawRoundRect(c.scaled(0.5f * k), rTl, rSz, rCr, style = Stroke(2 * i))
    if (focused) {
        val rim = Brush.linearGradient(
            colorStops = Array(RIM_POS.size) { RIM_POS[it] to Color.White.copy(alpha = PILL_RIM_ALPHA[it]) },
            start = tl, end = Offset(tl.x + sz.width, tl.y + sz.height),
        )
        drawRoundRect(rim, rTl, rSz, rCr, alpha = k, style = Stroke(2 * i))
    } else if (!cur) {
        drawRoundRect(Color.White.copy(alpha = 0.07f * k), rTl, rSz, rCr, style = Stroke(2 * i))
    }
    val barInset = (if (b.h < 40f) 4.dp else 6.dp).toPx()
    val bar = if (b.o.secondaryColor) night.amber() else c
    drawRoundRect(bar.scaled(0.9f * k), Offset(tl.x + 5.dp.toPx(), tl.y + barInset), Size(2.dp.toPx(), sz.height - 2 * barInset), CornerRadius(1.dp.toPx()))
}

@Composable
private fun GridCanvas(model: GridModel, nowMs: Long, use24h: Boolean, todayCol: Int, focusCol: Int, focusIdx: Int, night: NightUi, modifier: Modifier) {
    val ctx = androidx.compose.ui.platform.LocalContext.current.applicationContext
    val dens = LocalDensity.current
    val nowMin = if (todayCol >= 0) localMinutes(nowMs, ZoneId.systemDefault()) else -1
    val nowIn = nowMin in model.layout.x0..model.layout.x1
    val t1 = night.t1().toArgb()
    val t2 = night.t2().toArgb()
    val minuteKey = nowMs / 60_000L
    var textBmp by remember(model, use24h) { mutableStateOf<ImageBitmap?>(null) }
    val layoutsCache = remember(model, use24h) { arrayOfNulls<List<BlockText>>(1) }
    LaunchedEffect(model, minuteKey, t1, t2, use24h) {
        textBmp = withContext(Dispatchers.Default) {
            val tx = layoutsCache[0] ?: buildTexts(ctx, model, use24h, dens.density, dens.fontScale).also { layoutsCache[0] = it }
            renderTextBitmap(ctx, model, tx, use24h, dens.density, dens.fontScale, nowMs, nowMin, nowIn, t1, t2)
        }
    }
    val nowPaint = remember(dens.density) {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            typeface = GridFonts.semibold(ctx); textAlign = android.graphics.Paint.Align.RIGHT
            textSize = CAL_AG_NOW_SP.value * dens.density * dens.fontScale; fontFeatureSettings = "tnum"
        }
    }
    val nowLabel = if (nowIn) fmtMs(nowMs, use24h) else ""
    val density = dens.density
    val hl = remember(model) { SpringHL() }
    val hlSprite = HlSprites.get(HlStyles.BLOCK, density)
    val focusBlock = if (focusIdx < 0) null else model.blocks.firstOrNull { it.col == focusCol && it.idx == focusIdx }
    LaunchedEffect(model, focusBlock) {
        val b = focusBlock
        if (b == null) { hl.fadeTo(0f, HL_FADE_MS); return@LaunchedEffect }
        hl.mul = if (b.o.endMs <= nowMs) CAL_AG_PAST_FOCUS_ALPHA else 1f
        if (!hl.placed) { hl.snap(b.x * density, b.y * density, b.w * density, b.h * density); hl.a.snapTo(1f) }
        else coroutineScope {
            launch { hl.fadeTo(1f, HL_FADE_MS) }
            hl.moveTo(b.x * density, b.y * density, b.w * density, b.h * density)
        }
    }
    Box(modifier.fillMaxWidth().height(model.heightDp.dp)) {
        Spacer(
            Modifier.fillMaxSize().graphicsLayer { }.drawBehind {
                val d = density
                val ax = model.axisDp * d
                val cw = model.colW * d
                val layout = model.layout
                if (model.cols > 1 && todayCol in 0 until model.cols) {
                    val c = night.accent()
                    drawRect(Brush.verticalGradient(listOf(c.scaled(0.09f), c.scaled(0.03f))), Offset(ax + cw * todayCol, 0f), Size(cw, size.height))
                }
                for (t in model.ticks) {
                    val a = if (t % 60 == 0) CAL_AG_HOUR_LINE_ALPHA else CAL_AG_HALF_LINE_ALPHA
                    drawRect(Color.White.copy(alpha = a), Offset(ax, layout.y(t.toFloat()) * d), Size(size.width - ax, 1.dp.toPx()))
                }
                if (model.cols > 1) for (c in 0..model.cols) drawRect(Color.White.copy(alpha = 0.06f), Offset(ax + cw * c, 0f), Size(1.dp.toPx(), size.height))
                model.blocks.forEach { b -> drawBlockGlass(b, b.o.endMs <= nowMs, b.o.startMs <= nowMs && nowMs < b.o.endMs, false, night) }
            },
        )
        Spacer(Modifier.fillMaxSize().graphicsLayer { }.drawBehind { drawSpringHL(hl, hlSprite) })
        Spacer(
            Modifier.fillMaxSize().graphicsLayer { }.drawBehind {
                val d = density
                val ax = model.axisDp * d
                val cw = model.colW * d
                val layout = model.layout
                textBmp?.let { drawImage(it) }
                if (nowIn) {
                    val c = night.accent()
                    val y = layout.y(nowMin.toFloat()) * d
                    val x0 = if (model.cols > 1) ax + cw * todayCol else ax
                    val x1 = if (model.cols > 1) x0 + cw else size.width
                    drawRect(c.scaled(0.9f), Offset(x0, y - 0.75.dp.toPx()), Size(x1 - x0, 1.5.dp.toPx()))
                    drawCircle(c.scaled(0.3f), 8.dp.toPx(), Offset(x0, y))
                    drawCircle(c, 4.dp.toPx(), Offset(x0, y))
                    drawIntoCanvas { canvas ->
                        nowPaint.color = c.toArgb()
                        val fm = nowPaint.fontMetrics
                        canvas.nativeCanvas.drawText(nowLabel, ax - 6.dp.toPx(), y - (fm.ascent + fm.descent) / 2f, nowPaint)
                    }
                }
            },
        )
    }
}
