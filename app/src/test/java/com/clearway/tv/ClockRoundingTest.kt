package com.clearway.tv

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ClockRoundingTest {
    private val text = "10:12"

    private fun inside(c: Char, x: Float, y: Float): Boolean = when (c) {
        '0' -> { val dx = (x - 60) / 55f; val dy = (y - 170) / 100f; val d = dx * dx + dy * dy; d <= 1f && d >= 0.42f }
        '1' -> (x in 55f..80f && y in 70f..270f) || (x in 30f..58f && y in 70f..95f)
        ':' -> (x in 40f..70f && y in 130f..160f) || (x in 40f..70f && y in 220f..250f)
        else -> (x in 30f..58f && y in 70f..270f) || (x in 30f..95f && y in 245f..270f)
    }

    private fun raster(w: Int, h: Int, chars: List<Pair<Char, Int>>): IntArray {
        val out = IntArray(w * h)
        for ((c, x0) in chars) for (y in 0 until h) for (x in 0 until w) {
            var n = 0
            for (sy in 0 until 4) for (sx in 0 until 4) if (inside(c, x - x0 + (sx + 0.5f) / 4f, y + (sy + 0.5f) / 4f)) n++
            if (n > 0) out[y * w + x] = maxOf(out[y * w + x], n * 255 / 16)
        }
        return out
    }

    @Test fun perGlyphMatchesWholeText() {
        val adv = 150
        val pad = 40
        val xs = text.indices.map { pad + it * adv }
        val w = text.length * adv + 2 * pad
        val h = 380
        val whole = raster(w, h, text.indices.map { text[it] to xs[it] })
        val wm = RoundedMask(whole, w, h, 5f, 1.2f)
        val wa = wm.alpha8()

        val bw = adv + 2 * pad
        val composite = IntArray(w * h)
        val masks = text.indices.map { i ->
            val box = IntArray(bw * h)
            val cov = raster(w, h, listOf(text[i] to xs[i]))
            for (y in 0 until h) for (x in 0 until bw) box[y * bw + x] = cov[y * w + (xs[i] - pad + x).coerceIn(0, w - 1)]
            RoundedMask(box, bw, h, 5f, 1.2f)
        }
        masks.forEachIndexed { i, m ->
            val a = m.alpha8()
            for (y in 0 until h) for (x in 0 until bw) {
                val gx = xs[i] - pad + x
                if (gx in 0 until w) composite[y * w + gx] = maxOf(composite[y * w + gx], a[y * bw + x].toInt() and 255)
            }
        }
        var diffInk = 0.0
        var wholeInk = 0.0
        for (i in wa.indices) {
            wholeInk += (wa[i].toInt() and 255)
            diffInk += composite[i]
        }
        assertTrue("ink differs", abs(wholeInk - diffInk) / wholeInk < 0.01)
    }
}
