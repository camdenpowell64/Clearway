package com.clearway.tv

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.roundToInt

class HlStyle(
    val cornerDp: Float,
    val fillPos: FloatArray, val fillAlpha: FloatArray,
    val rimDp: Float, val rimPos: FloatArray, val rimAlpha: FloatArray,
    val topLineAlpha: Float = 0f,
    val glowRings: Int = 0, val glowStepDp: Float = 0f,
)

object HlStyles {
    val TOP_PILL = HlStyle(
        CAL_PILL_HEIGHT.value / 2f, GLASS_FILL_POS, PILL_FILL, RIM_WIDTH.value, RIM_POS, PILL_RIM_ALPHA,
        PILL_TOP_LINE_ALPHA, CAL_PILL_GLOW_RINGS, CAL_PILL_GLOW_STEP.value,
    )
    val LIST_ROW = HlStyle(APPS_ROW_CORNER.value, GLASS_FILL_POS, floatArrayOf(0.22f, 0.09f, 0.12f), 1.25f, RIM_POS, PILL_RIM_ALPHA, 0.14f)
    val SETTINGS_ROW = HlStyle(SET_PILL_CORNER.value, GLASS_FILL_POS, floatArrayOf(0.22f, 0.09f, 0.12f), 1.25f, RIM_POS, PILL_RIM_ALPHA, 0.14f)
    val BLOCK = HlStyle(CAL_AG_BLOCK_CORNER.value, GLASS_FILL_POS, floatArrayOf(0.22f, 0.09f, 0.12f), 1.25f, RIM_POS, PILL_RIM_ALPHA)
    val SWITCH = HlStyle(HL_SWITCH_CORNER.value, GLASS_FILL_POS, floatArrayOf(0.22f, 0.09f, 0.12f), 1.25f, floatArrayOf(0f, 1f), floatArrayOf(0.55f, 0.55f), 0f, 4, 2.5f)
}

class HlSprite(val body: ImageBitmap, val r: Int, private val style: HlStyle, private val stepPx: Float) {
    val pad = if (style.glowRings > 0) ceil(stepPx * style.glowRings).toInt() else 0
    fun glow(): ImageBitmap? =
        if (style.glowRings == 0) null else GlassFills.glow(body.width, body.height, r, pad, stepPx, style.glowRings, PILL_GLOW_ALPHA)
}

object HlSprites {
    private const val MID = 8
    private val cache = HashMap<Pair<HlStyle, Float>, HlSprite>()

    fun prewarm(density: Float) {
        for (st in listOf(HlStyles.TOP_PILL, HlStyles.LIST_ROW, HlStyles.SETTINGS_ROW, HlStyles.BLOCK, HlStyles.SWITCH)) get(st, density).glow()
    }

    @Synchronized
    fun get(style: HlStyle, density: Float): HlSprite = cache.getOrPut(style to density) {
        val r = (style.cornerDp * density).roundToInt()
        val w = 2 * r + MID
        val h = 2 * r + MID
        val bmp = GlassFills.renderFillBitmap(w, h, r, style.fillPos, style.fillAlpha).copy(Bitmap.Config.ARGB_8888, true)
        val c = Canvas(bmp)
        val rect = RectF(0f, 0f, w.toFloat(), h.toFloat())
        c.save()
        c.clipPath(Path().apply { addRoundRect(rect, r.toFloat(), r.toFloat(), Path.Direction.CW) })
        val rimPx = style.rimDp * density
        val colors = IntArray(style.rimAlpha.size) { android.graphics.Color.argb((style.rimAlpha[it] * 255f + 0.5f).toInt(), 255, 255, 255) }
        c.drawRoundRect(
            rect, r.toFloat(), r.toFloat(),
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.style = Paint.Style.STROKE; strokeWidth = rimPx * 2f
                shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), colors, style.rimPos, Shader.TileMode.CLAMP)
            },
        )
        if (style.topLineAlpha > 0f) {
            c.drawRect(0f, 0f, w.toFloat(), TOP_LINE_HEIGHT.value * density, Paint().apply { color = android.graphics.Color.argb((style.topLineAlpha * 255f + 0.5f).toInt(), 255, 255, 255) })
        }
        c.restore()
        HlSprite(bmp.asImageBitmap(), r, style, style.glowStepDp * density)
    }
}

class SpringHL {
    val x = Animatable(0f)
    val y = Animatable(0f)
    val w = Animatable(0f)
    val h = Animatable(0f)
    val a = Animatable(0f)
    @Volatile var placed = false
    @JvmField var mul = 1f
    @JvmField var maxStretch = PILL_STRETCH_MAX

    suspend fun snap(l: Float, t: Float, wd: Float, ht: Float) {
        x.snapTo(l); y.snapTo(t); w.snapTo(wd); h.snapTo(ht)
        placed = true
    }

    suspend fun moveTo(l: Float, t: Float, wd: Float, ht: Float, snappy: Boolean = true) {
        val spec = if (snappy) spring<Float>(SHEET_HL_DAMPING, SHEET_HL_STIFFNESS, 0.25f) else spring<Float>(PILL_SPRING_DAMPING, PILL_SPRING_STIFFNESS, 0.25f)
        coroutineScope {
            launch { x.animateTo(l, spec) }
            launch { y.animateTo(t, spec) }
            launch { w.animateTo(wd, spec) }
            launch { h.animateTo(ht, spec) }
        }
    }

    fun liveRect(density: Float, out: RectF) {
        val sx = min(abs(x.velocity) / density * PILL_STRETCH_PER_SPEED, maxStretch)
        val sy = min(abs(y.velocity) / density * PILL_STRETCH_PER_SPEED, maxStretch)
        val w0 = w.value
        val h0 = h.value
        val ww = w0 * (1f + sx) * (1f - HL_CROSS_SHRINK * sy)
        val hh = h0 * (1f + sy) * (1f - HL_CROSS_SHRINK * sx)
        val cx = x.value + w0 / 2f
        val cy = y.value + h0 / 2f
        out.set(cx - ww / 2f, cy - hh / 2f, cx + ww / 2f, cy + hh / 2f)
    }

    suspend fun fadeTo(to: Float, ms: Int) { a.animateTo(to, tween(ms)) }
}

private val liveTmp = RectF()

fun DrawScope.drawSpringHL(hl: SpringHL, sprite: HlSprite, glowTint: Color? = null, alphaMul: Float = 1f) {
    val a = hl.a.value * hl.mul * alphaMul
    if (!hl.placed || a <= 0.004f) return
    hl.liveRect(density, liveTmp)
    val l = liveTmp.left.roundToInt()
    val t = liveTmp.top.roundToInt()
    val w = liveTmp.width().roundToInt()
    val h = liveTmp.height().roundToInt()
    if (w < 2 || h < 2) return
    if (glowTint != null) {
        sprite.glow()?.let {
            val p = sprite.pad
            drawNine(it, sprite.r + p, l - p, t - p, w + 2 * p, h + 2 * p, glowTint.alpha * a, ColorFilter.tint(glowTint.copy(alpha = 1f)))
        }
    }
    drawNine(sprite.body, sprite.r, l, t, w, h, a, null)
}

fun DrawScope.drawNine(img: ImageBitmap, c: Int, dx: Int, dy: Int, dw: Int, dh: Int, alpha: Float, cf: ColorFilter?) {
    val iw = img.width
    val ih = img.height
    val ce = min(c, min(dw, dh) / 2)
    if (ce <= 0) return
    val sx = intArrayOf(0, c, iw - c, iw)
    val sy = intArrayOf(0, c, ih - c, ih)
    val tx = intArrayOf(dx, dx + ce, dx + dw - ce, dx + dw)
    val ty = intArrayOf(dy, dy + ce, dy + dh - ce, dy + dh)
    for (j in 0..2) for (i in 0..2) {
        val sw = sx[i + 1] - sx[i]
        val sh = sy[j + 1] - sy[j]
        val tw = tx[i + 1] - tx[i]
        val th = ty[j + 1] - ty[j]
        if (sw <= 0 || sh <= 0 || tw <= 0 || th <= 0) continue
        drawImage(img, IntOffset(sx[i], sy[j]), IntSize(sw, sh), IntOffset(tx[i], ty[j]), IntSize(tw, th), alpha, filterQuality = FilterQuality.None, colorFilter = cf)
    }
}

object TopPills {
    var cal by mutableStateOf<RectF?>(null)
    var setup by mutableStateOf<RectF?>(null)
    val hl = SpringHL()
    @JvmField val live = RectF()
}

@Composable
fun TopPillHighlight() {
    val night = LocalNight.current
    val dens = LocalDensity.current.density
    val sprite = HlSprites.get(HlStyles.TOP_PILL, dens)
    val hl = TopPills.hl
    LaunchedEffect(Unit) { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { HlSprites.prewarm(dens) } }
    LaunchedEffect(Unit) {
        snapshotFlow {
            val c = TopPills.cal
            val s = TopPills.setup
            when {
                CalPill.focused && c != null -> c
                SetupPill.focused && s != null -> s
                else -> null
            }
        }.collectLatest { r ->
            if (r == null) {
                delay(HL_TOP_RELEASE_MS)
                hl.fadeTo(0f, FOCUS_ANIM_MS)
                return@collectLatest
            }
            coroutineScope {
                if (!hl.placed || hl.a.value < 0.02f) hl.snap(r.left, r.top, r.width(), r.height())
                launch { hl.fadeTo(1f, FOCUS_ANIM_MS) }
                hl.moveTo(r.left, r.top, r.width(), r.height())
            }
        }
    }
    Box(
        Modifier.fillMaxSize().graphicsLayer { }.drawBehind {
            drawSpringHL(hl, sprite, night.accent())
        },
    )
}
