package com.clearway.tv

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.graphics.Color
import android.os.SystemClock
import android.util.Log
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.runtime.mutableStateMapOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.security.MessageDigest
import kotlin.math.sqrt

class BgSpec(
    val name: String,
    val file: String,
    val top: Color,
    val bottom: Color,
    val washColor: Color,
    val washAlpha: Float,
    val vignetteAlpha: Float,
    val legacyFile: String? = null,
)

val BG_NIGHT_FOREST = BgSpec("night-forest", "bg_night_forest.bin", NIGHT_FOREST_TOP, NIGHT_FOREST_BOTTOM, ACCENT, NIGHT_FOREST_WASH_ALPHA, NIGHT_VIGNETTE_ALPHA)
val BG_NIGHT_MOON = BgSpec("night-moon", "bg_night_moon.bin", NIGHT_MOON_TOP, NIGHT_MOON_BOTTOM, NIGHT_MOON_WASH, NIGHT_MOON_WASH_ALPHA, NIGHT_VIGNETTE_ALPHA)

private fun bgFile(cw: Colorway, stem: String) = "bg_${cw.id}_$stem.bin"

private fun stageSpec(cw: Colorway, stem: String, name: String, p: StagePalette, wash: Color, legacy: String?) =
    BgSpec(name, bgFile(cw, stem), p.bgTop, p.bgBottom, wash, p.washAlpha, p.vignetteAlpha, if (cw.id == "forest") legacy else null)

private fun nightSpec(cw: Colorway, style: NightStyle): BgSpec {
    val p = Theme.paletteOf(cw)
    return when (style) {
        NightStyle.DARKER -> stageSpec(cw, "darker", "night-darker", p.darker, p.day.accent, "bg_night_darker.bin")
        NightStyle.DARKEST -> stageSpec(cw, "darkest", "night-darkest", p.darkest, p.day.accent, "bg_night_darkest.bin")
        NightStyle.MOONLIT -> BG_NIGHT_MOON
        else -> BG_NIGHT_FOREST
    }
}

fun bgSpec(cw: Colorway, stage: NightStage): BgSpec = when (stage) {
    NightStage.DAY -> Theme.paletteOf(cw).let { stageSpec(cw, "day", "day", it.day, it.day.accent, "bg_day.bin") }
    NightStage.EARLY -> nightSpec(cw, NIGHT_EARLY_STYLE)
    NightStage.DEEP -> nightSpec(cw, NIGHT_DEEP_STYLE)
}

object BackgroundRender {
    private const val W = 1920
    private const val H = 1080
    private const val INV24 = 1f / 16777216f
    private const val SEED = 0x2545F491
    private const val VERSION = 1
    
    private fun cacheKey(spec: BgSpec): Long {
        val inputs = listOf(
            VERSION, W, H, SEED, spec.top.value, spec.bottom.value, spec.washColor.value, spec.washAlpha, BG_WASH_W, BG_WASH_H,
            GLOW_FADE_END, spec.vignetteAlpha, VIGNETTE_CX, VIGNETTE_CY, VIGNETTE_RX, VIGNETTE_RY, VIGNETTE_START,
            DITHER_AMPLITUDE,
        ).joinToString("|")
        val d = MessageDigest.getInstance("SHA-1").digest(inputs.toByteArray())
        var k = 0L
        for (i in 0 until 8) k = (k shl 8) or (d[i].toLong() and 0xFF)
        return k
    }

    suspend fun load(context: Context, spec: BgSpec): ImageBitmap {
        val t0 = SystemClock.elapsedRealtime()
        val file = File(context.filesDir, spec.file)
        File(context.filesDir, "bg_cache.bin").delete()   // pre-night-mode cache
        spec.legacyFile?.let { old -> File(context.filesDir, old).let { if (!file.exists() && it.exists()) it.renameTo(file) } }
        val key = cacheKey(spec)
        val cached = withContext(Dispatchers.IO) {
            runCatching {
                if (!file.exists() || file.length() != 8L + W * H * 4L) return@runCatching null
                val bytes = file.readBytes()
                val buf = ByteBuffer.wrap(bytes)
                if (buf.getLong() != key) return@runCatching null
                val bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
                bmp.copyPixelsFromBuffer(buf)
                bmp
            }.getOrNull()
        }
        if (cached != null) {
            file.setLastModified(System.currentTimeMillis())   // "used" marker for BackgroundCache.prune
            Log.i("Clearway", "[night] bg ${spec.name} loaded from cache in ${SystemClock.elapsedRealtime() - t0}ms")
            return cached.asImageBitmap()
        }
        val bmp = render(spec)
        Log.i("Clearway", "[night] bg ${spec.name} rendered in ${SystemClock.elapsedRealtime() - t0}ms")
        withContext(Dispatchers.IO) {
            runCatching {
                val buf = ByteBuffer.allocate(8 + W * H * 4)
                buf.putLong(key)
                bmp.copyPixelsToBuffer(buf)
                file.writeBytes(buf.array())
            }.onFailure { Log.w("Clearway", "[night] bg ${spec.name} cache write failed: $it") }
        }
        return bmp.asImageBitmap()
    }

    private suspend fun render(spec: BgSpec): Bitmap = withContext(GlyphRenderDispatcher) {   // the single render thread: never two heavy renders at once
        // Layer 0: the mint wash from the top-left (fades to nothing at GLOW_FADE_END of its radius).
        // Layer 1: the vignette (black, nothing until VIGNETTE_START of its radius, full VIGNETTE_ALPHA at the edge).
        val n = 2
        val cx = floatArrayOf(0f, VIGNETTE_CX * W)
        val cy = floatArrayOf(0f, VIGNETTE_CY * H)
        val rx = floatArrayOf(BG_WASH_W * W, VIGNETTE_RX * W)
        val ry = floatArrayOf(BG_WASH_H * H, VIGNETTE_RY * H)
        val la = floatArrayOf(spec.washAlpha, spec.vignetteAlpha)
        val lfade = floatArrayOf(GLOW_FADE_END, VIGNETTE_START)
        val lr = floatArrayOf(spec.washColor.red * 255f, 0f)
        val lg = floatArrayOf(spec.washColor.green * 255f, 0f)
        val lb = floatArrayOf(spec.washColor.blue * 255f, 0f)
        // Per-column dx^2 terms are the same on every row.
        val col2 = Array(n) { l -> FloatArray(W) { x -> val dx = (x + 0.5f - cx[l]) / rx[l]; dx * dx } }
        val tr = spec.top.red * 255f
        val tg = spec.top.green * 255f
        val tb = spec.top.blue * 255f
        val dr = spec.bottom.red * 255f - tr
        val dg = spec.bottom.green * 255f - tg
        val db = spec.bottom.blue * 255f - tb

        val px = IntArray(W * H)
        var seed = SEED
        val amp = DITHER_AMPLITUDE
        val row2 = FloatArray(n)
        var i = 0
        for (y in 0 until H) {
            val fy = (y + 0.5f) / H
            val rowR = tr + dr * fy
            val rowG = tg + dg * fy
            val rowB = tb + db * fy
            for (l in 0 until n) { val dy = (y + 0.5f - cy[l]) / ry[l]; row2[l] = dy * dy }
            for (x in 0 until W) {
                var r = rowR
                var g = rowG
                var b = rowB
                for (l in 0 until n) {
                    val t = sqrt(col2[l][x] + row2[l])
                    val a = if (l == 1) {
                        if (t <= lfade[l]) 0f else la[l] * ((t - lfade[l]) / (1f - lfade[l])).coerceAtMost(1f)
                    } else {
                        if (t >= lfade[l]) 0f else la[l] * (1f - t / lfade[l])
                    }
                    if (a > 0f) {
                        val k = 1f - a
                        r = r * k + lr[l] * a
                        g = g * k + lg[l] * a
                        b = b * k + lb[l] * a
                    }
                }
                if (amp > 0f) {
                    // TPDF noise per channel: (u1 - u2) * amplitude, xorshift32.
                    seed = seed xor (seed shl 13); seed = seed xor (seed ushr 17); seed = seed xor (seed shl 5)
                    val a1 = (seed ushr 8) * INV24
                    seed = seed xor (seed shl 13); seed = seed xor (seed ushr 17); seed = seed xor (seed shl 5)
                    val a2 = (seed ushr 8) * INV24
                    seed = seed xor (seed shl 13); seed = seed xor (seed ushr 17); seed = seed xor (seed shl 5)
                    val b1 = (seed ushr 8) * INV24
                    seed = seed xor (seed shl 13); seed = seed xor (seed ushr 17); seed = seed xor (seed shl 5)
                    val b2 = (seed ushr 8) * INV24
                    seed = seed xor (seed shl 13); seed = seed xor (seed ushr 17); seed = seed xor (seed shl 5)
                    val c1 = (seed ushr 8) * INV24
                    seed = seed xor (seed shl 13); seed = seed xor (seed ushr 17); seed = seed xor (seed shl 5)
                    val c2 = (seed ushr 8) * INV24
                    r += (a1 - a2) * amp
                    g += (b1 - b2) * amp
                    b += (c1 - c2) * amp
                }
                val ri = (r + 0.5f).toInt().coerceIn(0, 255)
                val gi = (g + 0.5f).toInt().coerceIn(0, 255)
                val bi = (b + 0.5f).toInt().coerceIn(0, 255)
                px[i++] = (0xFF shl 24) or (ri shl 16) or (gi shl 8) or bi
            }
        }
        val bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        bmp.setPixels(px, 0, W, 0, 0, W, H)
        bmp
    }
}

object BackgroundCache {
    private val bitmaps = mutableStateMapOf<String, ImageBitmap>()
    private val mutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var preloading = false

    private fun key(cwId: String, stage: NightStage) = "$cwId/$stage"

    fun get(cwId: String, stage: NightStage): ImageBitmap? = bitmaps[key(cwId, stage)]

    fun ensure(context: Context, stage: NightStage) {
        val cw = Theme.colorway
        if (bitmaps.containsKey(key(cw.id, stage))) return
        val app = context.applicationContext
        scope.launch { prepare(app, cw, stage) }
    }

    fun preloadRest(context: Context) {
        if (preloading) return
        preloading = true
        val app = context.applicationContext
        scope.launch {
            delay(BG_PRELOAD_DELAY_MS)
            for (s in NightStage.values()) prepare(app, Theme.colorway, s)
            prune(app, Theme.colorway.id)
        }
    }

    suspend fun prepare(context: Context, cw: Colorway, stage: NightStage) = mutex.withLock {
        if (bitmaps.containsKey(key(cw.id, stage))) return@withLock
        bitmaps[key(cw.id, stage)] = BackgroundRender.load(context, bgSpec(cw, stage))
    }

    fun evictAll() { bitmaps.clear() }

    fun evictExcept(cwId: String) {
        bitmaps.keys.filter { !it.startsWith("$cwId/") }.forEach { bitmaps.remove(it) }
    }

    suspend fun prune(context: Context, currentId: String) = withContext(Dispatchers.IO) {
        val cutoff = System.currentTimeMillis() - BG_CACHE_PRUNE_DAYS * 86_400_000L
        val re = Regex("bg_([a-z0-9]+)_(day|darker|darkest)\\.bin")
        context.filesDir.listFiles()?.forEach { f ->
            val m = re.matchEntire(f.name) ?: return@forEach
            if (m.groupValues[1] != currentId && f.lastModified() < cutoff) { f.delete(); Log.i("Clearway", "[theme] pruned ${f.name}") }
        }
    }
}
