package com.clearway.tv

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.util.Log
import android.view.accessibility.AccessibilityEvent

class PowerService : AccessibilityService() {

    override fun onServiceConnected() {
        instance = this
        Log.i(TAG, "PowerService connected")
    }

    override fun onUnbind(intent: Intent?): Boolean {
        instance = null
        Log.i(TAG, "PowerService disconnected")
        return super.onUnbind(intent)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event != null) ScreenWatch.onEvent(this, event)
    }

    override fun onInterrupt() = Unit

    companion object {
        private const val TAG = "Clearway"

        @Volatile
        private var instance: PowerService? = null

        val isConnected: Boolean get() = instance != null

        fun startActivityFromService(intent: Intent): Boolean {
            val service = instance ?: return false
            return try {
                service.startActivity(intent)
                true
            } catch (e: Exception) {
                Log.w(TAG, "Service-context launch failed", e)
                false
            }
        }

        fun pressHome(): Boolean = instance?.performGlobalAction(GLOBAL_ACTION_HOME) ?: false

        fun isHomeOnScreen(): Boolean? = instance?.let { service ->
            try {
                service.windows.any { it.root?.packageName == service.packageName }
            } catch (_: Exception) {
                null
            }
        }

        fun findNoSignal(): String? = instance?.let { ScreenWatch.findNoSignal(it) }

        fun powerOff(): Boolean {
            val service = instance ?: run {
                Log.w(TAG, "Power off requested, but PowerService is not enabled")
                return false
            }
            Log.i(TAG, "Power off")
            return service.performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
        }
    }
}
