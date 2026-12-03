package com.clearway.tv

import android.content.Context
import android.util.Log
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

enum class NightStage { DAY, EARLY, DEEP }

class NightUi(
    private val wDay: State<Float>,
    private val wEarly: State<Float>,
    private val wDeep: State<Float>,
    val earlyStyle: NightStyle,
    val deepStyle: NightStyle,
    private val stageState: State<NightStage>,
) {
    val stage: NightStage get() = stageState.value

    private val e = nightDim(earlyStyle)
    private val d = nightDim(deepStyle)

    fun a1(): Float {
        val s = wDay.value + wEarly.value
        return if (s < 1e-3f) 1f else (wEarly.value / s).coerceIn(0f, 1f)
    }

    fun a2(): Float {
        val s = wDay.value + wEarly.value + wDeep.value
        return if (s < 1e-3f) 0f else (wDeep.value / s).coerceIn(0f, 1f)
    }

    private fun f(day: Float, early: Float?, deep: Float?, a1: Float, a2: Float): Float {
        val mid = day + ((early ?: day) - day) * a1
        return mid + ((deep ?: day) - mid) * a2
    }

    private fun c(day: Color, early: Color?, deep: Color?, a1: Float, a2: Float): Color =
        lerp(lerp(day, early ?: day, a1), deep ?: day, a2)

    fun blendKey(): Int {
        val n = CLOCK_NIGHT_BLEND_STEPS
        return (a1() * n).roundToInt() * (n + 1) + (a2() * n).roundToInt()
    }

    fun t1AtKey(key: Int): Color {
        val n = CLOCK_NIGHT_BLEND_STEPS
        return c(TEXT_PRIMARY, e?.t1, d?.t1, key / (n + 1) / n.toFloat(), key % (n + 1) / n.toFloat())
    }

    fun t1(): Color = c(TEXT_PRIMARY, e?.t1, d?.t1, a1(), a2())
    fun t2(): Color = c(TEXT_SECONDARY, e?.t2, d?.t2, a1(), a2())
    private fun stageAccent(style: NightStyle, p: ThemePalette): Color? = when (style) {
        NightStyle.DARKER -> p.darker.accent
        NightStyle.DARKEST -> p.darkest.accent
        else -> nightDim(style)?.accent
    }

    fun accent(): Color {
        val p = Theme.palette
        return c(p.day.accent, stageAccent(earlyStyle, p), stageAccent(deepStyle, p), a1(), a2())
    }
    fun photoDim(): Float {
        fun dim(s: NightStyle) = when (s) { NightStyle.DARKER -> PHOTO_DIM_DARKER; NightStyle.DARKEST -> PHOTO_DIM_DARKEST; else -> 1f }
        return f(1f, dim(earlyStyle), dim(deepStyle), a1(), a2())
    }
    fun photoDimAtKey(key: Int): Float {
        val n = CLOCK_NIGHT_BLEND_STEPS
        fun dim(s: NightStyle) = when (s) { NightStyle.DARKER -> PHOTO_DIM_DARKER; NightStyle.DARKEST -> PHOTO_DIM_DARKEST; else -> 1f }
        return f(1f, dim(earlyStyle), dim(deepStyle), key / (n + 1) / n.toFloat(), key % (n + 1) / n.toFloat())
    }
    fun dockGlassAlpha(): Float = f(1f, e?.dockGlass, d?.dockGlass, a1(), a2())
    fun bouncerBaseAlpha(): Float = f(BOUNCER_ALPHA, e?.bouncerAlpha, d?.bouncerAlpha, a1(), a2())
}

val LocalNight = compositionLocalOf<NightUi> { error("NightUi not provided") }

object NightSchedule {
    class Plan(val stage: NightStage, val nextMs: Long, val source: String)

    private val fmt = DateTimeFormatter.ofPattern("MMM d HH:mm")
    fun fmt(ms: Long): String = fmt.format(LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), ZoneId.systemDefault()))

    private class DayState(val isNight: Boolean, val nextMs: Long, val source: String)

    private fun dayState(sun: Sun?, nowMs: Long): DayState {
        if (sun != null) {
            val events = (sun.sunrise.map { it to false } + sun.sunset.map { it to true }).sortedBy { it.first }
            if (events.isNotEmpty() && nowMs >= events.first().first - 12 * 3_600_000L && nowMs < events.last().first) {
                val next = events.first { it.first > nowMs }
                return DayState(!next.second, next.first, "sun")
            }
        }
        val zone = ZoneId.systemDefault()
        val now = LocalDateTime.ofInstant(Instant.ofEpochMilli(nowMs), zone)
        val t = now.toLocalTime()
        val night = t >= NIGHT_FALLBACK_START || t < NIGHT_FALLBACK_END
        val today: LocalDate = now.toLocalDate()
        val next = when {
            !night -> today.atTime(NIGHT_FALLBACK_START)
            t >= NIGHT_FALLBACK_START -> today.plusDays(1).atTime(NIGHT_FALLBACK_END)
            else -> today.atTime(NIGHT_FALLBACK_END)
        }
        return DayState(night, next.atZone(zone).toInstant().toEpochMilli(), "fallback")
    }

    fun plan(sun: Sun?, nowMs: Long): Plan {
        val ds = dayState(sun, nowMs)
        val zone = ZoneId.systemDefault()
        val now = LocalDateTime.ofInstant(Instant.ofEpochMilli(nowMs), zone)
        val t = now.toLocalTime()
        val deepStart = Prefs.nightDeepStart
        val deepEnd = Prefs.nightDeepEnd
        val deep = if (deepStart > deepEnd) t >= deepStart || t < deepEnd
        else t >= deepStart && t < deepEnd
        val stage = when {
            !ds.isNight -> NightStage.DAY
            deep -> NightStage.DEEP
            else -> NightStage.EARLY
        }
        val today = now.toLocalDate()
        val boundaries = listOf(today, today.plusDays(1)).flatMap { listOf(it.atTime(deepStart), it.atTime(deepEnd)) }
            .map { it.atZone(zone).toInstant().toEpochMilli() }
            .filter { it > nowMs }
        return Plan(stage, minOf(ds.nextMs, boundaries.min()), ds.source)
    }

    private var memo: Plan? = null
    private var memoKey: Triple<Int, java.time.LocalTime, java.time.LocalTime>? = null
    private var memoFrom = 0L

    fun planCached(context: Context, nowMs: Long): Plan {
        val key = Triple(WeatherRepo.sunVersion, Prefs.nightDeepStart, Prefs.nightDeepEnd)
        val m = memo
        if (m != null && key == memoKey && nowMs >= memoFrom && nowMs < m.nextMs) return m
        val sun = WeatherRepo.cachedSun(context)
        val p = plan(sun, nowMs)
        Log.i(
            "Clearway",
            "[night] schedule source=${p.source} sunrise=${sun?.sunrise?.map { fmt(it) }} " +
                "sunset=${sun?.sunset?.map { fmt(it) }} schedule=${p.stage} next=${fmt(p.nextMs)}",
        )
        memo = p; memoKey = key; memoFrom = nowMs
        return p
    }
}

fun stageBgSpec(stage: NightStage, cw: Colorway = Theme.colorway): BgSpec = bgSpec(cw, stage)

fun stageBase(stage: NightStage, cw: Colorway = Theme.colorway): Color =
    if (stage == NightStage.DAY) Theme.paletteOf(cw).base else stageBgSpec(stage, cw).let { lerp(it.top, it.bottom, 0.5f) }

fun currentNightStage(context: Context): NightStage =
    NightSchedule.planCached(context, System.currentTimeMillis()).stage

@Composable
fun rememberNight(resumeTick: Int, visible: Boolean): NightUi {
    val context = LocalContext.current
    val stageState = remember {
        val s = currentNightStage(context)
        Log.i("Clearway", "[night] start stage=$s snap")
        mutableStateOf(s)
    }
    var stage by stageState
    val sunVersion = WeatherRepo.sunVersion
    val deepStart = Prefs.nightDeepStart
    val deepEnd = Prefs.nightDeepEnd

    val wDay = remember { Animatable(if (stage == NightStage.DAY) 1f else 0f) }
    val wEarly = remember { Animatable(if (stage == NightStage.EARLY) 1f else 0f) }
    val wDeep = remember { Animatable(if (stage == NightStage.DEEP) 1f else 0f) }
    val visibleNow by rememberUpdatedState(visible)
    val handledTick = remember { intArrayOf(resumeTick) }

    LaunchedEffect(resumeTick, sunVersion, deepStart, deepEnd) {
        var snap = handledTick[0] != resumeTick   // coming back to Clearway: jump to the right look, don't fade
        handledTick[0] = resumeTick
        while (true) {
            val now = System.currentTimeMillis()
            val plan = NightSchedule.planCached(context, now)
            val target = plan.stage
            val jump = snap || !visibleNow
            if (jump) {
                Log.i("Clearway", "[night] start stage=$target snap")
                wDay.snapTo(if (target == NightStage.DAY) 1f else 0f)
                wEarly.snapTo(if (target == NightStage.EARLY) 1f else 0f)
                wDeep.snapTo(if (target == NightStage.DEEP) 1f else 0f)
            } else if (target != stage) {
                Log.i("Clearway", "[night] stage=$target")
            }
            stage = target
            snap = false
            delay((plan.nextMs - now).coerceAtLeast(1_000L) + 500L)
        }
    }

    LaunchedEffect(stage) {
        suspend fun go(w: Animatable<Float, *>, on: Boolean) {
            val t = if (on) 1f else 0f
            if (w.targetValue != t) w.animateTo(t, tween(NIGHT_FADE_MS))
        }
        launch { go(wDay, stage == NightStage.DAY) }
        launch { go(wEarly, stage == NightStage.EARLY) }
        launch { go(wDeep, stage == NightStage.DEEP) }
    }
    return remember { NightUi(wDay.asState(), wEarly.asState(), wDeep.asState(), NIGHT_EARLY_STYLE, NIGHT_DEEP_STYLE, stageState) }
}
