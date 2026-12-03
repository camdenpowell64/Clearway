package com.clearway.tv

import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import kotlin.math.ceil

object Standby {
    private const val TAG = "Clearway"

    var standbyWarning by mutableIntStateOf(0)
        private set

    var sleepRemainingMinutes by mutableIntStateOf(0)
        private set

    private var lastKeyAt = SystemClock.elapsedRealtime()
    private var lastTickAt = 0L
    private var wasShowing = false
    private var sleepEnd = 0L   // wall clock ms, 0 = none

    fun load() {
        val end = Prefs.sleepEndsAt
        val now = System.currentTimeMillis()
        if (end > now) {
            sleepEnd = end
            sleepRemainingMinutes = ceil((end - now) / 60_000.0).toInt()
            Log.i(TAG, "[sleep] restored timer: $sleepRemainingMinutes min left")
        } else if (end != 0L) {
            Prefs.sleepEndsAt = 0L
            Prefs.sleepPreset = 0
        }
    }

    fun onKey() {
        lastKeyAt = SystemClock.elapsedRealtime()
        if (standbyWarning != 0) {
            standbyWarning = 0
            Log.i(TAG, "[standby] warning cancelled")
        }
    }

    fun cycleSleepTimer() {
        val steps = listOf(0) + SLEEP_TIMER_PRESETS
        val next = steps[(steps.indexOf(Prefs.sleepPreset).coerceAtLeast(0) + 1) % steps.size]
        setSleepTimer(next)
    }

    fun cancelSleepTimer() {
        setSleepTimer(0)
        Log.i(TAG, "[standby] sleep timer cancelled")
    }

    fun setSleepTimer(minutes: Int) {
        Prefs.sleepPreset = minutes
        sleepEnd = if (minutes == 0) 0L else System.currentTimeMillis() + minutes * 60_000L
        Prefs.sleepEndsAt = sleepEnd
        sleepRemainingMinutes = minutes
        Log.i(TAG, if (minutes == 0) "[sleep] timer off" else "[sleep] timer set: $minutes min")
    }

    fun tick(now: Long, homeShowing: Boolean, inputActive: Boolean) {
        val gap = if (lastTickAt == 0L) 0L else now - lastTickAt
        lastTickAt = now
        if (gap > 5_000L) {
            lastKeyAt = now   // the device was asleep; count idle time from the wake
            Log.i(TAG, "[standby] idle clock reset after a ${gap / 1000}s gap")
        }
        tickSleep()
        tickAutoStandby(now, homeShowing, inputActive)
    }

    private fun tickSleep() {
        if (sleepEnd == 0L) return
        val left = sleepEnd - System.currentTimeMillis()
        if (left <= 0L) {
            Log.i(TAG, "[sleep] timer expired: standby")
            sleepEnd = 0L
            Prefs.sleepEndsAt = 0L
            Prefs.sleepPreset = 0
            sleepRemainingMinutes = 0
            PowerService.powerOff()
            return
        }
        val minutes = ceil(left / 60_000.0).toInt()
        if (minutes != sleepRemainingMinutes) sleepRemainingMinutes = minutes
    }

    private fun tickAutoStandby(now: Long, homeShowing: Boolean, inputActive: Boolean) {
        if (homeShowing && !wasShowing) lastKeyAt = now   // Clearway just appeared: count from now
        wasShowing = homeShowing
        val minutes = Prefs.autoStandbyMinutes
        if (minutes <= 0 || !homeShowing || inputActive) {
            if (standbyWarning != 0) standbyWarning = 0
            return
        }
        val left = minutes * 60_000L - (now - lastKeyAt)
        when {
            left <= 0L -> {
                Log.i(TAG, "[standby] no remote activity for $minutes min on Clearway: standby")
                standbyWarning = 0
                lastKeyAt = now
                PowerService.powerOff()
            }
            left <= STANDBY_WARNING_SECONDS * 1000L -> {
                val secs = ceil(left / 1000.0).toInt()
                if (secs != standbyWarning) {
                    if (standbyWarning == 0) Log.i(TAG, "[standby] warning: standby in ${secs}s unless a key is pressed")
                    standbyWarning = secs
                }
            }
            else -> if (standbyWarning != 0) standbyWarning = 0
        }
    }
}
