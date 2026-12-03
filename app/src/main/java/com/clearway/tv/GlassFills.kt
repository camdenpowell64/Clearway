package com.clearway.tv

import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

object GlassFills {
    private const val CACHE_MAX = 24
    private const val INV24 = 1f / 16777216f

    private data class Key(val kind: Int, val w: Int, val h: Int, val r: Int, val pad: Int, val sig: Int)

    private val cache = object : LinkedHashMap<Key, ImageBitmap>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, ImageBitmap>?) = size > CACHE_MAX
    }
    private val pending = HashSet<Key>()
    private val scope = CoroutineScope(SupervisorJob() + GlyphRenderDispatcher)

    var version by mutableIntStateOf(0)
        private set

    private fun lookup(key: Key, render: () -> Bitmap): ImageBitmap? {
        version // subscribe the caller's draw
        synchronized(cache) {
            cache[key]?.let { return it }
            if (!pending.add(key)) return null
        }
        scope.launch {
            val img = runCatching { render().asImageBitmap() }.getOrNull()
            synchronized(cache) {
                pending.remove(key)
                if (img != null) cache[key] = img
            }
            if (img != null) version++
        }
        return null
    }

    fun fill(w: Int, h: Int, r: Int, pos: FloatArray, alphas: FloatArray): ImageBitmap? {
        if (w <= 0 || h <= 0) return null
        val sig = pos.contentHashCode() * 31 + alphas.contentHashCode()
        return lookup(Key(0, w, h, r, 0, sig)) { renderFillBitmap(w, h, r, pos, alphas) }
    }

    fun renderFillBitmap(w: Int, h: Int, r: Int, pos: FloatArray, alphas: FloatArray): Bitmap {
        val px = IntArray(w * h)
        var seed = 0x2545F491
        val amp = DITHER_AMPLITUDE
        var i = 0
        for (y in 0 until h) {
            val fy = (y + 0.5f) / h
            var seg = 1
            while (seg < pos.size - 1 && fy > pos[seg]) seg++
            val t = ((fy - pos[seg - 1]) / (pos[seg] - pos[seg - 1])).coerceIn(0f, 1f)
            val a = (alphas[seg - 1] + (alphas[seg] - alphas[seg - 1]) * t) * 255f
            for (x in 0 until w) {
                val cov = coverage(x + 0.5f, y + 0.5f, w, h, r.toFloat())
                seed = next(seed); val u1 = (seed ushr 8) * INV24
                seed = next(seed); val u2 = (seed ushr 8) * INV24
                val v = (a * cov + (u1 - u2) * amp + 0.5f).toInt().coerceIn(0, 255)
                px[i++] = (v shl 24) or 0xFFFFFF
            }
        }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }

    fun glow(w: Int, h: Int, r: Int, pad: Int, step: Float, rings: Int, alpha: Float): ImageBitmap? {
        if (w <= 0 || h <= 0) return null
        val sig = (step.toRawBits() * 31 + rings) * 31 + alpha.toRawBits()
        return lookup(Key(1, w, h, r, pad, sig)) {
            val bw = w + 2 * pad
            val bh = h + 2 * pad
            val px = IntArray(bw * bh)
            var seed = 0x2545F491
            val amp = DITHER_AMPLITUDE
            var i = 0
            for (y in 0 until bh) for (x in 0 until bw) {
                val d = sdf(x + 0.5f - pad, y + 0.5f - pad, w, h, r.toFloat())
                val kc = d / step + 0.5f
                val f = if (d <= 0f || kc >= rings + 1f) 0f else (1f - kc / (rings + 1f)).let { it * it }
                val a = alpha * 255f * f * min(d, 1f)   // 1px ramp so the edge under the fill is not a hard step
                seed = next(seed); val u1 = (seed ushr 8) * INV24
                seed = next(seed); val u2 = (seed ushr 8) * INV24
                val v = if (f <= 0f) 0 else (a + (u1 - u2) * amp + 0.5f).toInt().coerceIn(0, 255)
                px[i++] = (v shl 24) or 0xFFFFFF
            }
            Bitmap.createBitmap(px, bw, bh, Bitmap.Config.ARGB_8888)
        }
    }

    private fun next(s: Int): Int { var x = s; x = x xor (x shl 13); x = x xor (x ushr 17); x = x xor (x shl 5); return x }

    private fun sdf(x: Float, y: Float, w: Int, h: Int, r: Float): Float {
        val qx = kotlin.math.abs(x - w / 2f) - (w / 2f - r)
        val qy = kotlin.math.abs(y - h / 2f) - (h / 2f - r)
        val ox = max(qx, 0f)
        val oy = max(qy, 0f)
        return sqrt(ox * ox + oy * oy) + min(max(qx, qy), 0f) - r
    }

    private fun coverage(x: Float, y: Float, w: Int, h: Int, r: Float): Float = (0.5f - sdf(x, y, w, h, r)).coerceIn(0f, 1f)
}

fun DrawScope.drawGlassFill(
    pos: FloatArray, alphas: FloatArray, cornerPx: Float, outline: Outline, fallback: Brush,
    alpha: Float = 1f, tint: Color? = null,
) {
    val w = size.width.roundToInt()
    val h = size.height.roundToInt()
    val r = min(cornerPx, min(w, h) / 2f).roundToInt()
    val img = GlassFills.fill(w, h, r, pos, alphas)
    if (img == null) {
        drawOutline(outline, fallback, alpha)
    } else {
        drawImage(img, dstSize = IntSize(w, h), alpha = alpha, filterQuality = FilterQuality.None, colorFilter = tint?.let { ColorFilter.tint(it) })
    }
}

fun DrawScope.drawGlassGlow(stepPx: Float, rings: Int, glowAlpha: Float, c: Color): Boolean {
    val w = size.width.roundToInt()
    val h = size.height.roundToInt()
    val pad = ceil(stepPx * rings).toInt()
    val img = GlassFills.glow(w, h, h / 2, pad, stepPx, rings, glowAlpha) ?: return false
    drawImage(
        img, dstOffset = IntOffset(-pad, -pad), dstSize = IntSize(w + 2 * pad, h + 2 * pad), alpha = c.alpha,
        filterQuality = FilterQuality.None, colorFilter = ColorFilter.tint(c.copy(alpha = 1f)),
    )
    return true
}
