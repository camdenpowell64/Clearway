package com.clearway.tv

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color as AColor
import android.graphics.CornerPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import java.nio.ByteBuffer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

class GlassClockRender(
    val bitmap: Bitmap,
    val originX: Float,
    val baselineY: Float,
    val glyphPath: Path?,
    val glyphBounds: RectF,
)

object ClockLensState {
    @JvmField var path: Path? = null
    @JvmField val bounds = RectF()   // glyph bounds in screen px
    @JvmField var originX = 0f       // where the path's (0, 0) sits on screen, px
    @JvmField var originY = 0f

    fun set(p: Path?, b: RectF, ox: Float, oy: Float) {
        path = p; originX = ox; originY = oy
        bounds.set(b.left + ox, b.top + oy, b.right + ox, b.bottom + oy)
    }

    fun clear() { path = null }
}

class ClockLens(val photo: Bitmap, val screenOriginX: Float, val screenOriginY: Float, val dim: Float, val peakPx: Float, val bezelPx: Float)

private class LensField(val dx: ByteArray, val dy: ByteArray, val alpha: ByteArray, val q: Float)

private fun buildLensField(mask: RoundedMask, w: Int, h: Int, bezel: Float, peak: Float): LensField {
    val a = mask.alpha8()
    val inf = 1e6f
    val d = FloatArray(w * h) { if ((a[it].toInt() and 255) > 127) inf else 0f }
    fun at(x: Int, y: Int) = if (x < 0 || y < 0 || x >= w || y >= h) 0f else d[y * w + x]
    for (y in 0 until h) for (x in 0 until w) {
        val i = y * w + x
        if (d[i] == 0f) continue
        d[i] = minOf(d[i], at(x - 1, y) + 1f, at(x, y - 1) + 1f, at(x - 1, y - 1) + 1.414f, at(x + 1, y - 1) + 1.414f)
    }
    for (y in h - 1 downTo 0) for (x in w - 1 downTo 0) {
        val i = y * w + x
        if (d[i] == 0f) continue
        d[i] = minOf(d[i], at(x + 1, y) + 1f, at(x, y + 1) + 1f, at(x + 1, y + 1) + 1.414f, at(x - 1, y + 1) + 1.414f)
    }
    // light 3x3 smoothing so the gradient (the inward direction) is not jagged
    val s = FloatArray(w * h)
    for (y in 0 until h) for (x in 0 until w) {
        if (d[y * w + x] == 0f) continue
        var sum = 0f
        for (j in -1..1) for (i in -1..1) sum += at(x + i, y + j)
        s[y * w + x] = sum / 9f
    }
    fun sa(x: Int, y: Int) = if (x < 0 || y < 0 || x >= w || y >= h) 0f else s[y * w + x]
    val q = 127f / peak.coerceAtLeast(0.5f)
    val dx = ByteArray(w * h)
    val dy = ByteArray(w * h)
    for (y in 0 until h) for (x in 0 until w) {
        val depth = s[y * w + x] - 0.5f
        if (depth <= 0f || depth >= bezel) continue
        val gx = sa(x + 1, y) - sa(x - 1, y)
        val gy = sa(x, y + 1) - sa(x, y - 1)
        val len = kotlin.math.sqrt(gx * gx + gy * gy)
        if (len < 1e-3f) continue
        val xr = depth / bezel
        val g = peak * Math.pow(Math.sin(Math.PI * Math.pow(xr.toDouble(), LENS_BUMP_SKEW.toDouble())).coerceAtLeast(0.0), LENS_BUMP_POWER.toDouble()).toFloat()
        dx[y * w + x] = (gx / len * g * q).toInt().coerceIn(-127, 127).toByte()   // gradient points inward (depth grows inward)
        dy[y * w + x] = (gy / len * g * q).toInt().coerceIn(-127, 127).toByte()
    }
    return LensField(dx, dy, a, q)
}

private const val GLYPH_SUBPX = 4

private class GlyphEntry(val mask: RoundedMask, val left: Int, val top: Int, val w: Int, val h: Int, val pathBounds: RectF) {
    private val shifted = HashMap<Long, Bitmap>()
    private var lens: LensField? = null
    private var lensKey = ""
    fun lensField(bezel: Float, peak: Float): LensField = synchronized(this) {
        val k = "$bezel|$peak"
        if (lensKey != k || lens == null) { lens = buildLensField(mask, w, h, bezel, peak); lensKey = k }
        lens!!
    }
    fun bitmap(dx: Float, dy: Float): Bitmap = synchronized(shifted) {
        shifted.getOrPut((dx.toRawBits().toLong() shl 32) or (dy.toRawBits().toLong() and 0xFFFFFFFFL)) {
            Bitmap.createBitmap(w, h, Bitmap.Config.ALPHA_8).also { it.copyPixelsFromBuffer(ByteBuffer.wrap(mask.alpha8(dx, dy))) }
        }
    }
}

private val glyphCache = HashMap<String, GlyphEntry>()
private const val GLYPH_CACHE_MAX = 160

private fun glyphEntry(key: String, build: () -> GlyphEntry): GlyphEntry = synchronized(glyphCache) {
    glyphCache[key] ?: build().also {
        if (glyphCache.size >= GLYPH_CACHE_MAX) glyphCache.clear()
        glyphCache[key] = it
    }
}

private fun buildGlyph(paint: Paint, ch: Char, fx: Float, fy: Float, shiftReach: Float): GlyphEntry {
    val path = Path()
    paint.getTextPath(ch.toString(), 0, 1, fx, fy, path)
    val r = RectF().also { path.computeBounds(it, true) }
    val sigma = (CLOCK_ROUND_RADIUS_PX / 1.86f).coerceAtLeast(0.3f)
    val pad = ceil(sigma * 3f).toInt() + ceil(shiftReach).toInt() + 3
    val left = floor(r.left).toInt() - pad; val top = floor(r.top).toInt() - pad
    val w = ceil(r.right).toInt() + pad - left; val h = ceil(r.bottom).toInt() + pad - top
    val raw = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    Canvas(raw).drawPath(Path(path).also { it.offset(-left.toFloat(), -top.toFloat()) }, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AColor.WHITE })
    val cov = IntArray(w * h).also { raw.getPixels(it, 0, w, 0, 0, w, h) }
    raw.recycle()
    for (i in cov.indices) cov[i] = cov[i] ushr 24
    return GlyphEntry(RoundedMask(cov, w, h, CLOCK_ROUND_RADIUS_PX, CLOCK_ROUND_EDGE_PX), left, top, w, h, r)
}

object GlassClock {
    private fun xfer(m: PorterDuff.Mode) = PorterDuffXfermode(m)

    private fun lensLayer(lens: ClockLens, glyphs: List<Triple<GlyphEntry, Int, Int>>, w: Int, h: Int, ox: Float, by: Float): Bitmap? {
        val ph = lens.photo
        if (ph.isRecycled) return null
        val bx = lens.screenOriginX - ox   // screen position of this bitmap's top-left
        val byy = lens.screenOriginY - by
        val rx0 = (floor(bx).toInt() - 8).coerceAtLeast(0); val ry0 = (floor(byy).toInt() - 8).coerceAtLeast(0)
        val rx1 = (ceil(bx + w).toInt() + 8).coerceAtMost(ph.width); val ry1 = (ceil(byy + h).toInt() + 8).coerceAtMost(ph.height)
        val rw = rx1 - rx0; val rh = ry1 - ry0
        if (rw <= 2 || rh <= 2) return null
        val src = IntArray(rw * rh)
        try { ph.getPixels(src, 0, rw, rx0, ry0, rw, rh) } catch (e: Throwable) { return null }
        val outPx = IntArray(w * h)
        for ((e, gx, gy) in glyphs) {
            val f = e.lensField(lens.bezelPx, lens.peakPx)
            val ex = gx + e.left; val ey = gy + e.top
            for (j in 0 until e.h) {
                val y = ey + j
                if (y < 0 || y >= h) continue
                for (i in 0 until e.w) {
                    val x = ex + i
                    if (x < 0 || x >= w) continue
                    val al = f.alpha[j * e.w + i].toInt() and 255
                    if (al == 0) continue
                    val sx = (bx + x + f.dx[j * e.w + i] / f.q - rx0).coerceIn(0f, rw - 1f)
                    val sy = (byy + y + f.dy[j * e.w + i] / f.q - ry0).coerceIn(0f, rh - 1f)
                    val ix = sx.toInt(); val iy = sy.toInt()
                    val ix1 = minOf(ix + 1, rw - 1); val iy1 = minOf(iy + 1, rh - 1)
                    val fx = sx - ix; val fy = sy - iy
                    val p00 = src[iy * rw + ix]; val p10 = src[iy * rw + ix1]; val p01 = src[iy1 * rw + ix]; val p11 = src[iy1 * rw + ix1]
                    var c = 0
                    for (sh in intArrayOf(16, 8, 0)) {
                        val t = ((p00 shr sh) and 255) * (1 - fx) + ((p10 shr sh) and 255) * fx
                        val b = ((p01 shr sh) and 255) * (1 - fx) + ((p11 shr sh) and 255) * fx
                        c = c or (((t * (1 - fy) + b * fy) * lens.dim + 0.5f).toInt().coerceIn(0, 255) shl sh)
                    }
                    outPx[y * w + x] = (al shl 24) or c
                }
            }
        }
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        b.setPixels(outPx, 0, w, 0, 0, w, h)
        return b
    }

    fun render(context: Context, text: String, sizePx: Float, letterSpacingEm: Float, color: Color, style: ClockStyle, lens: ClockLens? = null): GlassClockRender {
        val cornerPx = CLOCK_CORNER_RADIUS_PX
        val tf: Typeface = context.resources.getFont(R.font.inter_display_medium)
        fun textPaint() = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = tf
            textSize = sizePx
            letterSpacing = letterSpacingEm
            fontFeatureSettings = "tnum"
        }
        val base = textPaint()
        val fm = base.fontMetrics
        val width = base.measureText(text)
        val capRect = Rect().also { base.getTextBounds("0", 0, 1, it) }
        val capHeight = -capRect.top.toFloat()
        val colonRect = Rect().also { base.getTextBounds(":", 0, 1, it) }
        val colonShiftY = ((capRect.top + capRect.bottom) - (colonRect.top + colonRect.bottom)) / 2f
        val full = style == ClockStyle.FULL_GLASS
        val shadowBlur = if (full) CLOCK_FULL_SHADOW_BLUR_PX else CLOCK_GLASS_SHADOW_BLUR_PX
        val shadowAlpha = if (full) CLOCK_FULL_SHADOW_ALPHA else CLOCK_GLASS_SHADOW_ALPHA
        val rimShift = if (full) CLOCK_FULL_RIM_SHIFT_PX else CLOCK_GLASS_HIGHLIGHT_SHIFT_PX
        val pad = ceil(shadowBlur * 3 + CLOCK_GLASS_SHADOW_DY_PX + rimShift + 4f).toInt()
        val w = ceil(width).toInt() + pad * 2
        val h = ceil(fm.descent - fm.ascent).toInt() + pad * 2
        val ox = pad.toFloat()
        val by = pad - fm.ascent

        // Glyph outline at origin (0, 0), corners softened. Colon is optically centered on digit cap-height (iOS Lock Screen style).
        val glyphPath = Path()
        val chPath = Path()
        for (i in text.indices) {
            val gx = base.getRunAdvance(text, 0, text.length, 0, text.length, false, i)
            val gy = if (text[i] == ':') colonShiftY else 0f
            chPath.reset()
            base.getTextPath(text, i, i + 1, gx, gy, chPath)
            glyphPath.addPath(chPath)
        }
        // Only used for the FULL_GLASS lens clip and the bounds; the layers use the rounded masks.
        val shapePath = if (cornerPx > 0f) Path().also { dst ->
            Paint(Paint.ANTI_ALIAS_FLAG).apply { pathEffect = CornerPathEffect(cornerPx) }.getFillPath(glyphPath, dst)
        } else glyphPath

        fun layer() = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        // Every glyph's rounded mask comes from the cache (built once per char/sub-pixel offset), so a minute
        // change only composites. Glyphs sit at the same pen positions the text path uses (cumulative run advance).
        class Placed(val e: GlyphEntry, val x: Int, val y: Int)
        val placed: List<Placed> = run {
            val list = ArrayList<Placed>()
            val cfg = "$sizePx|$letterSpacingEm|$CLOCK_ROUND_RADIUS_PX|$CLOCK_ROUND_EDGE_PX"
            val reach = maxOf(rimShift, CLOCK_GLASS_SHADOW_DY_PX)
            for (i in text.indices) {
                val x = ox + base.getRunAdvance(text, 0, text.length, 0, text.length, false, i)
                val y = by + if (text[i] == ':') colonShiftY else 0f
                var ix = floor(x).toInt()
                var q = Math.round((x - ix) * GLYPH_SUBPX).toInt()
                if (q == GLYPH_SUBPX) { ix++; q = 0 }
                val iy = floor(y).toInt()
                val fy = y - iy
                val qy = Math.round(fy * GLYPH_SUBPX).toInt()
                val e = glyphEntry("$cfg|${text[i]}|$q|$qy") { buildGlyph(base, text[i], q / GLYPH_SUBPX.toFloat(), fy, reach) }
                list += Placed(e, ix, iy)
            }
            list
        }
        val maskCache = HashMap<Long, Bitmap>()
        fun mask(dx: Float, dy: Float): Bitmap =
            maskCache.getOrPut((dx.toRawBits().toLong() shl 32) or (dy.toRawBits().toLong() and 0xFFFFFFFFL)) {
                val b = layer(); val c = Canvas(b)
                val wp = Paint().apply { this.color = AColor.WHITE }
                for (g in placed) c.drawBitmap(g.e.bitmap(dx, dy), (g.x + g.e.left).toFloat(), (g.y + g.e.top).toFloat(), wp)
                b
            }
        val dstOut = Paint().apply { xfermode = xfer(PorterDuff.Mode.DST_OUT) }
        val dstIn = Paint().apply { xfermode = xfer(PorterDuff.Mode.DST_IN) }
        fun edge(dx: Float, dy: Float, tint: Int): Bitmap {
            val b = layer(); val c = Canvas(b)
            c.drawBitmap(mask(0f, 0f), 0f, 0f, null)
            c.drawBitmap(mask(dx, dy), 0f, 0f, dstOut)
            c.drawColor(tint, PorterDuff.Mode.SRC_IN)
            return b
        }

        val out = layer()
        val oc = Canvas(out)
        val bp = Paint(Paint.FILTER_BITMAP_FLAG)
        val fillArgb = color.toArgb()

        // Shadow: blurred glyphs offset down, with the glyphs themselves cut out so it never shows through the fill.
        val shadow = layer()
        val sc = Canvas(shadow)
        val off = IntArray(2)
        val blurred = mask(0f, CLOCK_GLASS_SHADOW_DY_PX)
            .extractAlpha(Paint().apply { maskFilter = BlurMaskFilter(shadowBlur, BlurMaskFilter.Blur.NORMAL) }, off)
        sc.drawBitmap(blurred, off[0].toFloat(), off[1].toFloat(), Paint().apply { this.color = AColor.argb((shadowAlpha * 255).toInt(), 0, 0, 0) })
        blurred.recycle()
        sc.drawBitmap(mask(0f, 0f), 0f, 0f, dstOut)
        oc.drawBitmap(shadow, 0f, 0f, bp)
        shadow.recycle()

        // Photo themes: the photo bent inside each digit, under the fill.
        if (lens != null) lensLayer(lens, placed.map { Triple(it.e, it.x, it.y) }, w, h, ox, by)?.let { oc.drawBitmap(it, 0f, 0f, bp); it.recycle() }

        // Fill.
        val fillPaint = textPaint()
        fun a(alpha: Float) = (fillArgb and 0x00FFFFFF) or ((alpha * 255).toInt() shl 24)
        if (style == ClockStyle.GLASS_BRIGHT || full) {
            val top = (if (full) CLOCK_FULL_FILL_TOP_ALPHA else CLOCK_GLASS_FILL_TOP_ALPHA)
            val bottom = (if (full) CLOCK_FULL_FILL_BOTTOM_ALPHA else CLOCK_GLASS_FILL_BOTTOM_ALPHA)
            fillPaint.shader = LinearGradient(0f, by - capHeight, 0f, by, a(top), a(bottom), Shader.TileMode.CLAMP)
        } else {
            fillPaint.color = fillArgb or (0xFF shl 24)
        }
        val fl = layer(); val fc = Canvas(fl)
        fc.drawRect(0f, 0f, w.toFloat(), h.toFloat(), fillPaint)
        fc.drawBitmap(mask(0f, 0f), 0f, 0f, dstIn)
        oc.drawBitmap(fl, 0f, 0f, bp); fl.recycle()

        // FULL_GLASS inner glow: a blurred stroke along the glyph edges, clipped to the glyphs so only the inside shows.
        if (full) {
            val glow = layer(); val gc = Canvas(glow)
            val gp = textPaint().apply {
                this.style = Paint.Style.STROKE
                strokeWidth = CLOCK_FULL_GLOW_WIDTH_PX * 2f
                this.color = a(CLOCK_FULL_GLOW_ALPHA)
                maskFilter = BlurMaskFilter(CLOCK_FULL_GLOW_BLUR_PX, BlurMaskFilter.Blur.NORMAL)
            }
            gc.drawPath(Path(shapePath).also { it.offset(ox, by) }, gp)
            gc.drawBitmap(mask(0f, 0f), 0f, 0f, dstIn)
            oc.drawBitmap(glow, 0f, 0f, bp); glow.recycle()
        }

        // Bottom-right edge (GLASS_BRIGHT and FULL_GLASS), then the top-left highlight.
        val s = rimShift
        if (style == ClockStyle.GLASS_BRIGHT || full) {
            val br = edge(-s, -s, AColor.argb(((if (full) CLOCK_FULL_EDGE_ALPHA else CLOCK_GLASS_EDGE_ALPHA) * 255).toInt(), 255, 255, 255))
            oc.drawBitmap(br, 0f, 0f, bp); br.recycle()
        }
        val tl = edge(s, s, AColor.argb(((if (full) CLOCK_FULL_HIGHLIGHT_ALPHA else CLOCK_GLASS_HIGHLIGHT_ALPHA) * 255).toInt(), 255, 255, 255))
        oc.drawBitmap(tl, 0f, 0f, bp); tl.recycle()

        maskCache.values.forEach { it.recycle() }
        val bounds = RectF().also { shapePath.computeBounds(it, true) }
        return GlassClockRender(out, ox, by, if (full) shapePath else null, bounds)
    }
}
