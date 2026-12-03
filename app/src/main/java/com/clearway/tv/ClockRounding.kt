package com.clearway.tv

import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.sqrt

class RoundedMask(coverage: IntArray, private val w: Int, private val h: Int, radiusPx: Float, edgePx: Float) {
    private val field = FloatArray(w * h)
    private val gain: Float
    private val threshold: Float
    val inkBefore: Float
    val inkAfter: Float

    init {
        val sigma = (radiusPx / 1.86f).coerceAtLeast(0.3f)
        gain = sigma * sqrt(2f * PI.toFloat()) / edgePx.coerceAtLeast(0.3f)
        val src = FloatArray(w * h)
        var sum = 0.0
        var x0 = w; var x1 = -1; var y0 = h; var y1 = -1
        for (y in 0 until h) for (x in 0 until w) {
            val c = coverage[y * w + x]
            if (c == 0) continue
            src[y * w + x] = c / 255f; sum += src[y * w + x]
            if (x < x0) x0 = x; if (x > x1) x1 = x; if (y < y0) y0 = y; if (y > y1) y1 = y
        }
        inkBefore = sum.toFloat()
        if (x1 >= 0) blur(src, field, sigma, x0, x1, y0, y1)
        // Only pixels above the ramp's zero point matter for the area; collect them once for the bisection.
        val lowCut = 0.3f - 0.5f / gain
        var n = 0
        for (v in field) if (v > lowCut) n++
        val active = FloatArray(n)
        n = 0
        for (v in field) if (v > lowCut) active[n++] = v
        // Bisect the threshold so the rounded ink matches the original.
        var lo = 0.3f; var hi = 0.7f
        repeat(10) {
            val mid = (lo + hi) / 2f
            if (area(active, mid) > sum) lo = mid else hi = mid
        }
        threshold = (lo + hi) / 2f
        inkAfter = area(active, threshold).toFloat()
    }

    private fun ramp(v: Float, t: Float): Float = ((v - t) * gain + 0.5f).coerceIn(0f, 1f)

    private fun area(values: FloatArray, t: Float): Double { var s = 0.0; for (v in values) s += ramp(v, t); return s }

    fun alpha8(dx: Float = 0f, dy: Float = 0f): ByteArray {
        val out = ByteArray(w * h)
        val ix = floor(dx).toInt(); val iy = floor(dy).toInt()
        val fx = dx - ix; val fy = dy - iy
        fun f(xx: Int, yy: Int) = if (xx < 0 || yy < 0 || xx >= w || yy >= h) 0f else field[yy * w + xx]
        for (y in 0 until h) for (x in 0 until w) {
            val v = if (dx == 0f && dy == 0f) field[y * w + x] else {
                // Value of the shifted field at (x, y) is the original at (x - dx, y - dy), between pixels (sx-1..sx, sy-1..sy).
                val sx = x - ix; val sy = y - iy
                val a = f(sx, sy); val b = f(sx - 1, sy); val c = f(sx, sy - 1); val d = f(sx - 1, sy - 1)
                (a * (1 - fx) + b * fx) * (1 - fy) + (c * (1 - fx) + d * fx) * fy
            }
            out[y * w + x] = (ramp(v, threshold) * 255f + 0.5f).toInt().toByte()
        }
        return out
    }

    private fun blur(src: FloatArray, dst: FloatArray, sigma: Float, x0: Int, x1: Int, y0: Int, y1: Int) {
        val r = ceil(sigma * 3f).toInt()
        val k = FloatArray(2 * r + 1)
        var ks = 0f
        for (i in -r..r) { k[i + r] = exp(-(i * i) / (2f * sigma * sigma)); ks += k[i + r] }
        for (i in k.indices) k[i] /= ks
        val tmp = FloatArray(w * h)
        val cx0 = maxOf(0, x0 - r); val cx1 = minOf(w - 1, x1 + r)
        val cy0 = maxOf(0, y0 - r); val cy1 = minOf(h - 1, y1 + r)
        for (y in y0..y1) {
            val row = y * w
            for (x in cx0..cx1) {
                var s = 0f
                val a = maxOf(-r, -x); val b = minOf(r, w - 1 - x)
                for (i in a..b) s += src[row + x + i] * k[i + r]
                tmp[row + x] = s
            }
        }
        for (y in cy0..cy1) {
            val a = maxOf(-r, -y, y0 - y); val b = minOf(r, h - 1 - y, y1 - y)
            for (x in cx0..cx1) {
                var s = 0f
                for (i in a..b) s += tmp[(y + i) * w + x] * k[i + r]
                dst[y * w + x] = s
            }
        }
    }
}
