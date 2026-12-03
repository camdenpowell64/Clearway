package com.clearway.tv

import android.content.Context
import android.text.Html
import android.util.Log
import android.util.Xml
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import java.net.HttpURLConnection
import java.net.URL

data class WordOfDay(val word: String, val definition: String?, val example: String? = null)

object WordOfDayRepo {
    private const val TAG = "Clearway"
    private const val FEED = "https://www.merriam-webster.com/wotd/feed/rss2"
    private const val PREFS = "wotd"

    fun cached(context: Context): WordOfDay? {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val word = p.getString("word", null) ?: return null
        return WordOfDay(word, p.getString("def", null), p.getString("ex", null))
    }

    suspend fun fetch(context: Context): WordOfDay? = withContext(Dispatchers.IO) {
        runCatching {
            val conn = (URL(FEED).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8_000
                readTimeout = 8_000
            }
            try {
                conn.inputStream.use { parseFirstItem(it) }
            } finally {
                conn.disconnect()
            }
        }.onFailure { Log.w(TAG, "Word of the Day fetch failed", it) }
            .getOrNull()
            ?.also { save(context, it) }
    }

    private fun parseFirstItem(input: java.io.InputStream): WordOfDay? {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(input, null)
        var inItem = false
        var word: String? = null
        var def: String? = null
        var ex: String? = null
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> when (parser.name) {
                    "item" -> inItem = true
                    "title" -> if (inItem && word == null) word = parser.nextText().trim()
                    "merriam:shortdef" -> if (inItem && def == null) def = clean(parser.nextText())
                    "description" -> if (inItem && ex == null) ex = extractExample(parser.nextText())
                }
                XmlPullParser.END_TAG -> if (parser.name == "item" && inItem) break   // only the newest item
            }
            event = parser.next()
        }
        return word?.takeIf { it.isNotBlank() }?.let { WordOfDay(it, def?.takeIf { d -> d.isNotBlank() }, ex) }
    }

    private fun clean(s: String) = s.replace(Regex("<[^>]+>"), "").replace(Regex("\\s+"), " ").trim()

    private fun extractExample(html: String): String? {
        fun text(h: String) = Html.fromHtml(h, Html.FROM_HTML_MODE_LEGACY).toString().replace(Regex("\\s+"), " ").trim()
        val candidates = buildList {
            Regex("<p>\\s*//\\s*(.*?)</p>", RegexOption.DOT_MATCHES_ALL).find(html)?.let { add(text(it.groupValues[1])) }
            Regex("Examples:</strong><br />\\s*<p>(.*?)</p>", RegexOption.DOT_MATCHES_ALL).find(html)?.let {
                // Drop the leading quote mark and the trailing "— Publication, date" attribution.
                add(text(it.groupValues[1]).substringBefore(" \u2014 ").trim('\u201C', '\u201D', ' '))
            }
        }.filter { it.isNotBlank() }
        val fit = candidates.firstOrNull { it.length <= WOTD_EXAMPLE_MAX_CHARS }
        if (fit != null) return fit
        val long = candidates.firstOrNull() ?: return null
        val cut = long.take(WOTD_EXAMPLE_MAX_CHARS - 1).substringBeforeLast(' ').trimEnd(',', ';', ':', ' ', '.')
        return "$cut\u2026"
    }

    private fun save(context: Context, w: WordOfDay) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("word", w.word)
            .putString("def", w.definition)
            .putString("ex", w.example)
            .apply()
    }
}
