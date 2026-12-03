package com.clearway.tv

import android.graphics.RectF
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

object SheetOrigins {
    var apps by mutableStateOf<RectF?>(null)
    var settings by mutableStateOf<RectF?>(null)
    var appsFocused by mutableStateOf(false)
    var settingsFocused by mutableStateOf(false)
}

object SheetMotion {
    var settled by mutableStateOf(false)
    @Volatile var lastKeyMs = 0L
    var keys by mutableIntStateOf(0)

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
    var snap by mutableStateOf<ImageBitmap?>(null)

    private fun nowMin() = System.currentTimeMillis() / 60_000L
    private var used = false

    fun onOpen(v: Int) {
        if (!(SHEET_PRECOMPOSE && composed && !used && variant == v && stampMin == nowMin())) bump(v)
        used = true
    }

    fun bump(v: Int) {
        variant = v; stampMin = nowMin(); composed = false; used = false; snap = null; session++
    }
}

private val EaseOut = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
private val EaseIn = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)

@Composable
fun SheetReveal(
    open: Boolean, warm: Boolean, state: SheetWarm, origin: () -> RectF?,
    left: Dp, top: Dp, width: Dp, height: Dp, corner: Dp, content: @Composable (active: State<Boolean>) -> Unit,
) {
    val reveal = SHEET_OPEN_ANIM == SheetOpenAnim.REVEAL
    val density = LocalDensity.current.density
    val p = remember { Animatable(0f) }
    var wasOpen by remember { mutableStateOf(false) }
    var warmReady by remember { mutableStateOf(false) }
    val layer = rememberGraphicsLayer()
    var captureReq by remember { mutableIntStateOf(0) }
    val recorded = remember { intArrayOf(0) }
    var pictureMode by remember { mutableStateOf(false) }
    var bloomMode by remember { mutableStateOf(false) }
    var liveOn by remember { mutableStateOf(false) }
    val sheetPx = remember(density, left, top, width, height) {
        android.graphics.Rect(
            (left.value * density).roundToInt(), (top.value * density).roundToInt(),
            ((left + width).value * density).roundToInt(), ((top + height).value * density).roundToInt(),
        )
    }
    val openState = rememberUpdatedState(open)
    val night = LocalNight.current
    var gen by remember { mutableIntStateOf(0) }

    LaunchedEffect(Unit) {
        snapshotFlow { Triple(PhotoBg.cur, PhotoBg.nxt == null, night.blendKey() * 31 + Theme.colorway.id.hashCode()) }.collect {
            state.snap = null
            gen++
        }
    }

    LaunchedEffect(warm) {
        if (!SHEET_PRECOMPOSE) return@LaunchedEffect
        if (warm) { SheetMotion.awaitQuiet(SHEET_PRECOMPOSE_QUIET_MS); warmReady = true }
        else { delay(SHEET_PRECOMPOSE_KEEP_MS); warmReady = false; state.snap = null }
    }
    val minute by rememberMinuteMs()
    LaunchedEffect(open, minute) {
        if (open || !SHEET_PRECOMPOSE || !state.composed) return@LaunchedEffect
        snapshotFlow { p.value }.first { it <= 0.001f }
        SheetMotion.awaitQuiet(SHEET_PRECOMPOSE_QUIET_MS)
        if (!open && state.composed) state.bump(state.predicted)
    }
    LaunchedEffect(state.session, warmReady, open, gen) {
        if (!reveal || !warmReady || open || state.snap != null) return@LaunchedEffect
        snapshotFlow { PhotoBg.nxt }.first { it == null }
        delay(SHEET_SNAP_SETTLE_MS)
        SheetMotion.awaitQuiet(SHEET_PRECOMPOSE_QUIET_MS)
        snapshotFlow { SheetRim.busy }.first { it == 0 }
        if (!state.composed || openState.value) return@LaunchedEffect
        captureReq++
        repeat(2) { withFrameNanos { } }
        val cap = layer.toImageBitmap()
        val tex = withContext(Dispatchers.Default) { gpuCopy(cap) }
        state.snap = tex
    }
    LaunchedEffect(open) {
        if (open) {
            wasOpen = true
            if (reveal && state.snap != null) {
                pictureMode = true
                bloomMode = false
                SheetMotion.settled = false
                val start = SheetMotion.keys
                val watcher = launch { snapshotFlow { SheetMotion.keys }.first { it != start }; p.snapTo(1f) }
                p.animateTo(1f, tween(SHEET_OPEN_MS, easing = EaseOut))
                watcher.cancel()
                pictureMode = false
                liveOn = true
            } else if (reveal) {
                bloomMode = true
                liveOn = true
                SheetMotion.settled = false
                p.snapTo(0f)
                val start = SheetMotion.keys
                val watcher = launch { snapshotFlow { SheetMotion.keys }.first { it != start }; p.snapTo(1f) }
                p.animateTo(1f, tween(200, easing = EaseOut))
                watcher.cancel()
                bloomMode = false
            } else {
                p.snapTo(1f)
                liveOn = true
            }
            SheetMotion.settled = true
        } else if (wasOpen) {
            wasOpen = false
            if (!anySheetOpen()) SheetMotion.settled = false
            if (reveal && SHEET_CLOSE_WITH_PICTURE && state.snap != null) {
                bloomMode = false
                pictureMode = true; liveOn = false
                p.animateTo(0f, tween(SHEET_CLOSE_MS, easing = EaseIn))
                pictureMode = false
            } else if (reveal) {
                bloomMode = true
                p.animateTo(0f, tween(150, easing = EaseIn))
                bloomMode = false
                liveOn = false
            } else { liveOn = false; p.snapTo(0f) }
        }
    }
    val shown by remember(open) { derivedStateOf { open || liveOn || ((pictureMode || bloomMode) && p.value > 0.001f) } }
    if (!shown && !warmReady) return
    val active = remember { derivedStateOf { liveOn && openState.value } }
    Box(
        Modifier.fillMaxSize()
            .graphicsLayer {
                translationX = if (liveOn) 0f else -HIDDEN_X
                if (liveOn && bloomMode) {
                    val v = p.value
                    alpha = v
                    val sc = 0.95f + 0.05f * v
                    scaleX = sc
                    scaleY = sc
                    if (size.width > 0f && size.height > 0f) {
                        transformOrigin = TransformOrigin(
                            (sheetPx.exactCenterX() / size.width).coerceIn(0f, 1f),
                            (sheetPx.exactCenterY() / size.height).coerceIn(0f, 1f),
                        )
                    }
                } else {
                    alpha = 1f
                    scaleX = 1f
                    scaleY = 1f
                }
            }
            .drawWithContent {
                if (reveal) {
                    val req = captureReq
                    if (req != recorded[0]) {
                        recorded[0] = req
                        val rootW = size.width
                        layer.record(IntSize(sheetPx.width(), sheetPx.height())) {
                            drawSheetBackdrop(sheetPx, rootW, night)
                            translate(-sheetPx.left.toFloat(), -sheetPx.top.toFloat()) { this@drawWithContent.drawContent() }
                        }
                    }
                }
                drawContent()
            },
    ) { content(active) }
    if (reveal) {
        val snap = state.snap
        if (snap != null && pictureMode) PictureReveal(snap, p, origin, sheetPx, corner.value * density)
        else if (snap != null && !open) PicturePrewarm(snap, sheetPx)
    }
}

private fun picturePaint(snap: ImageBitmap) =
    android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG).apply {
        shader = android.graphics.BitmapShader(snap.asAndroidBitmap(), android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP)
    }

private fun DrawScope.drawSheetBackdrop(sheet: android.graphics.Rect, rootW: Float, night: NightUi) {
    val w = size.width.roundToInt()
    val h = size.height.roundToInt()
    fun region(img: ImageBitmap, alpha: Float) {
        val k = img.width / rootW
        drawImage(
            img, IntOffset((sheet.left * k).roundToInt(), (sheet.top * k).roundToInt()), IntSize((w * k).roundToInt(), (h * k).roundToInt()),
            IntOffset.Zero, IntSize(w, h), alpha = alpha, filterQuality = FilterQuality.None,
        )
    }
    val photo = if (Theme.photo != null) PhotoBg.cur else null
    if (photo != null) {
        region(photo.image, 1f)
        val dim = night.photoDim()
        if (dim < 0.999f) drawRect(Color.Black, alpha = 1f - dim)
        return
    }
    val cw = Theme.colorway
    val a1 = night.a1()
    val a2 = night.a2()
    drawRect(Theme.palette.base)
    BackgroundCache.get(cw.id, NightStage.DAY)?.let { region(it, 1f) }
    if (a2 < 0.999f && a1 > 0.001f) { BackgroundCache.get(cw.id, NightStage.EARLY)?.let { region(it, a1) } ?: drawRect(stageBase(NightStage.EARLY, cw), alpha = a1) }
    if (a2 > 0.001f) { BackgroundCache.get(cw.id, NightStage.DEEP)?.let { region(it, a2) } ?: drawRect(stageBase(NightStage.DEEP, cw), alpha = a2) }
}

@Composable
private fun PicturePrewarm(snap: ImageBitmap, sheet: android.graphics.Rect) {
    var frames by remember(snap) { mutableIntStateOf(0) }
    LaunchedEffect(snap) { repeat(3) { withFrameNanos { }; frames++ } }
    if (frames >= 3) return
    val paint = remember(snap) { picturePaint(snap) }
    Canvas(Modifier.fillMaxSize()) {
        drawIntoCanvas { it.nativeCanvas.drawRoundRect(sheet.left + 40f, sheet.top + 40f, sheet.left + 44f, sheet.top + 44f, 1f, 1f, paint) }
    }
}

private fun gpuCopy(cap: ImageBitmap): ImageBitmap {
    val sw = cap.asAndroidBitmap().copy(android.graphics.Bitmap.Config.ARGB_8888, false)
    val hw = sw.copy(android.graphics.Bitmap.Config.HARDWARE, false) ?: sw
    hw.prepareToDraw()
    return hw.asImageBitmap()
}

@Composable
private fun PictureReveal(snap: ImageBitmap, p: Animatable<Float, *>, origin: () -> RectF?, sheet: android.graphics.Rect, corner: Float) {
    val paint = remember(snap) { picturePaint(snap) }
    val shader = remember(paint) { paint.shader }
    val rim = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { style = android.graphics.Paint.Style.STROKE; color = android.graphics.Color.WHITE } }
    val rect = remember { RectF() }
    val rimRect = remember { RectF() }
    val m = remember { android.graphics.Matrix() }
    Canvas(Modifier.fillMaxSize()) {
        val v = p.value
        if (v >= 1f) return@Canvas
        val o = origin() ?: RectF(sheet.exactCenterX() - 20f, sheet.exactCenterY() - 20f, sheet.exactCenterX() + 20f, sheet.exactCenterY() + 20f)
        fun mix(a: Float, c: Float) = a + (c - a) * v
        rect.set(mix(o.left, sheet.left.toFloat()), mix(o.top, sheet.top.toFloat()), mix(o.right, sheet.right.toFloat()), mix(o.bottom, sheet.bottom.toFloat()))
        val cr = mix(minOf(o.width(), o.height()) / 2f, corner)
        val sc = SHEET_REVEAL_START_SCALE + (1f - SHEET_REVEAL_START_SCALE) * v
        m.setScale(sc, sc)
        m.postTranslate(rect.centerX() - sc * sheet.width() / 2f, rect.centerY() - sc * sheet.height() / 2f)
        shader.setLocalMatrix(m)
        paint.shader = shader
        val sw = SHEET_REVEAL_RIM_DP * density
        rim.strokeWidth = sw
        rim.alpha = (SHEET_REVEAL_RIM_ALPHA * (1f - v) * 255f + 0.5f).toInt()
        rimRect.set(rect.left + sw / 2f, rect.top + sw / 2f, rect.right - sw / 2f, rect.bottom - sw / 2f)
        drawIntoCanvas {
            it.nativeCanvas.drawRoundRect(rect, cr, cr, paint)
            if (rim.alpha > 0) it.nativeCanvas.drawRoundRect(rimRect, cr - sw / 2f, cr - sw / 2f, rim)
        }
    }
}

private const val HIDDEN_X = 4000f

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

fun sheetCoversHome(): Boolean =
    anySheetOpen() && (SHEET_OPEN_ANIM == SheetOpenAnim.INSTANT || SheetMotion.settled)

val SheetHasScrim: Boolean get() = SHEET_STYLE == SheetStyle.CURRENT

suspend fun awaitActive(active: State<Boolean>) {
    snapshotFlow { active.value }.first { it }
}
