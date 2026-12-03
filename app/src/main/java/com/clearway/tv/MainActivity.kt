package com.clearway.tv

import android.content.Intent
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.KeyEvent
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.darkColorScheme
import java.lang.ref.WeakReference

class MainActivity : ComponentActivity() {

    companion object {
        private val mainHandler = Handler(Looper.getMainLooper())
        @Volatile private var activeRef: WeakReference<MainActivity>? = null

        fun requestRestart() {
            mainHandler.post {
                val act = activeRef?.get() ?: return@post
                if (!act.isFinishing && !act.isDestroyed) act.recreate()
            }
        }
    }

    private var resumeTick by mutableIntStateOf(0)
    private var onScreen by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        activeRef = WeakReference(this)

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        applyStageWindowBackground()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    SetupState.isOpen -> SetupState.close()
                    AppsSheetState.isOpen -> AppsSheetState.close()
                    WelcomeTipsState.isOpen -> WelcomeTipsState.dismiss()
                    KeyCombos.settingsOpen -> KeyCombos.closeSettings()
                    CalAgenda.isOpen -> CalAgenda.close()
                }
            }
        })

        InputSwitcher.logInputs(this)
        if (LATENCY_LOG) startLatencyLog()

        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                HomeScreen(
                    tiles = UserConfig.dockTiles,
                    resumeTick = resumeTick,
                    visible = onScreen,
                    onTile = ::onTile,
                    onPowerOff = ::powerOff,
                )
            }
        }
    }

    @Volatile private var latKey = 0L
    private var latFrames = 0

    private fun startLatencyLog() {
        window.addOnFrameMetricsAvailableListener({ _, fm, _ ->
            val k = latKey
            if (k == 0L) return@addOnFrameMetricsAvailableListener
            val vs = fm.getMetric(android.view.FrameMetrics.INTENDED_VSYNC_TIMESTAMP) / 1_000_000.0
            if (vs < k) return@addOnFrameMetricsAvailableListener
            val dur = fm.getMetric(android.view.FrameMetrics.TOTAL_DURATION) / 1_000_000.0
            latFrames++
            Log.i("Clearway", "[lat] frame#$latFrames end=${"%.1f".format(vs + dur - k)} ms (dur ${"%.1f".format(dur)})")
            if (latFrames >= 2) { latFrames = 0; latKey = 0L }
        }, android.os.Handler(android.os.Looper.getMainLooper()))
    }

    private fun applyStageWindowBackground() {
        window.setBackgroundDrawable(ColorDrawable(stageBase(currentNightStage(this)).toArgb()))
    }

    private var swallowBackUp = false

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        Standby.onKey()
        SheetMotion.lastKeyMs = android.os.SystemClock.uptimeMillis()
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) SheetMotion.keys++
        if (LATENCY_LOG && event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) latKey = event.eventTime
        if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP && swallowBackUp) {
            swallowBackUp = false
            return true
        }
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 && KeyCombos.onKeyDown(event.keyCode, event.eventTime)) {
            if (event.keyCode == KeyEvent.KEYCODE_BACK) swallowBackUp = true
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        applyStageWindowBackground()
        Standby.onKey()
        resumeTick++
    }

    override fun onStart() {
        super.onStart()
        applyStageWindowBackground()
        Standby.onKey()
        BouncerInfo.refreshDay()
        onScreen = true
        NetStatus.start(this)
        InputMonitor.homeVisible = true
        InputMonitor.activeInputId = null
    }

    override fun onStop() {
        onScreen = false
        NetStatus.stop()
        KeyCombos.closeSettings()
        CalAgenda.close()
        SetupState.close()
        AppsSheetState.close()
        WelcomeTipsState.hide()
        InputMonitor.homeVisible = false
        InputMonitor.onHomeHidden()
        super.onStop()
    }

    override fun onDestroy() {
        if (activeRef?.get() === this) activeRef = null
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        resumeTick++
    }

    private fun powerOff() {
        if (!PowerService.powerOff()) {
            Toast.makeText(this, "Enable Clearway power control in Settings \u2192 Accessibility.", Toast.LENGTH_LONG).show()
        }
    }

    private fun onTile(tile: Tile) {
        when (val action = tile.action) {
            is TileAction.Hdmi -> InputSwitcher.switchTo(this, action, tile.label)
            is TileAction.App -> InputSwitcher.launchApp(this, action.packageName, tile.label)
            TileAction.OpenApps -> AppsSheetState.open()
            TileAction.OpenSettings -> InputSwitcher.openSettings(this)
        }
    }
}
