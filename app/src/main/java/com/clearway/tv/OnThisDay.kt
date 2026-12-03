package com.clearway.tv

import android.content.Context
import android.text.Html
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.LocalDateTime

object OnThisDay {
    private const val TAG = "Clearway"
    private const val PREFS = "onthisday"

    private val _item = MutableStateFlow<LineItem?>(null)
    val item: StateFlow<LineItem?> = _item.asStateFlow()

    private val GRIM = Regex(
        "\\b(kill\\w*|dead|death\\w*|die[ds]?|dying|crash\\w*|bomb\\w*|massacre\\w*|attack\\w*|disaster\\w*|earthquake\\w*|" +
            "explo\\w+|shoot\\w*|shot|assassinat\\w*|execut\\w*|murder\\w*|genocide|war|wars|battle\\w*|invasion|invade\\w*|" +
            "sank|sunk|fire|fires|terror\\w*|hostage\\w*|slave\\w*|mutin\\w*|riot\\w*|coup|siege|fatal\\w*|victims?|casualt\\w*|hurricane|tsunami|collapse\\w*)\\b",
        RegexOption.IGNORE_CASE,
    )

    private fun cached(context: Context, today: LocalDate): String? {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return if (p.getString("date", null) == today.toString()) p.getString("text", null) else null
    }

    suspend fun run(context: Context) {
        while (true) {
            val today = LocalDate.now()
            var text = cached(context, today)
            if (text == null) {
                text = fetch(today)
                if (text != null) {
                    context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                        .putString("date", today.toString()).putString("text", text).apply()
                }
            }
            if (text != null) {
                _item.value = LineItem(LINE_PRIO_OTD, text)
                Log.i(TAG, "[otd] $text")
                // Sleep to just after local midnight.
                val next = LocalDateTime.now().toLocalDate().plusDays(1).atStartOfDay().plusMinutes(1)
                delay(java.time.Duration.between(LocalDateTime.now(), next).toMillis().coerceAtLeast(60_000L))
            } else {
                delay(60 * 60_000L)   // failed: keep the last value, retry in an hour
            }
        }
    }

    private suspend fun fetch(day: LocalDate): String? = withContext(Dispatchers.IO) {
        runCatching {
            val mm = "%02d".format(day.monthValue)
            val dd = "%02d".format(day.dayOfMonth)
            val conn = (URL("https://en.wikipedia.org/api/rest_v1/feed/onthisday/selected/$mm/$dd").openConnection() as HttpURLConnection).apply {
                connectTimeout = 8_000
                readTimeout = 8_000
                setRequestProperty("User-Agent", HTTP_USER_AGENT)
                setRequestProperty("Accept", "application/json")
            }
            val body = try { conn.inputStream.bufferedReader().use { it.readText() } } finally { conn.disconnect() }
            pick(JSONObject(body), day)
        }.onFailure { Log.w(TAG, "[otd] fetch failed: ${it.javaClass.simpleName}") }.getOrNull()
    }

    private fun pick(json: JSONObject, day: LocalDate): String? {
        val arr = json.getJSONArray("selected")
        data class Ev(val year: Int, val text: String)
        val all = List(arr.length()) { i ->
            val e = arr.getJSONObject(i)
            val t = Html.fromHtml(e.getString("text"), Html.FROM_HTML_MODE_LEGACY).toString()
                .replace(Regex("\\s*\\((pictured|shown)[^)]*\\)"), "").replace(Regex("\\s+"), " ").trim()
            Ev(e.getInt("year"), t)
        }.filter { it.text.isNotBlank() }
        val clean = all.filter { !GRIM.containsMatchIn(it.text) }
        val short = clean.filter { it.text.length <= OTD_MAX_CHARS }
        // Day-of-year index keeps the pick stable all day without needing state.
        val chosen = short.takeIf { it.isNotEmpty() }?.let { it[day.dayOfYear % it.size] }
            ?: clean.minByOrNull { it.text.length }
            ?: all.minByOrNull { it.text.length }
            ?: return null
        var t = chosen.text
        if (t.length > OTD_MAX_CHARS) {
            t = t.take(OTD_MAX_CHARS - 1).substringBeforeLast(' ').trimEnd(',', ';', ':', ' ', '.') + "…"
        }
        return "On this day in ${chosen.year}: $t"
    }
}
