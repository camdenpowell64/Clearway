package com.clearway.tv

import android.content.Context
import android.content.Intent
import android.media.tv.TvInputInfo
import android.media.tv.TvInputManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import androidx.compose.runtime.mutableStateMapOf

object InputMonitor {
    private const val TAG = "Clearway"
    private const val POLL_MS = 1_000L
    private const val HEARTBEAT_MS = 5 * 60_000L
    private const val ADOPT_WINDOW_MS = 60_000L

    private val handler = Handler(Looper.getMainLooper())
    private val lastStates = mutableMapOf<String, Int>()
    private val parents = mutableMapOf<String, String?>()
    private val labels = mutableMapOf<String, String>()
    private var started = false
    private var startedAt = 0L
    private lateinit var appContext: Context

    private var armed = false
    private var armedAt = 0L
    private var downSince: Long? = null
    private var noSignalSince: Long? = null
    private val connectedAt = mutableMapOf<String, Long>()

    @Volatile
    private var ignoreOnlineBefore = 0L

    fun markLeavingForNonInput() {
        ignoreOnlineBefore = SystemClock.elapsedRealtime()
    }

    private var lastHomeShownAt = 0L

    @Volatile
    var homeVisible = false

    @Volatile
    var homeShowing = true
        private set

    private var unmanagedNoSignalSince: Long? = null

    @Volatile
    var activeInputId: String? = null
        set(value) {
            if (field == value) return
            field = value
            if (value != null) Prefs.lastInputId = value
            armed = false
            downSince = null
            noSignalSince = null
            log(if (value == null) "ACTIVE input cleared" else "ACTIVE input is now ${describe(value)}")
        }

    val consoleOn = mutableStateMapOf<String, Boolean>()
    private val consoleRaw = mutableMapOf<String, Boolean>()
    private val consoleChangedAt = mutableMapOf<String, Long>()
    private var tilePorts: List<Pair<String, String>> = emptyList()
    private var tilePortsFor: Set<String> = emptySet()
    private var tilePortsVersion = -1

    fun lastInputTileIndex(context: Context, tiles: List<Tile>): Int {
        val id = Prefs.lastInputId ?: return 0
        val i = tiles.indexOfFirst { t ->
            when (val a = t.action) {
                is TileAction.Hdmi -> InputSwitcher.resolveInputId(context, a) == id
                is TileAction.App -> "app:${a.packageName}" == id
                TileAction.OpenApps, TileAction.OpenSettings -> false
            }
        }
        return if (i >= 0) i else 0
    }

    private fun activeLabel(): String? {
        val id = activeInputId ?: return null
        return tilePorts.firstOrNull { it.second == id }?.first ?: labels[id]?.substringBefore(" (CEC") ?: id
    }

    private fun portUp(port: String): Boolean {
        val children = parents.filterValues { it == port }.keys.map { lastStates[it] }
        return lastStates[port] == TvInputManager.INPUT_STATE_CONNECTED &&
            (children.isEmpty() || children.any { it == TvInputManager.INPUT_STATE_CONNECTED })
    }

    private fun updateConsoleOn(seen: Set<String>, now: Long) {
        val ver = UserConfig.tilesVersion
        if (seen != tilePortsFor || ver != tilePortsVersion) {
            tilePortsFor = seen
            tilePortsVersion = ver
            tilePorts = UserConfig.dockTiles.mapNotNull { t ->
                val a = t.action as? TileAction.Hdmi ?: return@mapNotNull null
                InputSwitcher.resolveInputId(appContext, a)?.let { t.label to it }
            }
            val activeLabels = tilePorts.map { it.first }.toSet()
            consoleOn.keys.filter { it !in activeLabels }.forEach { consoleOn.remove(it) }
        }
        for ((label, port) in tilePorts) {
            val raw = portUp(port)
            consoleRaw[label] = raw
            val shown = consoleOn[label]
            if (shown == null) {
                consoleOn[label] = raw
                consoleChangedAt[label] = now
            } else if (raw != shown && now - (consoleChangedAt[label] ?: 0L) >= CONSOLE_ON_DEBOUNCE_SECONDS * 1000L) {
                consoleOn[label] = raw
                consoleChangedAt[label] = now
                log("CONSOLE $label is now ${if (raw) "ON" else "off"}")
            }
        }
    }

    fun start(context: Context) {
        if (started) return
        appContext = context.applicationContext
        val tim = appContext.getSystemService(Context.TV_INPUT_SERVICE) as? TvInputManager
        started = true
        startedAt = SystemClock.elapsedRealtime()
        logSetup()

        if (tim != null) {
            tim.registerCallback(object : TvInputManager.TvInputCallback() {
                override fun onInputStateChanged(inputId: String, state: Int) {
                    log("CALLBACK state -> ${stateName(state)} for ${describe(inputId)}")
                }
                override fun onInputAdded(inputId: String) = log("CALLBACK input added: ${describe(inputId)}")
                override fun onInputRemoved(inputId: String) = log("CALLBACK input removed: ${describe(inputId)}")
            }, handler)
        }

        handler.post(object : Runnable {
            override fun run() {
                if (tim != null) poll(tim)
                val now = SystemClock.elapsedRealtime()
                homeShowing = PowerService.isHomeOnScreen() ?: homeVisible
                if (homeShowing) lastHomeShownAt = now
                if (tim != null) {
                    updateConsoleOn(lastStates.keys.filter { parents[it] == null }.toSet(), now)
                }
                val awake = (appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isInteractive != false
                val watching = activeInputId != null && !homeShowing && awake
                Stats.tick(now, if (watching) activeLabel() else null)
                Standby.tick(now, homeShowing, activeInputId != null)
                if (tim != null) {
                    if (!homeShowing) whileAway()
                    checkActive()
                }
                handler.postDelayed(this, POLL_MS)
            }
        })
        handler.postDelayed(object : Runnable {
            override fun run() {
                log("alive; active=${describe(activeInputId)} armed=$armed")
                handler.postDelayed(this, HEARTBEAT_MS)
            }
        }, HEARTBEAT_MS)
    }

    private fun poll(tim: TvInputManager) {
        val inputs = try {
            tim.tvInputList.filter { it.type == TvInputInfo.TYPE_HDMI }
        } catch (e: Exception) {
            Log.w(TAG, "[monitor] POLL failed", e)
            return
        }
        val seen = inputs.map { it.id }.toSet()
        for (info in inputs) {
            if (info.id !in labels) {
                val parent = info.parentId?.let { " (CEC behind ${labels[it] ?: it})" } ?: ""
                labels[info.id] = "${info.loadLabel(appContext)}$parent"
            }
            parents[info.id] = info.parentId
            val state = try { tim.getInputState(info.id) } catch (_: Exception) { -1 }
            val previous = lastStates[info.id]
            if (previous != null && previous != state) {
                log("POLL state ${stateName(previous)} -> ${stateName(state)} for ${describe(info.id)}")
                if (state == TvInputManager.INPUT_STATE_CONNECTED) onCameOnline(info.parentId ?: info.id)
            }
            lastStates[info.id] = state
        }
        for (gone in lastStates.keys - seen) {
            lastStates.remove(gone)
            parents.remove(gone)
        }
    }

    private fun onCameOnline(port: String) {
        connectedAt[port] = SystemClock.elapsedRealtime()
        if (AUTO_HOME_ENABLED && !homeShowing && activeInputId == null) {
            log("ADOPT: ${describe(port)} came online while away")
            activeInputId = port
        }
    }

    private fun whileAway() {
        if (!AUTO_HOME_ENABLED || activeInputId != null) {
            unmanagedNoSignalSince = null
            return
        }
        val now = SystemClock.elapsedRealtime()
        val recent = connectedAt
            .filterValues { now - it <= ADOPT_WINDOW_MS && it > ignoreOnlineBefore }
            .maxByOrNull { it.value }?.key
        if (recent != null) {
            log("ADOPT: ${describe(recent)} came online recently")
            activeInputId = recent
            unmanagedNoSignalSince = null
            return
        }
        if (!Prefs.fastNoSignalReturn) {
            unmanagedNoSignalSince = null
            return
        }
        val hit = PowerService.findNoSignal()
        if (hit != null) {
            val since = unmanagedNoSignalSince ?: now
            val lock = ScreenWatch.lastSignalLockAt
            val pictureJustDropped = lock > lastHomeShownAt && lock <= since
            val waitSeconds = if (pictureJustDropped) AUTO_HOME_DELAY_SECONDS else UNMANAGED_NO_SIGNAL_SECONDS
            if (unmanagedNoSignalSince == null) {
                unmanagedNoSignalSince = now
                log("NO-SIGNAL while unmanaged: \"$hit\"; returning home in ${waitSeconds}s")
            }
            if (now - since >= waitSeconds * 1000L) {
                unmanagedNoSignalSince = null
                goHome()
            }
        } else if (unmanagedNoSignalSince != null) {
            unmanagedNoSignalSince = null
        }
    }

    fun onHomeHidden() {
        if (!AUTO_HOME_ENABLED || activeInputId != null) return
        val now = SystemClock.elapsedRealtime()
        val recent = connectedAt
            .filterValues { now - it <= ADOPT_WINDOW_MS && it > ignoreOnlineBefore }
            .maxByOrNull { it.value }?.key
        if (recent != null) {
            log("ADOPT: replaced by ${describe(recent)}")
            activeInputId = recent
        }
    }

    private fun checkActive() {
        val active = activeInputId ?: return
        if (!AUTO_HOME_ENABLED) return

        val portState = lastStates[active]
        val childStates = parents.filterValues { it == active }.keys.map { lastStates[it] }
        val up = portState == TvInputManager.INPUT_STATE_CONNECTED &&
            (childStates.isEmpty() || childStates.any { it == TvInputManager.INPUT_STATE_CONNECTED })
        val down = portState != TvInputManager.INPUT_STATE_CONNECTED ||
            (childStates.isNotEmpty() && childStates.none { it == TvInputManager.INPUT_STATE_CONNECTED })

        val now = SystemClock.elapsedRealtime()

        if (Prefs.fastNoSignalReturn && armed && now - armedAt >= NO_SIGNAL_GRACE_SECONDS * 1000L) {
            val hit = PowerService.findNoSignal()
            if (hit != null) {
                val since = noSignalSince ?: now.also {
                    noSignalSince = it
                    log("NO-SIGNAL: \"$hit\"; returning home in ${AUTO_HOME_DELAY_SECONDS}s")
                }
                if (now - since >= AUTO_HOME_DELAY_SECONDS * 1000L) {
                    goHome()
                    return
                }
            } else if (noSignalSince != null) {
                noSignalSince = null
            }
        }

        when {
            up -> {
                if (!armed) {
                    log("ARMED: ${describe(active)} connected")
                    armedAt = now
                }
                downSince?.let { log("RECOVERED after ${(now - it) / 1000.0}s") }
                armed = true
                downSince = null
            }
            down && armed -> {
                val since = downSince ?: now.also {
                    downSince = it
                    log("DOWN: ${describe(active)} lost signal; returning home in ${AUTO_HOME_DELAY_SECONDS}s")
                }
                if (now - since >= AUTO_HOME_DELAY_SECONDS * 1000L) goHome()
            }
        }
    }

    private fun goHome() {
        log("AUTO-HOME: power control ${onOff(PowerService.isConnected)}, overlay ${onOff(Settings.canDrawOverlays(appContext))}")
        activeInputId = null
        val intent = Intent(appContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (!PowerService.startActivityFromService(intent)) {
            try {
                appContext.startActivity(intent)
            } catch (e: Exception) {
                Log.w(TAG, "[monitor] AUTO-HOME launch failed", e)
            }
        }
        handler.postDelayed({
            val showing = PowerService.isHomeOnScreen() ?: homeVisible
            if (!showing) PowerService.pressHome()
        }, 1_500)
    }

    private fun logSetup() {
        val enabled = Settings.Secure.getString(appContext.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            ?.contains("com.clearway.tv/") == true
        log("[setup] power control: ${onOff(enabled)}; overlay: ${onOff(Settings.canDrawOverlays(appContext))}")
    }

    private fun onOff(b: Boolean) = if (b) "ON" else "OFF"

    private fun describe(inputId: String?): String {
        if (inputId == null) return "none"
        val marker = if (inputId == activeInputId) " [ACTIVE]" else ""
        return "'${labels[inputId] ?: "?"}' ($inputId)$marker"
    }

    private fun stateName(state: Int) = when (state) {
        TvInputManager.INPUT_STATE_CONNECTED -> "CONNECTED"
        TvInputManager.INPUT_STATE_CONNECTED_STANDBY -> "STANDBY"
        TvInputManager.INPUT_STATE_DISCONNECTED -> "DISCONNECTED"
        else -> "UNKNOWN($state)"
    }

    private fun log(msg: String) {
        val t = (SystemClock.elapsedRealtime() - startedAt) / 1000
        Log.i(TAG, "[monitor +${t}s] $msg")
    }
}
