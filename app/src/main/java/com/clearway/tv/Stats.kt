package com.clearway.tv

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.time.LocalDate

object Stats {
    private const val TAG = "Clearway"
    private lateinit var sp: SharedPreferences

    var todayMinutes by mutableStateOf<Map<String, Int>>(emptyMap())
        private set

    var weekMinutes by mutableStateOf<Map<String, Int>>(emptyMap())
        private set

    private val pendingMs = mutableMapOf<String, Long>()
    private var pendingDate: LocalDate = LocalDate.now()
    private var lastTickAt = 0L
    private var lastFlushAt = 0L

    fun init(context: Context) {
        sp = context.applicationContext.getSharedPreferences("clearway_stats", Context.MODE_PRIVATE)
        prune()
        publish()
    }

    fun tick(now: Long, label: String?) {
        val dt = if (lastTickAt == 0L) 0L else (now - lastTickAt).coerceAtMost(2_000L)
        lastTickAt = now
        val today = LocalDate.now()
        if (today != pendingDate) {
            flush(now)
            pendingDate = today
            prune()
        }
        if (label != null && dt > 0) pendingMs[label] = (pendingMs[label] ?: 0L) + dt
        if (pendingMs.isNotEmpty() && now - lastFlushAt >= STATS_FLUSH_SECONDS * 1000L) flush(now)
    }

    private fun flush(now: Long) {
        lastFlushAt = now
        if (pendingMs.isEmpty()) return
        val edit = sp.edit()
        for ((label, ms) in pendingMs.toMap()) {
            val whole = ms / 1000
            if (whole == 0L) continue
            val key = "$pendingDate|$label"
            edit.putLong(key, sp.getLong(key, 0L) + whole)
            pendingMs[label] = ms - whole * 1000
        }
        edit.apply()
        publish()
    }

    private fun prune() {
        val oldest = LocalDate.now().minusDays(STATS_KEEP_DAYS - 1L)
        val edit = sp.edit()
        for (key in sp.all.keys) {
            val date = runCatching { LocalDate.parse(key.substringBefore('|')) }.getOrNull()
            if (date == null || date.isBefore(oldest)) edit.remove(key)
        }
        edit.apply()
    }

    private fun publish() {
        val today = LocalDate.now().toString()
        val t = mutableMapOf<String, Long>()
        val w = mutableMapOf<String, Long>()
        for ((key, v) in sp.all) {
            val secs = v as? Long ?: continue
            val label = key.substringAfter('|')
            w[label] = (w[label] ?: 0L) + secs
            if (key.startsWith("$today|")) t[label] = (t[label] ?: 0L) + secs
        }
        val newToday = t.mapValues { (it.value / 60).toInt() }
        val newWeek = w.mapValues { (it.value / 60).toInt() }
        if (newToday != todayMinutes) todayMinutes = newToday
        if (newWeek != weekMinutes) weekMinutes = newWeek
        Log.d(TAG, "[stats] today=$newToday week=$newWeek")
    }
}
