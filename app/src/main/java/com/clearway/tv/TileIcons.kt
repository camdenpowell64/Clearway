package com.clearway.tv

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.util.DisplayMetrics
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class BuiltInIcon(val key: String, val label: String, val resId: Int)

class AppIconSource(val fullSquare: Bitmap, val adaptiveFg: Bitmap?)

sealed interface TileIconArt {
    data class VectorRes(val resId: Int) : TileIconArt
    data class CustomBitmap(val bitmap: Bitmap, val cacheKey: String) : TileIconArt
    data class AppBitmap(
        val packageName: String,
        val glass: Boolean = true,
        val initialSource: AppIconSource? = null,
    ) : TileIconArt {
        val cacheKey: String get() = "app:$packageName:$glass"
        val bitmap: Bitmap? get() = initialSource?.let { if (glass && it.adaptiveFg != null) it.adaptiveFg else it.fullSquare }
    }
}

object TileIcons {
    val BUILT_IN: List<BuiltInIcon> = listOf(
        BuiltInIcon("controller", "Controller", R.drawable.ic_cw_controller),
        BuiltInIcon("handheld", "Handheld", R.drawable.ic_cw_handheld),
        BuiltInIcon("streaming", "Streaming Box", R.drawable.ic_cw_streaming),
        BuiltInIcon("tv", "TV / Display", R.drawable.ic_cw_tv),
        BuiltInIcon("hdmi", "HDMI", R.drawable.ic_cw_hdmi),
        BuiltInIcon("pc", "PC / Computer", R.drawable.ic_cw_pc),
        BuiltInIcon("disc", "Media Disc", R.drawable.ic_cw_disc),
        BuiltInIcon("apps", "Apps", R.drawable.ic_cw_apps),
        BuiltInIcon("audio", "Audio / Soundbar", R.drawable.ic_cw_audio),
    )

    private val builtInMap = BUILT_IN.associateBy { it.key }
    private val customCache = ConcurrentHashMap<String, Bitmap>()
    private val appBitmapCache = ConcurrentHashMap<String, Bitmap>()
    private val appSourceCache = ConcurrentHashMap<String, AppIconSource>()

    var customIconsVersion by mutableIntStateOf(0)
        private set

    fun customDir(context: Context): File = File(context.applicationContext.filesDir, "custom_icons").apply { mkdirs() }

    fun sanitizeName(raw: String): String {
        val base = raw.substringAfterLast('/').substringAfterLast('\\')
            .substringBeforeLast('.')
            .lowercase()
            .replace(Regex("[^a-z0-9_-]+"), "_")
            .trim('_')
            .take(36)
            .ifEmpty { "icon" }
        return "$base.png"
    }

    fun listCustomIcons(context: Context): List<String> =
        customDir(context).listFiles()
            ?.filter { it.isFile && it.name.endsWith(".png", ignoreCase = true) }
            ?.map { it.name }
            ?.sorted()
            .orEmpty()

    fun customFile(context: Context, name: String): File? {
        if (name.contains('/') || name.contains('\\') || name.contains("..")) return null
        val f = File(customDir(context), name)
        return if (f.exists() && f.isFile) f else null
    }

    fun saveCustomIcon(context: Context, rawBytes: ByteArray, preferredName: String): String? {
        if (rawBytes.isEmpty() || rawBytes.size > SETUP_MAX_BODY_BYTES) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sample = 1
        while (bounds.outWidth / (sample * 2) >= CUSTOM_ICON_MAX_PX * 2 && bounds.outHeight / (sample * 2) >= CUSTOM_ICON_MAX_PX * 2) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, opts) ?: return null
        val finalBmp = if (decoded.width > CUSTOM_ICON_MAX_PX || decoded.height > CUSTOM_ICON_MAX_PX) {
            val scale = min(CUSTOM_ICON_MAX_PX.toFloat() / decoded.width, CUSTOM_ICON_MAX_PX.toFloat() / decoded.height)
            val nw = (decoded.width * scale).roundToInt().coerceAtLeast(1)
            val nh = (decoded.height * scale).roundToInt().coerceAtLeast(1)
            Bitmap.createScaledBitmap(decoded, nw, nh, true).also { if (it !== decoded) decoded.recycle() }
        } else decoded

        val dir = customDir(context)
        var fileName = sanitizeName(preferredName)
        val stem = fileName.removeSuffix(".png")
        var idx = 2
        while (File(dir, fileName).exists()) {
            fileName = "${stem}_$idx.png"
            idx++
        }
        val target = File(dir, fileName)
        return try {
            FileOutputStream(target).use { out -> finalBmp.compress(Bitmap.CompressFormat.PNG, 100, out) }
            customCache[fileName] = finalBmp
            customIconsVersion++
            "custom:$fileName"
        } catch (_: Exception) {
            finalBmp.recycle()
            target.delete()
            null
        }
    }

    fun deleteCustomIcon(context: Context, name: String): Boolean {
        val f = customFile(context, name) ?: return false
        val ok = f.delete()
        if (ok) {
            customCache.remove(name)
            customIconsVersion++
        }
        return ok
    }

    fun resForBuiltIn(key: String): Int? = when (key) {
        "builtin:gear" -> R.drawable.ic_dock_gear_filled
        "builtin:power" -> R.drawable.ic_dock_power_bold
        else -> builtInMap[key]?.resId
    }

    fun loadCustomBitmap(context: Context, filename: String): Bitmap? {
        customCache[filename]?.takeIf { !it.isRecycled }?.let { return it }
        val f = customFile(context, filename) ?: return null
        val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
        val bmp = BitmapFactory.decodeFile(f.absolutePath, opts) ?: return null
        customCache[filename] = bmp
        return bmp
    }

    fun loadAppIconBitmap(context: Context, packageName: String): Bitmap? {
        appBitmapCache[packageName]?.takeIf { !it.isRecycled }?.let { return it }
        appSourceCache[packageName]?.fullSquare?.takeIf { !it.isRecycled }?.let { return it }
        val pm = context.applicationContext.packageManager
        val drawable: Drawable = runCatching { pm.getApplicationIcon(packageName) }.getOrNull() ?: return null
        val out = renderRoundedSquare(drawable, 128)
        appBitmapCache[packageName] = out
        return out
    }

    private fun loadHighResDrawable(pm: PackageManager, packageName: String, banner: Boolean = false): Drawable? {
        val ai = runCatching { pm.getApplicationInfo(packageName, 0) }.getOrNull() ?: return null
        val resId = if (banner) ai.banner else ai.icon
        if (resId != 0) {
            val res = runCatching { pm.getResourcesForApplication(ai) }.getOrNull()
            if (res != null) {
                for (dpi in intArrayOf(DisplayMetrics.DENSITY_XXXHIGH, DisplayMetrics.DENSITY_XXHIGH, DisplayMetrics.DENSITY_XHIGH)) {
                    val d = runCatching { res.getDrawableForDensity(resId, dpi, null) }.getOrNull()
                    if (d != null) return d
                }
            }
        }
        return if (banner) runCatching { pm.getApplicationBanner(packageName) }.getOrNull()
        else runCatching { pm.getApplicationIcon(packageName) }.getOrNull()
    }

    private fun nativePixelSize(d: Drawable): Int = when (d) {
        is BitmapDrawable -> max(d.bitmap?.width ?: 0, d.bitmap?.height ?: 0)
        is AdaptiveIconDrawable -> 512
        else -> max(d.intrinsicWidth, d.intrinsicHeight)
    }

    fun loadAppIconSource(context: Context, packageName: String): AppIconSource? {
        appSourceCache[packageName]?.takeIf { !it.fullSquare.isRecycled }?.let { return it }
        val pm = context.applicationContext.packageManager
        val drawable: Drawable = loadHighResDrawable(pm, packageName, banner = false) ?: return null

        val out = appBitmapCache[packageName]?.takeIf { !it.isRecycled } ?: renderRoundedSquare(drawable, 128).also {
            appBitmapCache[packageName] = it
        }

        var fg: Bitmap? = null
        var fgNativePx = 0
        if (drawable is AdaptiveIconDrawable) {
            val fgDrawable = drawable.foreground?.constantState?.newDrawable() ?: drawable.foreground
            if (fgDrawable != null) {
                val fgSize = 320
                val fgRaw = Bitmap.createBitmap(fgSize, fgSize, Bitmap.Config.ARGB_8888)
                fgDrawable.setBounds(0, 0, fgSize, fgSize)
                fgDrawable.draw(Canvas(fgRaw))
                fg = extractIsolatedForeground(fgRaw)
                if (fg != null) fgNativePx = nativePixelSize(fgDrawable).coerceAtLeast(fg.width)
                fgRaw.recycle()
            }
        }
        if (fg == null) {
            val nativePx = nativePixelSize(drawable)
            val rawSize = if (nativePx in 1..256) nativePx.coerceAtLeast(128) else 256
            val raw = Bitmap.createBitmap(rawSize, rawSize, Bitmap.Config.ARGB_8888)
            drawable.setBounds(0, 0, rawSize, rawSize)
            drawable.draw(Canvas(raw))
            fg = extractIsolatedForeground(raw) ?: extractLogoFromBackground(raw)
            if (fg != null) fgNativePx = fg.width
            raw.recycle()
        }

        // Many Android TV apps ship low-res square icons (~72-96px) alongside sharp 320x180+ Leanback banners.
        // If the extracted icon logo is small, check whether the banner yields a higher-res clean isolated emblem.
        if (fg == null || fgNativePx < 140) {
            val bannerDrawable = loadHighResDrawable(pm, packageName, banner = true)
            if (bannerDrawable != null) {
                val bw = bannerDrawable.intrinsicWidth.takeIf { it in 160..640 } ?: 384
                val bh = bannerDrawable.intrinsicHeight.takeIf { it in 90..360 } ?: 216
                val bRaw = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
                bannerDrawable.setBounds(0, 0, bw, bh)
                bannerDrawable.draw(Canvas(bRaw))
                val bannerFg = extractIsolatedForeground(bRaw) ?: extractLogoFromBackground(bRaw)
                bRaw.recycle()
                if (bannerFg != null && (fg == null || bannerFg.width > fgNativePx + 24)) {
                    fg?.recycle()
                    fg = bannerFg
                } else {
                    bannerFg?.recycle()
                }
            }
        }

        val source = AppIconSource(out, fg)
        appSourceCache[packageName] = source
        return source
    }

    private fun renderRoundedSquare(drawable: Drawable, size: Int): Bitmap {
        val raw = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        drawable.setBounds(0, 0, size, size)
        drawable.draw(Canvas(raw))
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val path = Path().apply { addRoundRect(RectF(0f, 0f, size.toFloat(), size.toFloat()), size * 0.22f, size * 0.22f, Path.Direction.CW) }
        c.clipPath(path)
        c.drawBitmap(raw, 0f, 0f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        raw.recycle()
        return out
    }

    private fun extractLogoFromBackground(raw: Bitmap): Bitmap? {
        val w = raw.width
        val h = raw.height
        val px = IntArray(w * h)
        raw.getPixels(px, 0, w, 0, 0, w, h)

        val inset = (min(w, h) * 0.04f).roundToInt().coerceAtLeast(6)
        val patch = (min(w, h) * 0.04f).roundToInt().coerceAtLeast(8)

        fun samplePatch(x0: Int, y0: Int): FloatArray? {
            var sr = 0.0; var sg = 0.0; var sb = 0.0; var n = 0
            val rs = IntArray(patch * patch); val gs = IntArray(patch * patch); val bs = IntArray(patch * patch)
            for (y in y0 until (y0 + patch).coerceAtMost(h)) {
                val off = y * w
                for (x in x0 until (x0 + patch).coerceAtMost(w)) {
                    val c = px[off + x]
                    if (((c ushr 24) and 0xFF) < 200) continue
                    val r = (c ushr 16) and 0xFF; val g = (c ushr 8) and 0xFF; val b = c and 0xFF
                    sr += r; sg += g; sb += b
                    rs[n] = r; gs[n] = g; bs[n] = b; n++
                }
            }
            if (n < patch * patch / 2) return null
            val mr = (sr / n).toFloat(); val mg = (sg / n).toFloat(); val mb = (sb / n).toFloat()
            var vs = 0.0
            for (i in 0 until n) {
                val dr = rs[i] - mr; val dg = gs[i] - mg; val db = bs[i] - mb
                vs += 0.30 * dr * dr + 0.59 * dg * dg + 0.11 * db * db
            }
            val rms = kotlin.math.sqrt(vs / n).toFloat()
            return floatArrayOf(mr, mg, mb, rms)
        }

        val tl = samplePatch(inset, inset) ?: return null
        val tr = samplePatch(w - inset - patch, inset) ?: return null
        val bl = samplePatch(inset, h - inset - patch) ?: return null
        val br = samplePatch(w - inset - patch, h - inset - patch) ?: return null
        if (maxOf(tl[3], tr[3], bl[3], br[3]) > 24f) return null

        fun interpBg(x: Int, y: Int, ch: Int): Float {
            val u = (x.toFloat() / (w - 1)).coerceIn(0f, 1f)
            val v = (y.toFloat() / (h - 1)).coerceIn(0f, 1f)
            val top = tl[ch] + (tr[ch] - tl[ch]) * u
            val bot = bl[ch] + (br[ch] - bl[ch]) * u
            return top + (bot - top) * v
        }

        // Verify edge midpoints match the smooth 4-corner background (rejects busy edge-to-edge photos).
        val edgeChecks = listOf(w / 2 to inset, w / 2 to h - inset - 1, inset to h / 2, w - inset - 1 to h / 2)
        var edgeSq = 0.0
        for ((ex, ey) in edgeChecks) {
            val c = px[ey * w + ex]
            val dr = ((c ushr 16) and 0xFF) - interpBg(ex, ey, 0)
            val dg = ((c ushr 8) and 0xFF) - interpBg(ex, ey, 1)
            val db = (c and 0xFF) - interpBg(ex, ey, 2)
            edgeSq += 0.30 * dr * dr + 0.59 * dg * dg + 0.11 * db * db
        }
        if (kotlin.math.sqrt(edgeSq / edgeChecks.size) > 28.0) return null

        val outPx = IntArray(w * h)
        var minX = w; var minY = h; var maxX = -1; var maxY = -1
        var fgCount = 0; var borderTotal = 0; var borderFg = 0
        val bRing = 4
        for (y in 0 until h) {
            val rowOff = y * w
            val isBorderY = y < bRing || y >= h - bRing
            for (x in 0 until w) {
                val c = px[rowOff + x]
                val a = (c ushr 24) and 0xFF
                val isBorder = isBorderY || x < bRing || x >= w - bRing
                if (isBorder) borderTotal++
                if (a < 16) continue
                val r = (c ushr 16) and 0xFF; val g = (c ushr 8) and 0xFF; val b = c and 0xFF
                val dr = r - interpBg(x, y, 0)
                val dg = g - interpBg(x, y, 1)
                val db = b - interpBg(x, y, 2)
                val dist = kotlin.math.sqrt(0.30f * dr * dr + 0.59f * dg * dg + 0.11f * db * db)
                val t = ((dist - 20f) / 20f).coerceIn(0f, 1f)
                val s = t * t * (3f - 2f * t)
                val fgA = (a * s).roundToInt().coerceIn(0, 255)
                if (fgA >= 64) {
                    fgCount++
                    if (isBorder) borderFg++
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
                if (fgA > 0) outPx[rowOff + x] = (fgA shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        if (maxX < minX || maxY < minY) return null
        val fgFrac = fgCount.toFloat() / (w * h)
        val borderFrac = if (borderTotal > 0) borderFg.toFloat() / borderTotal else 1f
        if (fgFrac < 0.025f || fgFrac > 0.72f || borderFrac > 0.15f) return null

        val bw = maxX - minX + 1
        val bh = maxY - minY + 1
        val margin = (max(bw, bh) * 0.04f).roundToInt().coerceAtLeast(3)
        val cx = (minX - margin).coerceAtLeast(0)
        val cy = (minY - margin).coerceAtLeast(0)
        val cw = (bw + margin * 2).coerceAtMost(w - cx)
        val ch = (bh + margin * 2).coerceAtMost(h - cy)
        val full = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        full.setPixels(outPx, 0, w, 0, 0, w, h)
        val cropped = Bitmap.createBitmap(full, cx, cy, cw, ch)
        full.recycle()
        return cropped
    }

    private fun extractIsolatedForeground(raw: Bitmap): Bitmap? {
        val w = raw.width
        val h = raw.height
        val px = IntArray(w * h)
        raw.getPixels(px, 0, w, 0, 0, w, h)
        var minX = w
        var minY = h
        var maxX = -1
        var maxY = -1
        var opaque = 0
        var borderTotal = 0
        var borderOpaque = 0
        for (y in 0 until h) {
            val rowOff = y * w
            val isBorderY = y < 2 || y >= h - 2
            for (x in 0 until w) {
                val a = (px[rowOff + x] ushr 24) and 0xFF
                val isBorder = isBorderY || x < 2 || x >= w - 2
                if (isBorder) {
                    borderTotal++
                    if (a >= 32) borderOpaque++
                }
                if (a >= 24) {
                    opaque++
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }
        if (maxX < minX || maxY < minY) return null
        val total = (w * h).toFloat()
        val opaqueFrac = opaque / total
        val borderFrac = if (borderTotal > 0) borderOpaque.toFloat() / borderTotal else 1f
        if (borderFrac > 0.18f || opaqueFrac < 0.025f || opaqueFrac > 0.78f) return null
        val bw = maxX - minX + 1
        val bh = maxY - minY + 1
        val margin = (max(bw, bh) * 0.04f).roundToInt().coerceAtLeast(2)
        val cx = (minX - margin).coerceAtLeast(0)
        val cy = (minY - margin).coerceAtLeast(0)
        val cw = (bw + margin * 2).coerceAtMost(w - cx)
        val ch = (bh + margin * 2).coerceAtMost(h - cy)
        return Bitmap.createBitmap(raw, cx, cy, cw, ch)
    }

    fun peekAppIconSource(packageName: String, glass: Boolean): AppIconSource? =
        if (glass) appSourceCache[packageName]?.takeIf { !it.fullSquare.isRecycled }
        else appBitmapCache[packageName]?.takeIf { !it.isRecycled }?.let { AppIconSource(it, null) }

    fun resolve(context: Context, iconKey: String, action: TileAction, appIconGlass: Boolean = true): TileIconArt {
        if (iconKey == "app_icon" && action is TileAction.App) {
            return TileIconArt.AppBitmap(
                packageName = action.packageName,
                glass = appIconGlass,
                initialSource = peekAppIconSource(action.packageName, appIconGlass),
            )
        }
        if (iconKey.startsWith("custom:")) {
            val file = iconKey.removePrefix("custom:")
            loadCustomBitmap(context, file)?.let {
                return TileIconArt.CustomBitmap(it, "custom:$file")
            }
        }
        resForBuiltIn(iconKey)?.let { return TileIconArt.VectorRes(it) }
        return TileIconArt.VectorRes(if (action is TileAction.App) R.drawable.ic_cw_apps else R.drawable.ic_cw_hdmi)
    }
}
