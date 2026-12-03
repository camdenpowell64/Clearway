package com.clearway.tv

import android.util.Log
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.MonthDay
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

private class BounceState {
    var x = Float.NaN
    var y = 0f
    var vx = 0f
    var vy = 0f
    var sinceSwap = 0f
    var nextSwapAfter = randomSwapDelay()
    var speedMult = 1f
    var targetMult = 1f
    var supersonic = false
    var untilSpeedChange = randomSpeedChangeDelay()
}

private fun randomSpeedChangeDelay() =
    BOUNCER_SPEED_CHANGE_MIN_SECONDS + Random.nextFloat() * (BOUNCER_SPEED_CHANGE_MAX_SECONDS - BOUNCER_SPEED_CHANGE_MIN_SECONDS)

private fun randomCruiseMult() =
    BOUNCER_SPEED_MIN_MULT + Random.nextFloat() * (BOUNCER_SPEED_MAX_MULT - BOUNCER_SPEED_MIN_MULT)

private fun BounceState.nextSpeed() {
    if (supersonic) {
        supersonic = false
        targetMult = randomCruiseMult()
        untilSpeedChange = randomSpeedChangeDelay()
    } else if (Random.nextFloat() < BOUNCER_SUPERSONIC_CHANCE) {
        supersonic = true
        targetMult = BOUNCER_SUPERSONIC_MULT
        untilSpeedChange = BOUNCER_SUPERSONIC_SECONDS
    } else {
        targetMult = randomCruiseMult()
        untilSpeedChange = randomSpeedChangeDelay()
    }
}

enum class BouncerSource { CHEAT, SEASONAL, LAST_INPUT, DEFAULT }

object BouncerInfo {
    private var dayEpoch by mutableLongStateOf(LocalDate.now().toEpochDay())

    fun refreshDay() {
        dayEpoch = LocalDate.now().toEpochDay()
    }

    val seasonName: String?
        get() {
            val md = MonthDay.from(LocalDate.ofEpochDay(dayEpoch))
            if (md == UserConfig.birthdayMonthDay) return "birthday"
            return BOUNCER_SEASONS.firstOrNull { !md.isBefore(it.start) && !md.isAfter(it.end) }?.name
        }

    val source: BouncerSource
        get() = when {
            Prefs.cheatTheme -> BouncerSource.CHEAT
            Prefs.seasonalBouncer && seasonName != null -> BouncerSource.SEASONAL
            Prefs.bouncerFollowsInput && Prefs.lastInputId != null -> BouncerSource.LAST_INPUT
            else -> BouncerSource.DEFAULT
        }

    val cornerCount: Int get() = Prefs.cornerCount

    var celebrationTick by mutableIntStateOf(0)
        private set

    fun onCornerHit() {
        Prefs.cornerCount += 1
        celebrationTick++
        Log.i("Clearway", "[bouncer] corner hit #${Prefs.cornerCount}")
    }
}

private fun randomSwapDelay() =
    BOUNCER_SWAP_MIN_SECONDS + Random.nextFloat() * (BOUNCER_SWAP_MAX_SECONDS - BOUNCER_SWAP_MIN_SECONDS)

@Composable
private fun bouncerArt(): TileIconArt {
    val context = LocalContext.current
    val default = TileIconArt.VectorRes(BOUNCER_ICONS.first())
    val tilesVersion = UserConfig.tilesVersion
    val customVersion = TileIcons.customIconsVersion
    return when (BouncerInfo.source) {
        BouncerSource.CHEAT -> TileIconArt.VectorRes(BOUNCER_CHEAT_ICON)
        BouncerSource.SEASONAL -> BOUNCER_SEASON_ICONS[BouncerInfo.seasonName]?.let { TileIconArt.VectorRes(it) } ?: default
        BouncerSource.LAST_INPUT -> {
            val id = Prefs.lastInputId
            remember(id, tilesVersion, customVersion) {
                val tile = UserConfig.dockTiles.firstOrNull { t ->
                    when (val a = t.action) {
                        is TileAction.Hdmi -> InputSwitcher.resolveInputId(context, a) == id
                        is TileAction.App -> "app:${a.packageName}" == id
                        TileAction.OpenApps, TileAction.OpenSettings -> false
                    }
                }
                tile?.let { TileIcons.resolve(context, it.iconKey, it.action) }
            } ?: default
        }
        BouncerSource.DEFAULT -> default
    }
}

@Composable
fun Bouncer(active: Boolean, baseAlpha: () -> Float = { BOUNCER_ALPHA }, tint: () -> Color = { Theme.palette.day.accent }, modifier: Modifier = Modifier) {
    if (!Prefs.bouncerEnabled || BOUNCER_ICONS.isEmpty() || Theme.photo != null) return

    val density = LocalDensity.current
    val sizePx = with(density) { BOUNCER_SIZE_DP.dp.toPx() }
    val speedPx = with(density) { BOUNCER_SPEED_DP.dp.toPx() }
    val cornerSlopPx = with(density) { 8.dp.toPx() }

    val art = bouncerArt()
    val bouncerCtx = LocalContext.current
    val appBmp = remember(art) {
        if (art is TileIconArt.AppBitmap) art.bitmap ?: TileIcons.loadAppIconBitmap(bouncerCtx, art.packageName) else null
    }
    val painter: Painter = when (art) {
        is TileIconArt.VectorRes -> painterResource(art.resId)
        is TileIconArt.CustomBitmap -> remember(art.cacheKey) { BitmapPainter(art.bitmap.asImageBitmap()) }
        is TileIconArt.AppBitmap -> if (appBmp != null) remember(art.cacheKey, appBmp) { BitmapPainter(appBmp.asImageBitmap()) } else painterResource(R.drawable.ic_cw_apps)
    }
    val iconSize = run {
        val s = painter.intrinsicSize
        val longest = max(s.width, s.height).coerceAtLeast(1f)
        Size(sizePx * s.width / longest, sizePx * s.height / longest)
    }

    var area by remember { mutableStateOf(IntSize.Zero) }
    val state = remember { BounceState() }
    var position by remember { mutableStateOf(Offset.Zero) }
    val flash = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()

    fun cornerFlash() {
        BouncerInfo.onCornerHit()
        scope.launch {
            flash.snapTo(1f)
            flash.animateTo(0f, tween(durationMillis = 1800))
        }
    }

    LaunchedEffect(active, area, art) {
        if (!active || area == IntSize.Zero) return@LaunchedEffect
        if (state.x.isNaN()) {
            val maxX = area.width - iconSize.width
            val maxY = area.height - iconSize.height
            if (maxX <= 0f || maxY <= 0f) return@LaunchedEffect
            state.x = Random.nextFloat() * maxX
            state.y = Random.nextFloat() * maxY
            val angle = Math.toRadians(30.0 + Random.nextDouble() * 30.0)
            state.vx = (speedPx * cos(angle)).toFloat() * if (Random.nextBoolean()) 1 else -1
            state.vy = (speedPx * sin(angle)).toFloat() * if (Random.nextBoolean()) 1 else -1
        }
        var last = withFrameNanos { it }
        while (isActive) {
            val now = withFrameNanos { it }
            val dt = ((now - last) / 1_000_000_000f).coerceAtMost(0.05f)
            last = now
            state.sinceSwap += dt
            state.untilSpeedChange -= dt
            if (state.untilSpeedChange <= 0f) state.nextSpeed()
            val rate = if (state.supersonic) 3f else 0.8f
            state.speedMult += (state.targetMult - state.speedMult) * (1f - exp(-rate * dt))

            val maxX = (area.width - iconSize.width).coerceAtLeast(0f)
            val maxY = (area.height - iconSize.height).coerceAtLeast(0f)
            state.x = state.x.coerceIn(0f, maxX)
            state.y = state.y.coerceIn(0f, maxY)

            state.x += state.vx * state.speedMult * dt
            state.y += state.vy * state.speedMult * dt
            var hitX = false
            var hitY = false
            if (state.x <= 0f) { state.x = 0f; state.vx = abs(state.vx); hitX = true }
            if (state.x >= maxX) { state.x = maxX; state.vx = -abs(state.vx); hitX = true }
            if (state.y <= 0f) { state.y = 0f; state.vy = abs(state.vy); hitY = true }
            if (state.y >= maxY) { state.y = maxY; state.vy = -abs(state.vy); hitY = true }

            if (hitX || hitY) {
                val nearX = state.x < cornerSlopPx || state.x > maxX - cornerSlopPx
                val nearY = state.y < cornerSlopPx || state.y > maxY - cornerSlopPx
                if (nearX && nearY) cornerFlash()
            }
            position = Offset(state.x, state.y)
        }
    }

    if (Prefs.lensEnabled) {
        val context = LocalContext.current
        val sprite = remember(art, iconSize) {
            val w = iconSize.width.roundToInt().coerceAtLeast(1)
            val h = iconSize.height.roundToInt().coerceAtLeast(1)
            when (art) {
                is TileIconArt.VectorRes -> Lensing.spriteBitmap(context, art.resId, w, h)
                is TileIconArt.CustomBitmap -> Lensing.spriteBitmap(art.bitmap, w, h)
                is TileIconArt.AppBitmap -> if (appBmp != null) Lensing.spriteBitmap(appBmp, w, h) else Lensing.spriteBitmap(context, R.drawable.ic_cw_apps, w, h)
            }
        }
        val lensing = remember { Lensing(density.density) }
        Box(
            modifier
                .fillMaxSize()
                .onSizeChanged { area = it }
                .graphicsLayer { }
                .drawBehind {
                    val a = baseAlpha() + (BOUNCER_FLASH_ALPHA - BOUNCER_ALPHA) * flash.value
                    val p = position
                    if (state.x.isNaN()) return@drawBehind
                    lensing.draw(drawContext.canvas.nativeCanvas, sprite, p.x, p.y, a, size.width, tint().toArgb())
                },
        )
        return
    }

    Box(modifier.fillMaxSize().onSizeChanged { area = it }) {
        Crossfade(
            targetState = art,
            animationSpec = tween(durationMillis = 700),
            label = "bouncerIcon",
            modifier = Modifier
                .size(
                    width = with(density) { iconSize.width.toDp() },
                    height = with(density) { iconSize.height.toDp() },
                )
                .graphicsLayer {
                    translationX = position.x
                    translationY = position.y
                    alpha = baseAlpha() + (BOUNCER_FLASH_ALPHA - BOUNCER_ALPHA) * flash.value
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                },
        ) {
            Image(
                painter = painter,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                colorFilter = ColorFilter.tint(Theme.palette.day.accent),
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}
