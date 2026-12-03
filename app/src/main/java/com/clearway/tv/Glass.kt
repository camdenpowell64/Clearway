package com.clearway.tv

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

private fun whiteStops(pos: FloatArray, alphas: FloatArray, scale: Float = 1f): Array<Pair<Float, Color>> =
    Array(pos.size) { pos[it] to Color.White.copy(alpha = alphas[it] * scale) }

private fun DrawScope.drawShadowImage(s: ShadowImage, alpha: Float = 1f, tint: Color? = null) {
    val pad = (s.padDp * density).roundToInt()
    drawImage(
        s.image,
        dstOffset = IntOffset(-pad, -pad),
        dstSize = IntSize(size.width.roundToInt() + 2 * pad, size.height.roundToInt() + 2 * pad),
        alpha = alpha,
        filterQuality = FilterQuality.Low,
        colorFilter = tint?.let { ColorFilter.tint(it) },
    )
}

fun Modifier.dockGlass(): Modifier = drawWithCache {
    val shape = RoundedCornerShape(DOCK_CORNER)
    val outline = shape.createOutline(size, layoutDirection, this)
    val path = Path().apply { addOutline(outline) }
    val w = size.width
    val h = size.height
    val fill = Brush.verticalGradient(colorStops = whiteStops(GLASS_FILL_POS, DOCK_FILL), startY = 0f, endY = h)
    val rim = Brush.linearGradient(
        colorStops = whiteStops(RIM_POS, RIM_ALPHA, DOCK_RIM_SCALE), start = Offset.Zero, end = Offset(w, h),
    )
    val rimStroke = Stroke(RIM_WIDTH.toPx() * 2f)
    val topLine = SolidColor(Color.White.copy(alpha = DOCK_TOP_LINE_ALPHA))
    val topLineSize = Size(w, TOP_LINE_HEIGHT.toPx())
    val glowH = BOTTOM_GLOW_HEIGHT.toPx()
    val bottomGlow = Brush.verticalGradient(
        0f to Color.Transparent, 1f to Color.White.copy(alpha = DOCK_BOTTOM_GLOW_ALPHA), startY = h - glowH, endY = h,
    )
    onDrawBehind {
        GlassShadows.set?.let { drawShadowImage(it.dock) }
        drawGlassFill(GLASS_FILL_POS, DOCK_FILL, DOCK_CORNER.toPx(), outline, fill)
        clipPath(path) {
            drawOutline(outline, rim, style = rimStroke)
            drawRect(topLine, Offset.Zero, topLineSize)
            drawRect(bottomGlow, Offset(0f, h - glowH), Size(w, glowH))
        }
    }
}

fun Modifier.glassPane(
    corner: Dp,
    fill: FloatArray = DOCK_FILL,
    base: (() -> Color)? = null,
    alpha: () -> Float = { 1f },
    baseAlpha: Float = SET_SHEET_BASE_ALPHA,
    rimScale: Float = DOCK_RIM_SCALE,
    bottomGlowAlpha: Float = 0f,
): Modifier = drawWithCache {
    val shape = RoundedCornerShape(corner)
    val outline = shape.createOutline(size, layoutDirection, this)
    val path = Path().apply { addOutline(outline) }
    val w = size.width
    val h = size.height
    val fillBrush = Brush.verticalGradient(colorStops = whiteStops(GLASS_FILL_POS, fill), startY = 0f, endY = h)
    val rim = Brush.linearGradient(
        colorStops = whiteStops(RIM_POS, RIM_ALPHA, rimScale), start = Offset.Zero, end = Offset(w, h),
    )
    val rimStroke = Stroke(RIM_WIDTH.toPx() * 2f)
    val topLine = SolidColor(Color.White.copy(alpha = DOCK_TOP_LINE_ALPHA))
    val topLineSize = Size(w, TOP_LINE_HEIGHT.toPx())
    val glowH = BOTTOM_GLOW_HEIGHT.toPx()
    val bottomGlow = if (bottomGlowAlpha > 0f) {
        Brush.verticalGradient(
            0f to Color.Transparent, 1f to Color.White.copy(alpha = bottomGlowAlpha), startY = h - glowH, endY = h,
        )
    } else null
    onDrawBehind {
        val k = alpha()
        if (base != null) drawOutline(outline, SolidColor(base()), alpha = baseAlpha)
        drawGlassFill(GLASS_FILL_POS, fill, corner.toPx(), outline, fillBrush, alpha = k)
        clipPath(path) {
            drawOutline(outline, rim, alpha = k, style = rimStroke)
            drawRect(topLine, Offset.Zero, topLineSize, alpha = k)
            if (bottomGlow != null) drawRect(bottomGlow, Offset(0f, h - glowH), Size(w, glowH), alpha = k)
        }
    }
}

fun Modifier.pillGlass(armed: State<Float>, accent: () -> Color): Modifier = drawWithCache {
    val shape = RoundedCornerShape(PILL_CORNER)
    val outline = shape.createOutline(size, layoutDirection, this)
    val path = Path().apply { addOutline(outline) }
    val w = size.width
    val h = size.height
    val fill = Brush.verticalGradient(colorStops = whiteStops(GLASS_FILL_POS, PILL_FILL), startY = 0f, endY = h)
    val armedC = Theme.palette.armed
    val redFill = SolidColor(armedC.copy(alpha = ARMED_FILL_ALPHA))
    val rim = Brush.linearGradient(
        colorStops = whiteStops(RIM_POS, PILL_RIM_ALPHA), start = Offset.Zero, end = Offset(w, h),
    )
    val redRim = Brush.linearGradient(
        colorStops = Array(ARMED_RIM_POS.size) { ARMED_RIM_POS[it] to armedC.copy(alpha = ARMED_RIM_ALPHA[it]) },
        start = Offset.Zero, end = Offset(w, h),
    )
    val rimStroke = Stroke(RIM_WIDTH.toPx() * 2f)
    val topLine = SolidColor(Color.White.copy(alpha = PILL_TOP_LINE_ALPHA))
    val topLineSize = Size(w, TOP_LINE_HEIGHT.toPx())
    val glowH = BOTTOM_GLOW_HEIGHT.toPx()
    val bottomGlow = Brush.verticalGradient(
        0f to Color.Transparent, 1f to Color.White.copy(alpha = PILL_BOTTOM_GLOW_ALPHA), startY = h - glowH, endY = h,
    )
    onDrawBehind {
        val a = armed.value
        GlassShadows.set?.let {
            if (a < 1f) drawShadowImage(it.glowMint, 1f - a, accent())
            if (a > 0f) drawShadowImage(it.glowRed, a, armedC)
        }
        if (a < 1f) drawGlassFill(GLASS_FILL_POS, PILL_FILL, PILL_CORNER.toPx(), outline, fill, alpha = 1f - a)
        if (a > 0f) drawOutline(outline, redFill, alpha = a)
        clipPath(path) {
            if (a < 1f) drawOutline(outline, rim, alpha = 1f - a, style = rimStroke)
            if (a > 0f) drawOutline(outline, redRim, alpha = a, style = rimStroke)
            drawRect(topLine, Offset.Zero, topLineSize)
            if (a < 1f) drawRect(bottomGlow, Offset(0f, h - glowH), Size(w, glowH), alpha = 1f - a)
        }
    }
}

class ShadowImage(val image: ImageBitmap, val padDp: Float)

class ShadowSet(
    val dockWidthDp: Float,
    val cellWidthDp: Float,
    val dock: ShadowImage,
    val glowMint: ShadowImage,
    val glowRed: ShadowImage,
)

object GlassShadows {
    var set by mutableStateOf<ShadowSet?>(null)
        private set

    fun invalidate() { set = null }

    private class Layer(val color: Int, val blurDp: Float, val offsetYDp: Float, val insetDp: Float)

    suspend fun prepare(context: Context, dockWidthDp: Float, cellWidthDp: Float) {
        val cur = set
        if (cur != null && cur.dockWidthDp == dockWidthDp && cur.cellWidthDp == cellWidthDp) return
        val density = context.resources.displayMetrics.density
        val built = withContext(Dispatchers.Default) {
            val black = android.graphics.Color.argb((255f * DOCK_SHADOW_ALPHA).roundToInt(), 0, 0, 0)
            val dockShadow = Layer(black, DOCK_SHADOW_BLUR.value, DOCK_SHADOW_OFFSET_Y.value, DOCK_SHADOW_INSET.value)
            fun glow(c: Color, alpha: Float) = Layer(c.copy(alpha = alpha).toArgb(), PILL_GLOW_BLUR.value, PILL_GLOW_OFFSET_Y.value, 0f)
            ShadowSet(
                dockWidthDp = dockWidthDp,
                cellWidthDp = cellWidthDp,
                dock = render(dockWidthDp, DOCK_HEIGHT.value, DOCK_CORNER.value, dockShadow, density),
                glowMint = render(cellWidthDp, DOCK_CELL_HEIGHT.value, PILL_CORNER.value, glow(Color.White, PILL_GLOW_ALPHA), density),
                glowRed = render(cellWidthDp, DOCK_CELL_HEIGHT.value, PILL_CORNER.value, glow(Color.White, ARMED_GLOW_ALPHA), density),
            )
        }
        set = built
    }

    private fun render(wDp: Float, hDp: Float, rDp: Float, l: Layer, density: Float): ShadowImage {
        val padDp = ceil(l.blurDp * 1.75f + abs(l.offsetYDp))
        val k = density * SHADOW_BITMAP_SCALE
        val bmp = Bitmap.createBitmap(((wDp + 2 * padDp) * k).roundToInt(), ((hDp + 2 * padDp) * k).roundToInt(), Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bmp)
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        paint.color = l.color
        paint.maskFilter = BlurMaskFilter(max(l.blurDp * k, 0.1f), BlurMaskFilter.Blur.NORMAL)
        val left = (padDp + l.insetDp) * k
        val top = (padDp + l.insetDp + l.offsetYDp) * k
        val r = (rDp - l.insetDp).coerceAtLeast(0f) * k
        canvas.drawRoundRect(left, top, left + (wDp - 2 * l.insetDp) * k, top + (hDp - 2 * l.insetDp) * k, r, r, paint)
        paint.maskFilter = null
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
        canvas.drawRoundRect(padDp * k, padDp * k, (padDp + wDp) * k, (padDp + hDp) * k, rDp * k, rDp * k, paint)
        return ShadowImage(bmp.asImageBitmap(), padDp)
    }
}
