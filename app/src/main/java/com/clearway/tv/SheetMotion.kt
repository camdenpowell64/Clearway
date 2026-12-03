package com.clearway.tv

import android.graphics.RectF
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.IdentityHashMap
import kotlin.math.roundToInt

object SheetOrigins {
    var apps by mutableStateOf<RectF?>(null)
    var settings by mutableStateOf<RectF?>(null)
    var appsFocused by mutableStateOf(false)
    var settingsFocused by mutableStateOf(false)
}

object SheetMotion {
    var settled by mutableStateOf(false)
    var coverProgress by mutableFloatStateOf(0f)
        private set
    @Volatile var lastKeyMs = 0L
    var keys by mutableIntStateOf(0)

    private val activeCovers = IdentityHashMap<SheetWarm, Float>()

    fun updateCover(owner: SheetWarm, value: Float) {
        val v = value.coerceIn(0f, 1f)
        if (v <= 0.001f) activeCovers.remove(owner) else activeCovers[owner] = v
        var maxV = 0f
        for (c in activeCovers.values) if (c > maxV) maxV = c
        if (kotlin.math.abs(coverProgress - maxV) > 0.0005f || maxV == 0f || maxV == 1f) {
            coverProgress = maxV
        }
    }

    suspend fun awaitQuiet(ms: Long) {
        while (true) {
            val wait = ms - (android.os.SystemClock.uptimeMillis() - lastKeyMs)
            if (wait <= 0) return
            delay(wait + 10)
        }
    }
}

class SheetWarm {
    var session by mutableIntStateOf(0)
        private set
    var composed = false
    var variant = 0
        private set
    var stampMin = nowMin()
        private set
    var predicted = 0

    private fun nowMin() = System.currentTimeMillis() / 60_000L

    fun onOpen(v: Int) {
        bump(v)
    }

    fun bump(v: Int) {
        variant = v
        stampMin = nowMin()
        composed = false
        session++
    }
}

private val EaseOut = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
private val EaseIn = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)
private const val SHEET_BLOOM_OPEN_MS = 210
private const val SHEET_BLOOM_CLOSE_MS = 160

@Composable
fun SheetReveal(
    open: Boolean,
    @Suppress("UNUSED_PARAMETER") warm: Boolean,
    state: SheetWarm,
    origin: () -> RectF?,
    left: Dp,
    top: Dp,
    width: Dp,
    height: Dp,
    @Suppress("UNUSED_PARAMETER") corner: Dp,
    content: @Composable (active: State<Boolean>) -> Unit,
) {
    val reveal = SHEET_OPEN_ANIM == SheetOpenAnim.REVEAL
    val density = LocalDensity.current.density
    val p = remember { Animatable(0f) }
    var wasOpen by remember { mutableStateOf(false) }
    var visible by remember { mutableStateOf(false) }
    val sheetPx = remember(density, left, top, width, height) {
        android.graphics.Rect(
            (left.value * density).roundToInt(),
            (top.value * density).roundToInt(),
            ((left + width).value * density).roundToInt(),
            ((top + height).value * density).roundToInt(),
        )
    }
    val openState = rememberUpdatedState(open)

    DisposableEffect(state) {
        onDispose { SheetMotion.updateCover(state, 0f) }
    }

    LaunchedEffect(open) {
        if (open) {
            wasOpen = true
            visible = true
            if (reveal) {
                SheetMotion.settled = false
                if (p.value <= 0.001f) {
                    withFrameNanos { }
                }
                val start = SheetMotion.keys
                val watcher = launch {
                    snapshotFlow { SheetMotion.keys }.first { it != start }
                    p.snapTo(1f)
                    SheetMotion.updateCover(state, 1f)
                }
                p.animateTo(1f, tween(SHEET_BLOOM_OPEN_MS, easing = EaseOut)) {
                    SheetMotion.updateCover(state, value)
                }
                watcher.cancel()
                SheetMotion.updateCover(state, 1f)
            } else {
                p.snapTo(1f)
                SheetMotion.updateCover(state, 1f)
            }
            SheetMotion.settled = true
        } else if (wasOpen) {
            wasOpen = false
            if (!anySheetOpen()) SheetMotion.settled = false
            if (reveal) {
                p.animateTo(0f, tween(SHEET_BLOOM_CLOSE_MS, easing = EaseIn)) {
                    SheetMotion.updateCover(state, value)
                }
                SheetMotion.updateCover(state, 0f)
            } else {
                p.snapTo(0f)
                SheetMotion.updateCover(state, 0f)
            }
            visible = false
        }
    }

    if (!open && !visible) return
    val active = remember { derivedStateOf { openState.value } }
    val maxGlidePx = 18f * density

    Box(
        Modifier.fillMaxSize()
            .graphicsLayer {
                val v = p.value
                alpha = v
                compositingStrategy = CompositingStrategy.ModulateAlpha
                val sc = 0.94f + 0.06f * v
                scaleX = sc
                scaleY = sc
                if (v < 0.999f) {
                    val o = origin()
                    if (o != null) {
                        val dx = (o.centerX() - sheetPx.exactCenterX()).coerceIn(-maxGlidePx, maxGlidePx)
                        val dy = (o.centerY() - sheetPx.exactCenterY()).coerceIn(-maxGlidePx, maxGlidePx)
                        translationX = dx * (1f - v)
                        translationY = dy * (1f - v)
                    } else {
                        translationX = 0f
                        translationY = 0f
                    }
                } else {
                    translationX = 0f
                    translationY = 0f
                }
                if (size.width > 0f && size.height > 0f) {
                    transformOrigin = TransformOrigin(
                        (sheetPx.exactCenterX() / size.width).coerceIn(0f, 1f),
                        (sheetPx.exactCenterY() / size.height).coerceIn(0f, 1f),
                    )
                }
            },
    ) { content(active) }
}

fun Modifier.sheetPane(corner: Dp, night: NightUi, currentBaseAlpha: Float, left: Dp = 0.dp, top: Dp = 0.dp): Modifier {
    if (SHEET_STYLE == SheetStyle.CURRENT) return glassPane(corner, SET_SHEET_FILL, base = { night.sheetBg() }, baseAlpha = currentBaseAlpha)
    val dark = SHEET_STYLE == SheetStyle.CLEAR_GLASS_DARK
    return if (Theme.photo != null) {
        sheetRim(left, top, corner, night).glassPane(
            corner, SHEET_GLASS_FILL,
            base = { Color.Black },
            baseAlpha = if (dark) SHEET_PHOTO_DARKEN_DARK else SHEET_PHOTO_DARKEN_CLEAR,
            rimScale = 0.85f,
            bottomGlowAlpha = 0.065f,
        )
    } else {
        glassPane(
            corner, SHEET_GLASS_FILL,
            base = { night.sheetBg() },
            baseAlpha = if (dark) SHEET_COLOUR_BACKING_DARK else SHEET_COLOUR_BACKING_CLEAR,
            rimScale = 0.85f,
            bottomGlowAlpha = 0.065f,
        )
    }
}

fun anySheetOpen(): Boolean =
    CalAgenda.isOpen || KeyCombos.settingsOpen || SetupState.isOpen || AppsSheetState.isOpen || WelcomeTipsState.isOpen

/** Smooth 0..1 visibility for home chrome (dock, clock, top pills, photo glass overlays) during sheet transitions. */
fun homeVisibility(): Float = (1f - SheetMotion.coverProgress * 1.65f).coerceIn(0f, 1f)

fun sheetAnimatingOrOpen(): Boolean = anySheetOpen() || SheetMotion.coverProgress > 0.001f

fun sheetCoversHome(): Boolean = homeVisibility() <= 0.001f

val SheetHasScrim: Boolean get() = SHEET_STYLE == SheetStyle.CURRENT

suspend fun awaitActive(active: State<Boolean>) {
    snapshotFlow { active.value }.first { it }
}
