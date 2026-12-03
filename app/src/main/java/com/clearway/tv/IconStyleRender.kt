package com.clearway.tv

import kotlinx.coroutines.asCoroutineDispatcher
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas as ACanvas
import android.graphics.Color as AColor
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

class StyledGlyph(val image: ImageBitmap, val pad: Float)

fun fittedSize(painter: Painter, bw: Float, bh: Float): Size {
    val i = painter.intrinsicSize
    if (!i.isSpecified || i.width <= 0f || i.height <= 0f) return Size(bw, bh)
    val s = min(bw / i.width, bh / i.height)
    return Size(i.width * s, i.height * s)
}

val GlyphRenderDispatcher = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
    Thread(r, "glyph-render").apply { priority = Thread.MIN_PRIORITY; isDaemon = true }
}.asCoroutineDispatcher()

fun renderStyledGlyph(painter: Painter, fit: Size, color: Color, style: IconStyle, focused: Boolean = false): StyledGlyph {
    val dw = ceil(fit.width).toInt().coerceAtLeast(1)
    val dh = ceil(fit.height).toInt().coerceAtLeast(1)
    val glass = style == IconStyle.GLASS
    val shadow = style == IconStyle.FROSTED_SHADOW || glass
    val pad = (if (shadow) ceil(ICON_SHADOW_BLUR_PX * 3 + ICON_SHADOW_DY_PX + 4f).toInt() else 4) + (if (glass) ceil(ICON_GLASS_EDGE_PX).toInt() + 2 else 0)
    val w = dw + pad * 2
    val h = dh + pad * 2

    // Opaque-white glyph mask.
    val maskImg = ImageBitmap(w, h)
    CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(maskImg), Size(w.toFloat(), h.toFloat())) {
        translate(pad.toFloat(), pad.toFloat()) {
            with(painter) { draw(fit, colorFilter = ColorFilter.tint(Color.White)) }
        }
    }
    val mask = maskImg.asAndroidBitmap()

    val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val oc = ACanvas(out)
    val bp = Paint(Paint.FILTER_BITMAP_FLAG)

    if (shadow) {
        // Blurred glyph offset down, with the glyph cut out so it never shows through the translucent fill.
        val layer = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val lc = ACanvas(layer)
        val offs = IntArray(2)
        val blurred = mask.extractAlpha(Paint().apply { maskFilter = BlurMaskFilter(ICON_SHADOW_BLUR_PX, BlurMaskFilter.Blur.NORMAL) }, offs)
        lc.drawBitmap(blurred, offs[0].toFloat(), offs[1].toFloat() + ICON_SHADOW_DY_PX,
            Paint().apply { this.color = AColor.argb((ICON_SHADOW_ALPHA * 255).toInt(), 0, 0, 0) })
        lc.drawBitmap(mask, 0f, 0f, Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT) })
        oc.drawBitmap(layer, 0f, 0f, bp)
        blurred.recycle(); layer.recycle()
    }

    // Fill: the glyph mask recoloured with a vertical alpha gradient (flat for SOFT).
    val rgb = color.toArgb() and 0x00FFFFFF
    fun a(alpha: Float) = rgb or ((alpha * 255).toInt() shl 24)
    val top = when {
        style == IconStyle.SOFT -> ICON_SOFT_ALPHA
        glass -> if (focused) ICON_GLASS_FOCUS_TOP_ALPHA else ICON_GLASS_TOP_ALPHA
        else -> ICON_FROSTED_TOP_ALPHA
    }
    val bottom = when {
        style == IconStyle.SOFT -> ICON_SOFT_ALPHA
        glass -> if (focused) ICON_GLASS_FOCUS_BOTTOM_ALPHA else ICON_GLASS_BOTTOM_ALPHA
        else -> ICON_FROSTED_BOTTOM_ALPHA
    }
    val fill = mask.copy(Bitmap.Config.ARGB_8888, true)
    ACanvas(fill).drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply {
        shader = LinearGradient(0f, pad.toFloat(), 0f, (pad + dh).toFloat(), a(top), a(bottom), Shader.TileMode.CLAMP)
        xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
    })
    oc.drawBitmap(fill, 0f, 0f, bp)
    fill.recycle()

    if (glass) {
        // As the glass clock: the glyph minus the glyph shifted by (dx, dy) is a thin edge on the opposite side. Bottom-right edge first, then the top-left highlight.
        fun edge(dx: Float, dy: Float, alpha: Float) {
            val b = mask.copy(Bitmap.Config.ARGB_8888, true)
            ACanvas(b).apply {
                drawBitmap(mask, dx, dy, Paint(Paint.FILTER_BITMAP_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT) })
                drawColor(AColor.argb((alpha * 255).toInt(), 255, 255, 255), PorterDuff.Mode.SRC_IN)
            }
            oc.drawBitmap(b, 0f, 0f, bp)
            b.recycle()
        }
        edge(-ICON_GLASS_EDGE_PX, -ICON_GLASS_EDGE_PX, ICON_GLASS_EDGE_ALPHA)
        edge(ICON_GLASS_EDGE_PX, ICON_GLASS_EDGE_PX, ICON_GLASS_HIGHLIGHT_ALPHA)
    }
    return StyledGlyph(out.asImageBitmap(), pad.toFloat())
}

/**
 * Renders a native Android TV app icon in Clearway's frosted glassy finish.
 * Uses adaptive/transparent foreground isolation when available (preserving multi-tone
 * internal details like YouTube's play button or Spotify's waves), or extracts a raised
 * glassy emblem inside a frosted squircle for full-bleed square app icons.
 */
fun renderAppGlassGlyph(source: AppIconSource, fit: Size, color: Color, focused: Boolean = false): StyledGlyph {
    val dw = ceil(fit.width).toInt().coerceAtLeast(1)
    val dh = ceil(fit.height).toInt().coerceAtLeast(1)
    val pad = ceil(ICON_SHADOW_BLUR_PX * 3 + ICON_SHADOW_DY_PX + 4f).toInt() + ceil(ICON_GLASS_EDGE_PX).toInt() + 2
    val w = dw + pad * 2
    val h = dh + pad * 2

    val srcBmp = source.adaptiveFg ?: source.fullSquare
    val scaled = Bitmap.createScaledBitmap(srcBmp, dw, dh, true)
    val srcPx = IntArray(dw * dh)
    scaled.getPixels(srcPx, 0, dw, 0, 0, dw, dh)
    if (scaled !== srcBmp) scaled.recycle()

    val maskAlpha = IntArray(w * h)
    val shadowAlpha = IntArray(w * h)

    if (source.adaptiveFg != null) {
        val lums = ArrayList<Int>(dw * dh / 2)
        for (c in srcPx) {
            val a = (c ushr 24) and 0xFF
            if (a >= 40) {
                val r = (c ushr 16) and 0xFF
                val g = (c ushr 8) and 0xFF
                val b = c and 0xFF
                lums.add(((299 * r + 587 * g + 114 * b) / 1000))
            }
        }
        lums.sort()
        val p10 = if (lums.isNotEmpty()) lums[(lums.size * 10) / 100] else 128
        val p50 = if (lums.isNotEmpty()) lums[(lums.size * 50) / 100] else 128
        val p90 = if (lums.isNotEmpty()) lums[(lums.size * 90) / 100] else 128
        val multiTone = (p90 - p10) >= 72
        val carveDark = multiTone && p50 > 95 && (p50 - p10) >= 65

        for (y in 0 until dh) {
            val srcOff = y * dw
            val dstOff = (y + pad) * w + pad
            for (x in 0 until dw) {
                val c = srcPx[srcOff + x]
                val a = (c ushr 24) and 0xFF
                if (a == 0) continue
                shadowAlpha[dstOff + x] = a
                val outA = if (!multiTone) {
                    a
                } else {
                    val r = (c ushr 16) and 0xFF
                    val g = (c ushr 8) and 0xFF
                    val b = c and 0xFF
                    val lum = (299 * r + 587 * g + 114 * b) / 1000
                    val k = if (carveDark) {
                        val t = ((lum - p10).toFloat() / (p50 - p10).coerceAtLeast(1)).coerceIn(0f, 1f)
                        0.12f + 0.88f * t
                    } else {
                        val t = ((lum - (p50 + 25)).toFloat() / (p90 - p50).coerceAtLeast(35)).coerceIn(0f, 1f)
                        0.48f + 0.52f * t
                    }
                    (a * k).roundToInt().coerceIn(0, 255)
                }
                maskAlpha[dstOff + x] = outA
            }
        }
    } else {
        // Full-bleed rounded square: sample perimeter to detect uniform background vs. complex art.
        var sumR = 0.0; var sumG = 0.0; var sumB = 0.0; var n = 0
        val sampleR = ArrayList<Int>(dw * 4)
        val sampleG = ArrayList<Int>(dw * 4)
        val sampleB = ArrayList<Int>(dw * 4)
        val inset = (min(dw, dh) * 0.14f).roundToInt().coerceAtLeast(2)
        for (y in 0 until dh) {
            val srcOff = y * dw
            for (x in 0 until dw) {
                val c = srcPx[srcOff + x]
                val a = (c ushr 24) and 0xFF
                if (a < 200) continue
                val nearEdge = x < inset || x >= dw - inset || y < inset || y >= dh - inset
                if (nearEdge) {
                    val r = (c ushr 16) and 0xFF; val g = (c ushr 8) and 0xFF; val b = c and 0xFF
                    sumR += r; sumG += g; sumB += b; n++
                    sampleR.add(r); sampleG.add(g); sampleB.add(b)
                }
            }
        }
        val bgR = if (n > 0) (sumR / n).toFloat() else 0f
        val bgG = if (n > 0) (sumG / n).toFloat() else 0f
        val bgB = if (n > 0) (sumB / n).toFloat() else 0f
        var varSum = 0.0
        for (i in 0 until n) {
            val dr = sampleR[i] - bgR; val dg = sampleG[i] - bgG; val db = sampleB[i] - bgB
            varSum += 0.30 * dr * dr + 0.59 * dg * dg + 0.11 * db * db
        }
        val spread = if (n > 0) sqrt(varSum / n).toFloat() else 999f
        val uniformBg = spread < 38f

        for (y in 0 until dh) {
            val srcOff = y * dw
            val dstOff = (y + pad) * w + pad
            for (x in 0 until dw) {
                val c = srcPx[srcOff + x]
                val a = (c ushr 24) and 0xFF
                if (a == 0) continue
                shadowAlpha[dstOff + x] = a
                val r = (c ushr 16) and 0xFF; val g = (c ushr 8) and 0xFF; val b = c and 0xFF
                val density = if (uniformBg) {
                    val dr = r - bgR; val dg = g - bgG; val db = b - bgB
                    val dist = sqrt(0.30f * dr * dr + 0.59f * dg * dg + 0.11f * db * db)
                    val t = ((dist - 16f) / 28f).coerceIn(0f, 1f)
                    val s = t * t * (3f - 2f * t)
                    0.22f + 0.78f * s
                } else {
                    val lum = (0.299f * r + 0.587f * g + 0.114f * b) / 255f
                    0.28f + 0.72f * lum.toDouble().pow(0.85).toFloat()
                }
                maskAlpha[dstOff + x] = (a * density).roundToInt().coerceIn(0, 255)
            }
        }
    }

    val shadowMask = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val shadowPx = IntArray(w * h) { i -> (shadowAlpha[i] shl 24) or 0x00FFFFFF }
    shadowMask.setPixels(shadowPx, 0, w, 0, 0, w, h)

    val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val oc = ACanvas(out)
    val bp = Paint(Paint.FILTER_BITMAP_FLAG)

    // Soft outer drop shadow (cut out behind the glyph so it never darkens the translucent fill).
    val layer = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val lc = ACanvas(layer)
    val offs = IntArray(2)
    val blurred = shadowMask.extractAlpha(Paint().apply { maskFilter = BlurMaskFilter(ICON_SHADOW_BLUR_PX, BlurMaskFilter.Blur.NORMAL) }, offs)
    lc.drawBitmap(
        blurred, offs[0].toFloat(), offs[1].toFloat() + ICON_SHADOW_DY_PX,
        Paint().apply { this.color = AColor.argb((ICON_SHADOW_ALPHA * 255).toInt(), 0, 0, 0) },
    )
    lc.drawBitmap(shadowMask, 0f, 0f, Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT) })
    oc.drawBitmap(layer, 0f, 0f, bp)
    blurred.recycle(); layer.recycle(); shadowMask.recycle()

    // Translucent frosted glass vertical gradient fill from multi-level mask.
    val maskBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val maskPx = IntArray(w * h) { i -> (maskAlpha[i] shl 24) or 0x00FFFFFF }
    maskBmp.setPixels(maskPx, 0, w, 0, 0, w, h)
    val rgb = color.toArgb() and 0x00FFFFFF
    fun argbAlpha(alpha: Float) = rgb or ((alpha * 255).toInt() shl 24)
    val top = if (focused) ICON_GLASS_FOCUS_TOP_ALPHA else ICON_GLASS_TOP_ALPHA
    val bottom = if (focused) ICON_GLASS_FOCUS_BOTTOM_ALPHA else ICON_GLASS_BOTTOM_ALPHA
    ACanvas(maskBmp).drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply {
        shader = LinearGradient(0f, pad.toFloat(), 0f, (pad + dh).toFloat(), argbAlpha(top), argbAlpha(bottom), Shader.TileMode.CLAMP)
        xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
    })
    oc.drawBitmap(maskBmp, 0f, 0f, bp)
    maskBmp.recycle()

    // Exact subpixel-sampled directional specular bevels from multi-level alpha relief (zero interior haze).
    fun sampleMask(fx: Float, fy: Float): Float {
        val x0 = kotlin.math.floor(fx).toInt()
        val y0 = kotlin.math.floor(fy).toInt()
        val tx = fx - x0
        val ty = fy - y0
        fun at(ix: Int, iy: Int): Float =
            if (ix in 0 until w && iy in 0 until h) maskAlpha[iy * w + ix].toFloat() else 0f
        val a00 = at(x0, y0)
        val a10 = at(x0 + 1, y0)
        val a01 = at(x0, y0 + 1)
        val a11 = at(x0 + 1, y0 + 1)
        return (a00 + (a10 - a00) * tx) * (1f - ty) + (a01 + (a11 - a01) * tx) * ty
    }

    fun drawBevel(dx: Float, dy: Float, alpha: Float) {
        val bevelPx = IntArray(w * h)
        for (y in 0 until h) {
            val rowOff = y * w
            val sy = y - dy
            for (x in 0 until w) {
                val aHere = maskAlpha[rowOff + x]
                if (aHere == 0) continue
                val aPrev = sampleMask(x - dx, sy)
                val diff = aHere - aPrev
                if (diff > 0.5f) {
                    val outA = (diff * alpha).roundToInt().coerceIn(0, 255)
                    bevelPx[rowOff + x] = (outA shl 24) or 0x00FFFFFF
                }
            }
        }
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        b.setPixels(bevelPx, 0, w, 0, 0, w, h)
        oc.drawBitmap(b, 0f, 0f, bp)
        b.recycle()
    }
    drawBevel(-ICON_GLASS_EDGE_PX, -ICON_GLASS_EDGE_PX, ICON_GLASS_EDGE_ALPHA)
    drawBevel(ICON_GLASS_EDGE_PX, ICON_GLASS_EDGE_PX, ICON_GLASS_HIGHLIGHT_ALPHA)

    return StyledGlyph(out.asImageBitmap(), pad.toFloat())
}
