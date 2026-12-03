package com.clearway.tv

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlin.math.ceil
import kotlin.math.roundToInt

object SheetRim {
    private class Key(val photo: Int, val l: Int, val t: Int, val w: Int, val h: Int, val corner: Int, val dim: Int) {
        override fun equals(other: Any?) = other is Key && photo == other.photo && l == other.l && t == other.t && w == other.w && h == other.h && corner == other.corner && dim == other.dim
        override fun hashCode() = (((((photo * 31 + l) * 31 + t) * 31 + w) * 31 + h) * 31 + corner) * 31 + dim
    }

    class Strips(val parts: List<Part>) { class Part(val img: ImageBitmap, val x: Int, val y: Int) }

    private val cache = object : LinkedHashMap<Key, Strips>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, Strips>?) = size > SHEET_RIM_CACHE
    }
    var version by mutableIntStateOf(0)
        private set
    var busy by mutableIntStateOf(0)

    private fun key(frame: PhotoFrame, l: Int, t: Int, w: Int, h: Int, corner: Float, dim: Float) =
        Key(frame.index, l, t, w, h, corner.roundToInt(), (dim * 50f).roundToInt())

    fun get(frame: PhotoFrame?, l: Int, t: Int, w: Int, h: Int, corner: Float, dim: Float): Strips? {
        if (frame == null) return null
        return synchronized(cache) { cache[key(frame, l, t, w, h, corner, dim)] }
    }

    suspend fun ensure(frame: PhotoFrame, l: Int, t: Int, w: Int, h: Int, corner: Float, dim: Float, d: Float) {
        val k = key(frame, l, t, w, h, corner, dim)
        if (synchronized(cache) { cache[k] } != null) return
        val s = withContext(Dispatchers.Default) { bake(frame.bitmap, l, t, w, h, corner, dim, d) }
        synchronized(cache) { cache[k] = s }
        version++
    }

    private fun bake(src: Bitmap, left: Int, top: Int, w: Int, h: Int, corner: Float, dim: Float, d: Float): Strips {
        val bezel = SHEET_LENS_BEZEL_DP * d
        val peak = SHEET_LENS_PEAK_DP * d
        val table = FloatArray(129) { i ->
            if (i == 128) 0f else (peak * Math.pow(kotlin.math.sin(Math.PI * Math.pow(i / 128.0, LENS_BUMP_SKEW.toDouble())).coerceAtLeast(0.0), LENS_BUMP_POWER.toDouble())).toFloat()
        }
        val cell = 12
        val cols = (w / cell).coerceAtLeast(1)
        val rows = (h / cell).coerceAtLeast(1)
        val verts = FloatArray((cols + 1) * (rows + 1) * 2)
        val sdf = RoundRectSdf()
        var k = 0
        for (j in 0..rows) {
            val qy = j * (h.toFloat() / rows)
            for (i in 0..cols) {
                val qx = i * (w.toFloat() / cols)
                sdf.eval(qx, qy, 0f, 0f, w.toFloat(), h.toFloat(), corner)
                var gx = 0f; var gy = 0f
                if (sdf.sdf < 0f && -sdf.sdf < bezel) {
                    val fi = -sdf.sdf / bezel * 128f
                    val ii = fi.toInt()
                    val g = table[ii] + (table[ii + 1] - table[ii]) * (fi - ii)
                    gx = sdf.gx * g; gy = sdf.gy * g
                }
                verts[k++] = qx + gx   // the source point is drawn outward, so the screen shows content from inside
                verts[k++] = qy + gy
            }
        }
        // The photo under the sheet, then warped by the mesh.
        val crop = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(crop).drawBitmap(src, android.graphics.Rect(left, top, left + w, top + h), android.graphics.Rect(0, 0, w, h), null)
        val warped = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(warped).drawBitmapMesh(crop, cols, rows, verts, 0, null, 0, Paint(Paint.FILTER_BITMAP_FLAG))
        crop.recycle()
        // Only the bezel ring is kept (anti-aliased outer edge), darkened by the night dim (the dim layer sits under the sheet).
        val ring = Path().apply {
            val outer = Path().apply { addRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), corner, corner, Path.Direction.CW) }
            val inner = Path().apply { addRoundRect(RectF(bezel, bezel, w - bezel, h - bezel), (corner - bezel).coerceAtLeast(0f), (corner - bezel).coerceAtLeast(0f), Path.Direction.CW) }
            op(outer, inner, Path.Op.DIFFERENCE)
        }
        val full = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(full)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = BitmapShader(warped, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
        c.drawPath(ring, paint)
        if (dim < 0.999f) c.drawPath(ring, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.BLACK; alpha = ((1f - dim) * 255f + 0.5f).toInt() })
        warped.recycle()
        // Four strips cover the ring (deep enough for the corners); the rest of the sheet is transparent.
        val depth = ceil(bezel + corner).toInt().coerceAtMost(minOf(w, h) / 2)
        val rects = listOf(
            android.graphics.Rect(0, 0, w, depth), android.graphics.Rect(0, h - depth, w, h),
            android.graphics.Rect(0, depth, depth, h - depth), android.graphics.Rect(w - depth, depth, w, h - depth),
        )
        val parts = rects.map { r ->
            val sw = Bitmap.createBitmap(full, r.left, r.top, r.width(), r.height())
            val hw = sw.copy(Bitmap.Config.HARDWARE, false) ?: sw
            hw.prepareToDraw()
            Strips.Part(hw.asImageBitmap(), r.left, r.top)
        }
        full.recycle()
        return Strips(parts)
    }

    fun clear() { synchronized(cache) { cache.clear() } }
}

fun Modifier.sheetRim(left: Dp, top: Dp, corner: Dp, night: NightUi): Modifier = drawBehind {
    if (!SHEET_LENS || SHEET_STYLE == SheetStyle.CURRENT || Theme.photo == null) return@drawBehind
    SheetRim.version
    val d = density
    val s = SheetRim.get(PhotoBg.cur, (left.value * d).roundToInt(), (top.value * d).roundToInt(), size.width.roundToInt(), size.height.roundToInt(), corner.value * d, night.photoDim()) ?: return@drawBehind
    for (p in s.parts) drawImage(p.img, Offset(p.x.toFloat(), p.y.toFloat()))
}

@Composable
fun SheetLens(left: Dp, top: Dp, width: Dp, height: Dp, corner: Dp) {
    if (!SHEET_LENS || SHEET_STYLE == SheetStyle.CURRENT || Theme.photo == null) return
    val d = LocalDensity.current.density
    val night = LocalNight.current
    LaunchedEffect(left, top, width, height, corner) {
        snapshotFlow { Triple(PhotoBg.cur, PhotoBg.nxt == null, (night.photoDim() * 50f).roundToInt()) }.collectLatest { (f, steady, _) ->
            if (f == null || !steady) return@collectLatest
            if (!SheetMotion.settled) snapshotFlow { SheetMotion.settled }.first { it }
            SheetRim.busy++
            try {
                delay(SHEET_RIM_SETTLE_MS)
                SheetRim.ensure(f, (left.value * d).roundToInt(), (top.value * d).roundToInt(), (width.value * d).roundToInt(), (height.value * d).roundToInt(), corner.value * d, night.photoDim(), d)
            } finally { SheetRim.busy-- }
        }
    }
}
