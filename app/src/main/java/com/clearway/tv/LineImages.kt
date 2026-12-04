package com.clearway.tv

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AColor
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.text.style.TypefaceSpan
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext

data class LineSpec(val textPx: Float, val lineHPx: Float, val maxPx: Int, val dotExtraPx: Int, val alpha: Float = ROTATING_LINE_ALPHA, val tabular: Boolean = false)

class LineImage(val image: ImageBitmap, val textW: Int, val h: Int, val halo: ImageBitmap? = null, val haloPad: Int = 0)

object LineImages {
    private data class Key(val word: String?, val text: String, val amber: Boolean, val spec: LineSpec)
    private val cache = ConcurrentHashMap<Key, LineImage>()
    private val dispatcher = Executors.newSingleThreadExecutor { r -> Thread(r, "line-render").apply { priority = Thread.MIN_PRIORITY } }.asCoroutineDispatcher()

    var version by mutableIntStateOf(0)
        private set

    fun peek(e: LineEntry, spec: LineSpec): LineImage? { version; return cache[Key(e.word, e.text, e.amber, spec)] }

    suspend fun ensure(ctx: Context, e: LineEntry, spec: LineSpec): LineImage {
        val key = Key(e.word, e.text, e.amber, spec)
        cache[key]?.let { return it }
        val img = withContext(dispatcher) { cache[key] ?: render(ctx, e, spec).also { cache[key] = it } }
        version++
        return img
    }

    suspend fun prefetch(ctx: Context, entries: List<LineEntry>, spec: LineSpec) {
        for (e in entries) ensure(ctx, e, spec)
        val keep = entries.map { Key(it.word, it.text, it.amber, spec) }.toSet()
        cache.keys.removeAll { it.spec == spec && it !in keep }   // only this spec's entries: the date line keeps its own
    }

    private fun render(ctx: Context, e: LineEntry, spec: LineSpec): LineImage {
        val maxAvail = spec.maxPx - if (e.amber) spec.dotExtraPx else 0
        val paint = TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.SUBPIXEL_TEXT_FLAG).apply {
            typeface = GridFonts.medium(ctx); textSize = spec.textPx
            color = AColor.argb((spec.alpha * 255f + 0.5f).toInt(), 255, 255, 255)
            if (spec.tabular) fontFeatureSettings = "tnum"
        }
        val text = SpannableStringBuilder()
        e.word?.let { w ->
            text.append(w)
            text.setSpan(TypefaceSpan(GridFonts.semibold(ctx)), 0, w.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            text.setSpan(ForegroundColorSpan(AColor.argb((ROTATING_LINE_WORD_ALPHA * 255f + 0.5f).toInt(), 255, 255, 255)), 0, w.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        text.append(e.text)
        fun layout(w: Int, limited: Boolean) = StaticLayout.Builder.obtain(text, 0, text.length, paint, w.coerceAtLeast(1))
            .setAlignment(Layout.Alignment.ALIGN_CENTER).setIncludePad(false)
            .apply { if (limited) setMaxLines(ROTATE_LINE_MAX_LINES).setEllipsize(TextUtils.TruncateAt.END) }
            .build()
        // Narrowest width at which the text still fits in ROTATE_LINE_MAX_LINES lines (near-equal lines, no orphan word); text that
        // needs more lines even at the max width keeps it and ellipsizes. Single lines take their natural width.
        var w = maxAvail
        val full = layout(maxAvail, false).lineCount
        if (full in 2..ROTATE_LINE_MAX_LINES) {
            var lo = maxAvail / 3
            var hi = maxAvail
            while (hi - lo > 2) {
                val mid = (lo + hi) / 2
                if (layout(mid, false).lineCount > ROTATE_LINE_MAX_LINES) lo = mid else hi = mid
            }
            w = minOf(hi + 1, maxAvail)
        }
        var l = layout(w, true)
        if (l.lineCount == 1) {
            w = minOf(Math.ceil(l.getLineWidth(0).toDouble()).toInt() + 1, maxAvail)
            l = layout(w, true)
        }
        val lines = l.lineCount
        val lineH = spec.lineHPx
        val fm = paint.fontMetrics
        val glyphH = fm.descent - fm.ascent
        val bottomPad = Math.ceil(maxOf(0f, fm.bottom - fm.descent).toDouble()).toInt() + 2
        val height = Math.ceil((lines * lineH).toDouble()).toInt() + bottomPad
        val bmp = Bitmap.createBitmap(w, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        for (i in 0 until lines) {
            // Render each wrapped line in isolation so adjacent lines' ascenders/descenders never bleed across bands.
            val start = l.getLineStart(i)
            val ellipsized = l.getEllipsisCount(i) > 0
            val rawEnd = if (ellipsized) start + l.getEllipsisStart(i) else l.getLineEnd(i)
            var end = rawEnd
            while (end > start && text[end - 1].isWhitespace()) end--
            val lineText = SpannableStringBuilder(text.subSequence(start, end))
            if (ellipsized) lineText.append('\u2026')
            val single = StaticLayout.Builder.obtain(lineText, 0, lineText.length, paint, w.coerceAtLeast(1))
                .setAlignment(Layout.Alignment.ALIGN_CENTER).setIncludePad(false).setMaxLines(1)
                .build()
            val target = i * lineH + (lineH - glyphH) / 2f - fm.ascent
            canvas.save()
            canvas.translate(0f, target - single.getLineBaseline(0))
            single.draw(canvas)
            canvas.restore()
        }
        // Photo themes: a soft dark halo (the text's blurred alpha, pre-rendered here, so nothing blurs at draw time), drawn black behind the text.
        val pad = Math.ceil(PHOTO_TEXT_HALO_BLUR_PX * 2.0).toInt()
        val off = IntArray(2)
        val blurred = bmp.extractAlpha(android.graphics.Paint().apply { maskFilter = android.graphics.BlurMaskFilter(PHOTO_TEXT_HALO_BLUR_PX, android.graphics.BlurMaskFilter.Blur.NORMAL) }, off)
        val halo = Bitmap.createBitmap(w + 2 * pad, height + 2 * pad, Bitmap.Config.ARGB_8888)
        val hp = android.graphics.Paint().apply { color = AColor.argb((PHOTO_TEXT_HALO_ALPHA * 255f + 0.5f).toInt(), 0, 0, 0) }
        Canvas(halo).apply {
            // twice: the blurred alpha of 70%-alpha text is faint on its own
            drawBitmap(blurred, (pad + off[0]).toFloat(), (pad + off[1]) + PHOTO_TEXT_HALO_DY_PX, hp)
            drawBitmap(blurred, (pad + off[0]).toFloat(), (pad + off[1]) + PHOTO_TEXT_HALO_DY_PX, hp)
        }
        blurred.recycle()
        return LineImage(bmp.asImageBitmap(), w, height, halo.asImageBitmap(), pad)
    }
}
