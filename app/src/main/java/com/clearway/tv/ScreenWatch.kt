package com.clearway.tv

import android.accessibilityservice.AccessibilityService
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

object ScreenWatch {
    private const val TAG = "Clearway"
    private val TV_SYSTEM_PACKAGES = Regex("(?i)(tcl|mediatek|sony|hisense|philips|realtek|amlogic|tvinput|tvcenter|livetv|android\\.tv)")
    private val NO_SIGNAL = Regex("(?i)(no signal|check the input|input connection|no input|nosignal|no_signal)")
    private const val EVENT_HIT_VALID_MS = 5_000L
    private val SIGNAL_LOCK = Regex("(?i)(\\d{3,4}\\s*x\\s*\\d{3,4}\\s*@|\\d{3,4}p\\s*@)")

    @Volatile
    var lastSignalLockAt = 0L
        private set

    private var lastSummary = ""
    private var lastEventSummary = ""
    @Volatile private var eventHitAt = 0L
    @Volatile private var eventHitText: String? = null

    fun onEvent(service: AccessibilityService, event: AccessibilityEvent) {
        if (InputMonitor.homeShowing || !Prefs.fastNoSignalReturn) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg == service.packageName || !TV_SYSTEM_PACKAGES.containsMatchIn(pkg)) return

        val texts = mutableListOf<String>()
        event.text?.forEach { if (!it.isNullOrBlank()) texts += it.toString() }
        event.contentDescription?.let { if (it.isNotBlank()) texts += it.toString() }
        event.source?.let { collect(it, texts, 0) }

        val summary = "${AccessibilityEvent.eventTypeToString(event.eventType)} from $pkg: ${texts.distinct().take(30)}"
        if (summary != lastEventSummary) {
            log("event $summary")
            lastEventSummary = summary
        }
        noteSignalLock(texts)
        texts.firstOrNull { NO_SIGNAL.containsMatchIn(it) }?.let {
            eventHitAt = SystemClock.elapsedRealtime()
            eventHitText = it
        }
    }

    fun findNoSignal(service: AccessibilityService): String? {
        if (!Prefs.fastNoSignalReturn) return null
        val texts = mutableListOf<String>()
        val otherApps = sortedSetOf<String>()
        try {
            for (w in service.windows) {
                val root = w.root ?: continue
                val pkg = root.packageName?.toString() ?: continue
                if (pkg == service.packageName) continue
                if (TV_SYSTEM_PACKAGES.containsMatchIn(pkg)) collect(root, texts, 0) else otherApps += pkg
            }
        } catch (e: Exception) {
            Log.w(TAG, "[screen] window scan failed", e)
        }
        val summary = "on screen: TV-app text=${texts.distinct().take(30)}; other apps=$otherApps"
        if (summary != lastSummary) {
            log(summary)
            lastSummary = summary
        }
        noteSignalLock(texts)
        texts.firstOrNull { NO_SIGNAL.containsMatchIn(it) }?.let { return it }
        if (SystemClock.elapsedRealtime() - eventHitAt <= EVENT_HIT_VALID_MS) return eventHitText
        return null
    }

    private fun noteSignalLock(texts: List<String>) {
        if (texts.any { SIGNAL_LOCK.containsMatchIn(it) }) lastSignalLockAt = SystemClock.elapsedRealtime()
    }

    private fun collect(node: AccessibilityNodeInfo, out: MutableList<String>, depth: Int) {
        if (depth > 25 || out.size > 80) return
        node.text?.let { if (it.isNotBlank()) out += it.toString() }
        node.contentDescription?.let { if (it.isNotBlank()) out += it.toString() }
        node.viewIdResourceName?.let { if (it.contains("signal", ignoreCase = true)) out += "id:$it" }
        for (i in 0 until node.childCount) node.getChild(i)?.let { collect(it, out, depth + 1) }
    }

    private fun log(msg: String) = Log.i(TAG, "[screen] $msg")
}
