package com.clearway.tv

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

class PhotoThemeDef(val id: String, val name: String, val dir: String, val thumbFile: String, val fixedStarlight: Boolean)

val PHOTO_THEMES: List<PhotoThemeDef> = listOf(
    PhotoThemeDef(id = "earth", name = "Earth", dir = "themes/earth", thumbFile = "02.webp", fixedStarlight = false),
    PhotoThemeDef(id = "space", name = "Space", dir = "themes/space", thumbFile = "05.webp", fixedStarlight = true),
)

fun photoThemeById(id: String?): PhotoThemeDef? = PHOTO_THEMES.firstOrNull { it.id == id }

enum class PhotoTimeOfDay(val id: String) {
    DAY("day"),
    EVENING("evening"),
    NIGHT("night"),
    ;

    companion object {
        fun fromId(id: String?): PhotoTimeOfDay? = entries.firstOrNull { it.id == id }
    }
}

object PhotoSchedule {
    const val GOLDEN_HOUR_LEAD_MS = 45 * 60_000L
    const val TWILIGHT_TAIL_MS = 60 * 60_000L

    class Slot(val bucket: PhotoTimeOfDay, val nextChangeMs: Long)

    fun slot(
        sun: Sun?,
        nowMs: Long,
        deepStart: java.time.LocalTime = Prefs.nightDeepStart,
        zone: java.time.ZoneId = java.time.ZoneId.systemDefault(),
    ): Slot {
        val nowDt = java.time.LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(nowMs), zone)
        val today = nowDt.toLocalDate()
        val days = listOf(today.minusDays(1), today, today.plusDays(1))
        val sunrises = (sun?.sunrise?.takeIf { it.isNotEmpty() } ?: days.map {
            it.atTime(NIGHT_FALLBACK_END).atZone(zone).toInstant().toEpochMilli()
        }).sorted()
        val sunsets = (sun?.sunset?.takeIf { it.isNotEmpty() } ?: days.map {
            it.atTime(NIGHT_FALLBACK_START).atZone(zone).toInstant().toEpochMilli()
        }).sorted()

        fun sunriseFor(day: java.time.LocalDate): Long {
            val start = day.atStartOfDay(zone).toInstant().toEpochMilli()
            val end = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            return sunrises.firstOrNull { it in start until end }
                ?: day.atTime(NIGHT_FALLBACK_END).atZone(zone).toInstant().toEpochMilli()
        }

        fun sunsetFor(day: java.time.LocalDate): Long {
            val start = day.atStartOfDay(zone).toInstant().toEpochMilli()
            val end = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            return sunsets.firstOrNull { it in start until end }
                ?: day.atTime(NIGHT_FALLBACK_START).atZone(zone).toInstant().toEpochMilli()
        }

        // Build chronological (timestamp, bucket) transitions across yesterday, today, and tomorrow.
        val transitions = buildList {
            for (d in days) {
                val sr = sunriseFor(d)
                val ss = sunsetFor(d)
                val evStart = (ss - GOLDEN_HOUR_LEAD_MS).coerceAtLeast(sr + 60_000L)
                val deepMs = d.atTime(deepStart).atZone(zone).toInstant().toEpochMilli()
                val niStart = maxOf(deepMs, ss + TWILIGHT_TAIL_MS)
                add(sr to PhotoTimeOfDay.DAY)
                add(evStart to PhotoTimeOfDay.EVENING)
                add(niStart to PhotoTimeOfDay.NIGHT)
            }
        }.sortedBy { it.first }

        val active = transitions.lastOrNull { it.first <= nowMs }?.second ?: PhotoTimeOfDay.NIGHT
        val nextMs = transitions.firstOrNull { it.first > nowMs }?.first ?: (nowMs + 3_600_000L)
        return Slot(active, nextMs)
    }
}

class PhotoMeta(
    val file: String, val hue: Float, val chroma: Float, val dl: Float, val starlightDl: Float,
    val scrimTop: Float, val scrimBottom: Float, val timeOfDay: PhotoTimeOfDay? = null,
)

class PhotoManifest(
    val photos: List<PhotoMeta>, val starHue: Float, val starChroma: Float,
    val topPlateau: Float, val topEnd: Float, val bottomStart: Float, val bottomFull: Float,
) {
    companion object {
        fun load(context: Context, def: PhotoThemeDef): PhotoManifest {
            val j = JSONObject(context.assets.open("${def.dir}/manifest.json").bufferedReader().use { it.readText() })
            val d = j.getJSONObject("defaults")
            val shape = d.getJSONObject("scrimShape")
            val star = d.optJSONObject("starlight")
            val arr = j.getJSONArray("photos")
            val photos = (0 until arr.length()).map {
                val p = arr.getJSONObject(it)
                PhotoMeta(
                    p.getString("file"), p.getDouble("accentHue").toFloat(), p.getDouble("accentChroma").toFloat(), p.optDouble("accentDL", 0.0).toFloat(),
                    p.optDouble("starlightDL", 0.0).toFloat(), p.getDouble("scrimTop").toFloat(), p.getDouble("scrimBottom").toFloat(),
                    PhotoTimeOfDay.fromId(p.optString("timeOfDay", "").ifEmpty { null }),
                )
            }
            return PhotoManifest(
                photos, star?.getDouble("hue")?.toFloat() ?: FOREST_HUE, star?.getDouble("chroma")?.toFloat() ?: 1f,
                shape.getDouble("topPlateauPx").toFloat(), shape.getDouble("topEndPx").toFloat(),
                shape.getDouble("bottomStartPx").toFloat(), shape.getDouble("bottomFullPx").toFloat(),
            )
        }
    }
}

class DockGlassPatch(val bitmap: Bitmap, val x: Int, val y: Int) {
    val image: ImageBitmap = bitmap.asImageBitmap()
    fun free() { bitmap.recycle() }
}

class PhotoFrame(val bitmap: Bitmap, val palette: ThemePalette, val index: Int, dockPatchInit: DockGlassPatch? = null) {
    val image: ImageBitmap = bitmap.asImageBitmap()
    val shader: BitmapShader by lazy { BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
    var dockPatch by mutableStateOf(dockPatchInit)
    fun free() {
        dockPatch?.free()
        dockPatch = null
        bitmap.recycle()
    }
}

object PhotoGlass {
    var cal by mutableStateOf<RectF?>(null)
}

private fun blend(a: ThemePalette, b: ThemePalette, t: Float): ThemePalette {
    if (a === b || t >= 1f) return b
    fun st(x: StagePalette, y: StagePalette) = StagePalette(y.bgTop, y.bgBottom, y.washAlpha, y.vignetteAlpha, y.t1, y.t2, y.dockGlass, y.bouncerAlpha, lerp(x.accent, y.accent, t))
    return ThemePalette(b.base, st(a.day, b.day), st(a.darker, b.darker), st(a.darkest, b.darkest), b.textPrimary, lerp(a.armed, b.armed, t), b.armedGlyph, b.amberDay, b.amberEarly, b.amberDeep)
}

object PhotoBg {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    var cur by mutableStateOf<PhotoFrame?>(null)
        private set
    var nxt by mutableStateOf<PhotoFrame?>(null)
        private set
    var t by mutableFloatStateOf(1f)
        private set
    var pending by mutableStateOf<PhotoFrame?>(null)
        private set
    @Volatile private var bakedDockWidthDp = 0f

    suspend fun rebakeDockIfNeeded(context: Context, def: PhotoThemeDef) {
        val current = cur ?: return
        val want = PillLensState.dockWidthDp
        if (kotlin.math.abs(bakedDockWidthDp - want) < 0.5f) return
        val oldPatch = current.dockPatch
        val nextPatch = withContext(GlyphRenderDispatcher) {
            if (current.bitmap.isRecycled) null else buildDockGlassPatch(current.bitmap, want)
        }
        if (nextPatch != null && cur === current) {
            bakedDockWidthDp = want
            current.dockPatch = nextPatch
            scope.launch {
                delay(400)
                if (current.dockPatch !== oldPatch) oldPatch?.free()
            }
        }
    }

    val palette: ThemePalette?
        get() {
            val n = nxt
            val c = cur
            return if (n != null) blend(c?.palette ?: n.palette, n.palette, t) else c?.palette
        }

    fun setFade(v: Float) { t = v }

    fun lensFrame(): PhotoFrame? { val n = nxt; return if (n != null && t >= 0.5f) n else cur }

    fun install(f: PhotoFrame) {
        val old = cur
        cur = f; nxt = null; t = 1f; pending = null
        retire(old)
    }

    fun request(f: PhotoFrame) { if (cur == null) install(f) else pending = f }

    fun beginFade(f: PhotoFrame) { nxt = f; t = 0.004f }

    fun commit(f: PhotoFrame) {
        val old = cur
        cur = f; nxt = null; t = 1f
        if (pending === f) pending = null
        if (old !== f) retire(old)
    }

    fun clear() {
        val all = listOfNotNull(cur, nxt, pending)
        cur = null; nxt = null; pending = null; t = 1f
        all.forEach { retire(it) }
        releaseWarp()
    }

    private fun retire(f: PhotoFrame?) {
        if (f == null) return
        scope.launch {
            delay(800)
            if (f !== cur && f !== nxt && f !== pending) {
                f.free()
                Log.i("Clearway", "[photo] freed #${f.index}")
            }
        }
    }

    fun freshOrder(pool: List<Int>, avoidFirst: Int = -1): IntArray {
        val o = pool.shuffled().toIntArray()
        if (o.size > 1 && o[0] == avoidFirst) { val x = o[0]; o[0] = o[1]; o[1] = x }
        return o
    }

    private fun loadOrder(pool: List<Int>, bucketId: String): Pair<IntArray, Boolean> {
        val poolSet = pool.toHashSet()
        val parsed = if (Prefs.photoBucket == bucketId) {
            Prefs.photoOrder?.split(',')?.mapNotNull { it.toIntOrNull() }
        } else null
        return if (parsed != null && parsed.size == pool.size && parsed.toSet() == poolSet) {
            parsed.toIntArray() to false
        } else {
            freshOrder(pool) to true
        }
    }

    fun saveOrder(order: IntArray, pos: Int, swapAt: Long, bucketId: String) {
        Prefs.photoBucket = bucketId
        Prefs.photoOrder = order.joinToString(",")
        Prefs.photoPos = pos
        Prefs.photoSwapAt = swapAt
    }

    fun decode(context: Context, def: PhotoThemeDef, man: PhotoManifest, meta: PhotoMeta, index: Int): PhotoFrame {
        val t0 = SystemClock.elapsedRealtime()
        val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888; inMutable = true }
        val bmp = context.assets.open("${def.dir}/${meta.file}").use { BitmapFactory.decodeStream(it, null, opts) }
            ?: error("cannot decode ${def.dir}/${meta.file}")
        val t1 = SystemClock.elapsedRealtime()
        bakeScrim(bmp, meta.scrimTop * PHOTO_SCRIM_STRENGTH, meta.scrimBottom * PHOTO_SCRIM_STRENGTH, man)
        val dockW = PillLensState.dockWidthDp
        val patch = buildDockGlassPatch(bmp, dockW)
        bakedDockWidthDp = dockW
        val frostMs = SystemClock.elapsedRealtime() - t1
        bmp.prepareToDraw()
        val pal = if (def.fixedStarlight) paletteFor(man.starHue, man.starChroma, meta.starlightDl) else paletteFor(meta.hue, meta.chroma, meta.dl)
        Log.i("Clearway", "[photo] decoded ${def.id}/${meta.file} in ${SystemClock.elapsedRealtime() - t0}ms (glass ${frostMs}ms)")
        return PhotoFrame(bmp, pal, index, patch)
    }

    private fun smooth(a: Float, b: Float, y: Float): Float {
        val x = ((y - a) / (b - a)).coerceIn(0f, 1f)
        return x * x * (3f - 2f * x)
    }

    private fun bakeScrim(bmp: Bitmap, top: Float, bottom: Float, m: PhotoManifest) {
        val w = bmp.width
        val h = bmp.height
        val row = IntArray(w)
        var seed = 0x2545F491
        for (y in 0 until h) {
            val py = y * 1080f / h
            val f = top * (1f - smooth(m.topPlateau, m.topEnd, py))
            val g = bottom * smooth(m.bottomStart, m.bottomFull, py)
            val k = (1f - f) * (1f - g)
            if (k >= 0.9995f) continue
            bmp.getPixels(row, 0, w, 0, y, w, 1)
            for (x in 0 until w) {
                val p = row[x]
                seed = seed xor (seed shl 13); seed = seed xor (seed ushr 17); seed = seed xor (seed shl 5)
                val u1 = (seed ushr 8) * (1f / 16777216f)
                seed = seed xor (seed shl 13); seed = seed xor (seed ushr 17); seed = seed xor (seed shl 5)
                val n = u1 + (seed ushr 8) * (1f / 16777216f) - 1f
                val r = (p shr 16) and 255
                val gg = (p shr 8) and 255
                val b = p and 255
                val r2 = if (r == 0) 0 else (r * k + n + 0.5f).toInt().coerceIn(0, 255)
                val g2 = if (gg == 0) 0 else (gg * k + n + 0.5f).toInt().coerceIn(0, 255)
                val b2 = if (b == 0) 0 else (b * k + n + 0.5f).toInt().coerceIn(0, 255)
                row[x] = (0xFF shl 24) or (r2 shl 16) or (g2 shl 8) or b2
            }
            bmp.setPixels(row, 0, w, 0, y, w, 1)
        }
    }

    private val bumpCache = HashMap<Int, FloatArray>()

    private fun bumpTable(peakPx: Float): FloatArray {
        val key = (peakPx * 10f + 0.5f).toInt()
        return bumpCache.getOrPut(key) {
            FloatArray(129) { i ->
                if (i == 128) 0f else (peakPx * Math.pow(kotlin.math.sin(Math.PI * Math.pow(i / 128.0, LENS_BUMP_SKEW.toDouble())).coerceAtLeast(0.0), LENS_BUMP_POWER.toDouble())).toFloat()
            }
        }
    }

    private fun buildDockGlassPatch(bmp: Bitmap, dockW: Float): DockGlassPatch {
        val w = bmp.width
        val h = bmp.height
        val f = w / 960f
        val l = (960f - dockW) / 2f * f
        val t = DOCK_TOP_Y.value * f
        val r = l + dockW * f
        val b = t + DOCK_HEIGHT.value * f
        val radius = DOCK_CORNER.value * f
        val bezel = LENS_BEZEL_DP * f
        val peak = PHOTO_GLASS_PEAK_DP * f
        val m = Math.ceil(peak * 2.0).toInt()
        val x0 = (l.toInt() - m).coerceAtLeast(0); val x1 = (r.toInt() + m + 1).coerceAtMost(w)
        val y0 = (t.toInt() - m).coerceAtLeast(0); val y1 = (b.toInt() + m + 1).coerceAtMost(h)
        val bw = (x1 - x0).coerceAtLeast(1)
        val bh = (y1 - y0).coerceAtLeast(1)
        val src = IntArray(bw * bh)
        bmp.getPixels(src, 0, bw, x0, y0, bw, bh)
        val out = IntArray(bw * bh)
        val table = bumpTable(peak)
        val sdf = RoundRectSdf()
        val dk = 1f - PHOTO_GLASS_DARKEN
        for (y in y0 until y1) for (x in x0 until x1) {
            sdf.eval(x + 0.5f, y + 0.5f, l, t, r, b, radius)
            val cov = (0.5f - sdf.sdf).coerceIn(0f, 1f)
            if (cov <= 0f) continue
            val depth = -sdf.sdf
            var disp = 0f
            if (depth > 0f && depth < bezel) {
                val fi = depth / bezel * 128f
                val i = fi.toInt()
                disp = table[i] + (table[i + 1] - table[i]) * (fi - i)
            }
            var res = 0
            if (disp > 0.01f) {
                val sx = (x - x0 - sdf.gx * disp).coerceIn(0f, bw - 1f)
                val sy = (y - y0 - sdf.gy * disp).coerceIn(0f, bh - 1f)
                val ix = sx.toInt(); val iy = sy.toInt()
                val ix1 = (ix + 1).coerceAtMost(bw - 1); val iy1 = (iy + 1).coerceAtMost(bh - 1)
                val fx = sx - ix; val fy = sy - iy
                val a = src[iy * bw + ix]; val bb = src[iy * bw + ix1]; val c = src[iy1 * bw + ix]; val d = src[iy1 * bw + ix1]
                for (ch in 0..2) {
                    val sh2 = 16 - 8 * ch
                    val top = ((a shr sh2) and 255) * (1 - fx) + ((bb shr sh2) and 255) * fx
                    val bot = ((c shr sh2) and 255) * (1 - fx) + ((d shr sh2) and 255) * fx
                    val v = (top * (1 - fy) + bot * fy) * dk
                    res = res or ((v + 0.5f).toInt().coerceIn(0, 255) shl sh2)
                }
            } else {
                val orig = src[(y - y0) * bw + (x - x0)]
                for (ch in 0..2) {
                    val sh2 = 16 - 8 * ch
                    val o = (orig shr sh2) and 255
                    res = res or ((o * dk + 0.5f).toInt().coerceIn(0, 255) shl sh2)
                }
            }
            val aOut = (cov * 255f + 0.5f).toInt().coerceIn(0, 255)
            out[(y - y0) * bw + (x - x0)] = (aOut shl 24) or res
        }
        val patchBmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        patchBmp.setPixels(out, 0, bw, 0, 0, bw, bh)
        patchBmp.prepareToDraw()
        return DockGlassPatch(patchBmp, x0, y0)
    }

    private const val WARP_COLS = 14
    private const val WARP_ROWS = 10
    private const val WARP_VERT_COUNT = (WARP_COLS + 1) * (WARP_ROWS + 1) * 2
    private val warpVerts = FloatArray(WARP_VERT_COUNT)
    private val warpTexs = FloatArray(WARP_VERT_COUNT)
    private val warpIndices = ShortArray(WARP_COLS * WARP_ROWS * 6).also { idx ->
        var k = 0
        val stride = WARP_COLS + 1
        for (j in 0 until WARP_ROWS) {
            for (i in 0 until WARP_COLS) {
                val tl = (j * stride + i).toShort()
                val tr = (tl + 1).toShort()
                val bl = (tl + stride).toShort()
                val br = (bl + 1).toShort()
                idx[k++] = tl; idx[k++] = tr; idx[k++] = bl
                idx[k++] = tr; idx[k++] = br; idx[k++] = bl
            }
        }
    }
    private val warpSdf = RoundRectSdf()
    private val warpPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val warpPath = android.graphics.Path()
    private val warpRect = RectF()

    fun drawPillWarp(canvas: android.graphics.Canvas, src: PhotoFrame, areaWidthPx: Float, areaHeightPx: Float, next: PhotoFrame? = null, t: Float = 1f, alphaMul: Float = 1f) {
        val cx = PillLensState.cx
        val pillAlpha = PillLensState.alpha * alphaMul
        if (cx.isNaN() || pillAlpha <= 0.001f) return
        val d = areaWidthPx / 960f
        val dockL = (960f - PillLensState.dockWidthDp) / 2f * d
        val centerY = (DOCK_TOP_Y.value + DOCK_INSET.value + DOCK_CELL_HEIGHT.value / 2f) * d
        val pw = PillLensState.width * d
        val ph = DOCK_CELL_HEIGHT.value * PillLensState.heightScale * d
        val pl = dockL + cx * d - pw / 2f
        val pt = centerY - ph / 2f
        val r = PILL_CORNER.value * d
        val bz = LENS_BEZEL_DP * d * LENS_PILL_K
        val pk = PHOTO_GLASS_PEAK_DP * d * LENS_PILL_K
        warpGlass(canvas, src, pl, pt, pl + pw, pt + ph, r, bz, pk, pillAlpha, areaWidthPx, areaHeightPx)
        if (next != null && t > 0f) warpGlass(canvas, next, pl, pt, pl + pw, pt + ph, r, bz, pk, t * pillAlpha, areaWidthPx, areaHeightPx)
    }

    private val darkPaint = Paint().apply { color = android.graphics.Color.BLACK }

    fun drawTopPill(canvas: android.graphics.Canvas, f: PhotoFrame, R: RectF, areaWidthPx: Float, areaHeightPx: Float, next: PhotoFrame? = null, t: Float = 1f, alphaMul: Float = 1f) {
        if (alphaMul <= 0.001f) return
        val d = areaWidthPx / 960f
        warpGlass(canvas, f, R.left, R.top, R.right, R.bottom, R.height() / 2f, PHOTO_PILL_BEZEL_DP * d, PHOTO_PILL_PEAK_DP * d, alphaMul, areaWidthPx, areaHeightPx)
        if (next != null && t > 0f) warpGlass(canvas, next, R.left, R.top, R.right, R.bottom, R.height() / 2f, PHOTO_PILL_BEZEL_DP * d, PHOTO_PILL_PEAK_DP * d, t * alphaMul, areaWidthPx, areaHeightPx)
        warpPath.reset()
        warpPath.addRoundRect(R, R.height() / 2f, R.height() / 2f, android.graphics.Path.Direction.CW)
        darkPaint.alpha = (PHOTO_GLASS_DARKEN * alphaMul * 255f + 0.5f).toInt()
        canvas.drawPath(warpPath, darkPaint)
    }

    private fun warpGlass(
        canvas: android.graphics.Canvas,
        f: PhotoFrame,
        pl: Float,
        pt: Float,
        pr: Float,
        pb: Float,
        radius: Float,
        bezel: Float,
        peak: Float,
        alpha: Float,
        areaWidthPx: Float,
        areaHeightPx: Float,
    ) {
        if (f.bitmap.isRecycled || pr - pl < 4f || pb - pt < 4f || areaWidthPx <= 0f || areaHeightPx <= 0f) return
        val m = kotlin.math.ceil(peak) + 1f
        val x0 = pl - m
        val y0 = pt - m
        val cw = (pr - pl) + 2f * m
        val ch = (pb - pt) + 2f * m
        val sx = f.bitmap.width / areaWidthPx
        val sy = f.bitmap.height / areaHeightPx
        val table = bumpTable(peak)
        var k = 0
        for (j in 0..WARP_ROWS) {
            val qy = y0 + ch * j / WARP_ROWS
            for (i in 0..WARP_COLS) {
                val qx = x0 + cw * i / WARP_COLS
                warpSdf.eval(qx, qy, pl, pt, pr, pb, radius)
                var gx = 0f; var gy = 0f
                if (warpSdf.sdf < 0f && -warpSdf.sdf < bezel) {
                    val fi = -warpSdf.sdf / bezel * 128f
                    val ii = fi.toInt()
                    val g = table[ii] + (table[ii + 1] - table[ii]) * (fi - ii)
                    gx = warpSdf.gx * g; gy = warpSdf.gy * g
                }
                warpVerts[k] = qx + gx
                warpTexs[k] = qx * sx
                k++
                warpVerts[k] = qy + gy
                warpTexs[k] = qy * sy
                k++
            }
        }
        warpRect.set(pl, pt, pr, pb)
        warpPath.reset()
        warpPath.addRoundRect(warpRect, radius, radius, android.graphics.Path.Direction.CW)
        canvas.save()
        canvas.clipPath(warpPath)
        warpPaint.shader = f.shader
        warpPaint.alpha = (alpha.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
        canvas.drawVertices(
            android.graphics.Canvas.VertexMode.TRIANGLES,
            WARP_VERT_COUNT,
            warpVerts, 0,
            warpTexs, 0,
            null, 0,
            warpIndices, 0,
            warpIndices.size,
            warpPaint,
        )
        warpPaint.shader = null
        canvas.restore()
    }

    fun releaseWarp() {
        warpPaint.shader = null
    }

    fun activeSlot(context: Context, def: PhotoThemeDef, man: PhotoManifest, nowMs: Long): Triple<String, List<Int>, Long> {
        val n = man.photos.size
        val hasBuckets = man.photos.any { it.timeOfDay != null }
        if (!hasBuckets) return Triple("${def.id}:all", (0 until n).toList(), Long.MAX_VALUE)
        val s = PhotoSchedule.slot(WeatherRepo.cachedSun(context), nowMs)
        val pool = man.photos.indices.filter { man.photos[it].timeOfDay == s.bucket }
            .ifEmpty { (0 until n).toList() }
        return Triple("${def.id}:${s.bucket.id}", pool, s.nextChangeMs)
    }

    suspend fun run(context: Context, def: PhotoThemeDef) {
        val app = context.applicationContext
        val man = withContext(Dispatchers.IO) { PhotoManifest.load(app, def) }
        val n = man.photos.size
        if (n == 0) return
        val hasBuckets = man.photos.any { it.timeOfDay != null }
        val force = PHOTO_FORCE_SWAP_SECONDS > 0
        val periodMs = if (force) PHOTO_FORCE_SWAP_SECONDS * 1000L else PHOTO_ROTATE_MINUTES * 60_000L
        val leadMs = if (force) minOf(PHOTO_PRELOAD_LEAD_SECONDS * 1000L, periodMs / 2) else PHOTO_PRELOAD_LEAD_SECONDS * 1000L

        val now0 = System.currentTimeMillis()
        var (bucketId, pool, bucketChangeMs) = activeSlot(app, def, man, now0)
        val (loadedOrder, bucketSwitched) = loadOrder(pool, bucketId)
        var order = loadedOrder
        var pos = if (bucketSwitched) 0 else Prefs.photoPos.coerceIn(0, order.lastIndex)
        var swapAt = Prefs.photoSwapAt
        if (hasBuckets) {
            Log.i("Clearway", "[photo] sequence=$bucketId (${pool.size} photos, next change ${NightSchedule.fmt(bucketChangeMs)})")
        }
        val curWrongBucket = cur != null && hasBuckets && cur?.index !in pool
        if (cur == null && pending == null || curWrongBucket) {
            val now = System.currentTimeMillis()
            if (bucketSwitched || swapAt == 0L || now - swapAt >= periodMs) {
                if (!bucketSwitched && swapAt != 0L) {
                    val nx = advance(order, pos, pool); order = nx.first; pos = nx.second
                }
                swapAt = now
            }
            saveOrder(order, pos, swapAt, bucketId)
            val frame = withContext(GlyphRenderDispatcher) { decode(app, def, man, man.photos[order[pos]], order[pos]) }
            if (cur == null) install(frame) else request(frame)
        }
        var ready: PhotoFrame? = null
        try {
            while (true) {
                swapAt = Prefs.photoSwapAt
                val now = System.currentTimeMillis()
                val slotNow = activeSlot(app, def, man, now)
                bucketChangeMs = slotNow.third
                val rotateDue = swapAt + periodMs
                val switchingBucket = hasBuckets && (slotNow.first != bucketId || bucketChangeMs <= rotateDue)
                val due = if (slotNow.first != bucketId) now else minOf(rotateDue, bucketChangeMs)
                val preloadAt = due - leadMs
                delay((preloadAt - System.currentTimeMillis()).coerceAtLeast(0L))

                val targetMs = if (switchingBucket && slotNow.first == bucketId) bucketChangeMs + 1_000L else System.currentTimeMillis()
                val (nextBucketId, nextPool, nextChange) = activeSlot(app, def, man, targetMs)
                val (nextOrder, nextPos) = if (nextBucketId != bucketId) {
                    freshOrder(nextPool, avoidFirst = order[pos]) to 0
                } else {
                    advance(order, pos, pool)
                }
                ready = withContext(GlyphRenderDispatcher) {
                    decode(app, def, man, man.photos[nextOrder[nextPos]], nextOrder[nextPos])
                }
                delay((due - System.currentTimeMillis()).coerceAtLeast(0L))
                if (nextBucketId != bucketId) {
                    Log.i("Clearway", "[photo] sequence transition $bucketId -> $nextBucketId (${nextPool.size} photos, next change ${NightSchedule.fmt(nextChange)})")
                }
                bucketId = nextBucketId; pool = nextPool; bucketChangeMs = nextChange
                order = nextOrder; pos = nextPos
                saveOrder(order, pos, System.currentTimeMillis(), bucketId)
                val f = ready
                ready = null
                if (f != null) request(f)
            }
        } finally {
            ready?.let { r -> if (r !== cur && r !== nxt && r !== pending) r.free() }
        }
    }

    private fun advance(order: IntArray, pos: Int, pool: List<Int>): Pair<IntArray, Int> =
        if (pos + 1 < order.size) order to pos + 1 else freshOrder(pool, avoidFirst = order[pos]) to 0
}

object ThemeThumbs {
    private val thumbs = mutableStateMapOf<String, ImageBitmap>()

    fun get(id: String): ImageBitmap? = thumbs[id]

    suspend fun load(context: Context, def: PhotoThemeDef) {
        if (thumbs.containsKey(def.id)) return
        val bmp = withContext(Dispatchers.IO) {
            runCatching {
                val o = BitmapFactory.Options().apply { inSampleSize = 16; inPreferredConfig = Bitmap.Config.ARGB_8888 }
                context.applicationContext.assets.open("${def.dir}/${def.thumbFile}").use { BitmapFactory.decodeStream(it, null, o) }
            }.getOrNull()
        }
        if (bmp != null) thumbs[def.id] = bmp.asImageBitmap()
    }
}
