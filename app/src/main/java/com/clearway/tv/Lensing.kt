package com.clearway.tv

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

object PillLensState {
    @JvmField var cx = Float.NaN
    @JvmField var width = 0f
    @JvmField var heightScale = 1f
    @JvmField var alpha = 1f
    @JvmField var dockWidthDp = dockWidthFor(3).value
    @JvmField val liveProvider = androidx.compose.runtime.mutableStateOf<(() -> Unit)?>(null)
}

internal class RoundRectSdf {
    var sdf = 0f
    var gx = 0f
    var gy = 0f

    fun eval(px: Float, py: Float, l: Float, t: Float, r: Float, b: Float, radius: Float) {
        val hw = (r - l) / 2f
        val hh = (b - t) / 2f
        val rad = min(radius, min(hw, hh))
        val dx = px - (l + r) / 2f
        val dy = py - (t + b) / 2f
        val sx = if (dx < 0f) -1f else 1f
        val sy = if (dy < 0f) -1f else 1f
        val qx = abs(dx) - hw + rad
        val qy = abs(dy) - hh + rad
        val mx = max(qx, 0f)
        val my = max(qy, 0f)
        val len = sqrt(mx * mx + my * my)
        sdf = len + min(max(qx, qy), 0f) - rad
        if (len > 1e-4f) {
            gx = sx * mx / len
            gy = sy * my / len
        } else if (qx > qy) {
            gx = sx; gy = 0f
        } else {
            gx = 0f; gy = sy
        }
    }
}

class Lensing(private val density: Float) {
    private val bezelPx = LENS_BEZEL_DP * density
    private val maxDispPx = LENS_MAX_DISP_DP * density
    private val dockRadius = DOCK_CORNER.value * density
    private val pillRadius = PILL_CORNER.value * density
    private val dockHeightPx = DOCK_HEIGHT.value * density
    private val dockTopPx = DOCK_TOP_Y.value * density
    private val insetPx = DOCK_INSET.value * density
    private val cellHeightPx = DOCK_CELL_HEIGHT.value * density
    private val pillBezelPx = bezelPx * LENS_PILL_K

    private fun bumpTable(peakPx: Float) = FloatArray(TABLE_SIZE).also { t ->
        for (i in 0 until TABLE_SIZE) {
            val x = i / (TABLE_SIZE - 1.0)
            t[i] = (peakPx * sin(PI * x.pow(LENS_BUMP_SKEW.toDouble())).coerceAtLeast(0.0).pow(LENS_BUMP_POWER.toDouble())).toFloat()
        }
        t[TABLE_SIZE - 1] = 0f
    }

    private val table = bumpTable(maxDispPx)
    private val pillTable = bumpTable(maxDispPx * LENS_PILL_K)
    private val verts = FloatArray((LENS_MESH + 1) * (LENS_MESH + 1) * 2)
    private val sdf = RoundRectSdf()
    private val dockPath = Path()
    private val clipRect = RectF()
    private var pathL = Float.NaN
    private var pathT = Float.NaN
    private var pathW = Float.NaN

    private var dl = 0f; private var dt = 0f; private var dr = 0f; private var db = 0f
    private var pl = 0f; private var pt = 0f; private var pr = 0f; private var pb = 0f
    private var pillOn = false

    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val lensShiftPx = CLOCK_LENS_SHIFT_DP * density
    private val lensRect = RectF()
    private var tintArgb = 0
    private var tintSet = false

    private fun mag(tbl: FloatArray, s: Float, bezel: Float): Float {
        if (s <= 0f || s >= bezel) return 0f
        val f = s / bezel * (TABLE_SIZE - 1)
        val i = f.toInt()
        val frac = f - i
        return tbl[i] + (tbl[i + 1] - tbl[i]) * frac
    }

    private fun updateGeometry(areaWidth: Float) {
        PillLensState.liveProvider.value?.invoke()
        val dockWidthDp = PillLensState.dockWidthDp
        val dockWidthPx = dockWidthDp * density
        dl = (areaWidth - dockWidthPx) / 2f
        dt = dockTopPx
        dr = dl + dockWidthPx
        db = dt + dockHeightPx
        if (dl != pathL || dt != pathT || dockWidthPx != pathW) {
            pathL = dl; pathT = dt; pathW = dockWidthPx
            dockPath.reset()
            clipRect.set(dl, dt, dr, db)
            dockPath.addRoundRect(clipRect, dockRadius, dockRadius, Path.Direction.CW)
        }
        val cx = PillLensState.cx
        pillOn = LENS_INCLUDE_PILL && !cx.isNaN()
        if (pillOn) {
            val w = PillLensState.width * density
            val h = cellHeightPx * PillLensState.heightScale
            val centerY = dt + insetPx + cellHeightPx / 2f
            pl = dl + cx * density - w / 2f
            pr = pl + w
            pt = centerY - h / 2f
            pb = pt + h
        }
    }

    private fun buildMesh(x: Float, y: Float, w: Float, h: Float) {
        val n = LENS_MESH
        var k = 0
        for (j in 0..n) {
            val qy = y + h * j / n
            for (i in 0..n) {
                val qx = x + w * i / n
                var ddx = 0f
                var ddy = 0f
                sdf.eval(qx, qy, dl, dt, dr, db, dockRadius)
                if (sdf.sdf < 0f) {
                    val g = mag(table, -sdf.sdf, bezelPx) * DIR
                    ddx = sdf.gx * g
                    ddy = sdf.gy * g
                    if (pillOn) {
                        sdf.eval(qx, qy, pl, pt, pr, pb, pillRadius)
                        if (sdf.sdf < 0f) {
                            val gp = mag(pillTable, -sdf.sdf, pillBezelPx) * DIR
                            ddx += sdf.gx * gp
                            ddy += sdf.gy * gp
                        }
                    }
                    val len = sqrt(ddx * ddx + ddy * ddy)
                    if (len > maxDispPx) {
                        val sc = maxDispPx / len
                        ddx *= sc; ddy *= sc
                    }
                }
                verts[k++] = qx - ddx
                verts[k++] = qy - ddy
            }
        }
    }

    fun draw(canvas: Canvas, bmp: Bitmap, x: Float, y: Float, alpha: Float, areaWidth: Float, tint: Int) {
        if (!tintSet || tint != tintArgb) {
            tintArgb = tint; tintSet = true
            paint.colorFilter = PorterDuffColorFilter(tint or (0xFF shl 24), PorterDuff.Mode.SRC_IN)
        }
        drawBase(canvas, bmp, x, y, alpha, areaWidth)
        drawClockLens(canvas, bmp, x, y, alpha)
    }

    private fun drawClockLens(canvas: Canvas, bmp: Bitmap, x: Float, y: Float, alpha: Float) {
        val path = ClockLensState.path ?: return
        val w = bmp.width.toFloat()
        val h = bmp.height.toFloat()
        val cx = x + w / 2f + lensShiftPx
        val cy = y + h / 2f + lensShiftPx
        val hw = w * CLOCK_LENS_SCALE / 2f
        val hh = h * CLOCK_LENS_SCALE / 2f
        if (!RectF.intersects(ClockLensState.bounds, lensRect.also { it.set(cx - hw, cy - hh, cx + hw, cy + hh) })) return
        paint.alpha = (min(alpha * CLOCK_LENS_ALPHA_MULT, 1f).coerceAtLeast(0f) * 255f + 0.5f).toInt()
        canvas.save()
        canvas.translate(ClockLensState.originX, ClockLensState.originY)
        canvas.clipPath(path)
        canvas.translate(-ClockLensState.originX, -ClockLensState.originY)
        canvas.translate(cx, cy)
        canvas.scale(CLOCK_LENS_SCALE, CLOCK_LENS_SCALE)
        canvas.drawBitmap(bmp, -w / 2f, -h / 2f, paint)
        canvas.restore()
    }

    private fun drawBase(canvas: Canvas, bmp: Bitmap, x: Float, y: Float, alpha: Float, areaWidth: Float) {
        paint.alpha = (alpha.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
        updateGeometry(areaWidth)
        val w = bmp.width.toFloat()
        val h = bmp.height.toFloat()
        val m = maxDispPx
        val overlaps = x + w > dl - m && x < dr + m && y + h > dt - m && y < db + m
        if (!overlaps) {
            canvas.drawBitmap(bmp, x, y, paint)
            return
        }
        buildMesh(x, y, w, h)

        canvas.save()
        canvas.clipOutPath(dockPath)
        canvas.drawBitmap(bmp, x, y, paint)
        canvas.restore()
        canvas.save()
        canvas.clipPath(dockPath)
        canvas.drawBitmapMesh(bmp, LENS_MESH, LENS_MESH, verts, 0, null, 0, paint)
        canvas.restore()
    }

    companion object {
        private const val TABLE_SIZE = 128
        private const val DIR = -1f

        fun spriteBitmap(context: Context, resId: Int, widthPx: Int, heightPx: Int): Bitmap {
            val opts = BitmapFactory.Options().apply { inScaled = false }
            val src = BitmapFactory.decodeResource(context.resources, resId, opts)
            val out = Bitmap.createBitmap(max(widthPx, 1), max(heightPx, 1), Bitmap.Config.ARGB_8888)
            if (src != null) {
                val p = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
                Canvas(out).drawBitmap(src, null, RectF(0f, 0f, out.width.toFloat(), out.height.toFloat()), p)
            } else {
                context.getDrawable(resId)?.mutate()?.let { d ->
                    d.setBounds(0, 0, out.width, out.height)
                    d.draw(Canvas(out))
                }
            }
            val tinted = tintWhite(out)
            out.recycle()
            src?.recycle()
            return tinted
        }

        fun spriteBitmap(src: Bitmap, widthPx: Int, heightPx: Int): Bitmap {
            val out = Bitmap.createBitmap(max(widthPx, 1), max(heightPx, 1), Bitmap.Config.ARGB_8888)
            val p = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
            Canvas(out).drawBitmap(src, null, RectF(0f, 0f, out.width.toFloat(), out.height.toFloat()), p)
            val tinted = tintWhite(out)
            out.recycle()
            return tinted
        }

        private fun tintWhite(src: Bitmap): Bitmap {
            val tint = Paint().apply { colorFilter = PorterDuffColorFilter(android.graphics.Color.WHITE, PorterDuff.Mode.SRC_IN) }
            val tinted = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
            Canvas(tinted).drawBitmap(src, 0f, 0f, tint)
            return tinted
        }
    }
}
