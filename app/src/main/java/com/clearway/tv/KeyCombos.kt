package com.clearway.tv

import android.util.Log
import android.view.KeyEvent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

object KeyCombos {
    private const val TAG = "Clearway"
    private val CHEAT = listOf(
        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_DOWN,
        KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
    )

    var settingsOpen by mutableStateOf(false)
        private set

    val settingsWarm = SheetWarm()

    var cornerToastTick by mutableIntStateOf(0)
        private set

    private val downs = ArrayDeque<Long>()
    private val dpad = ArrayDeque<Pair<Int, Long>>()
    private val backs = ArrayDeque<Long>()

    fun openSettings() {
        if (!settingsOpen) {
            settingsWarm.onOpen(0)
            settingsOpen = true
            Log.i(TAG, "[settings] open")
        }
    }

    fun closeSettings() {
        if (settingsOpen) Log.i(TAG, "[settings] close")
        settingsOpen = false
    }

    fun onKeyDown(keyCode: Int, eventTime: Long): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN && !settingsOpen && !CalAgenda.isOpen && !SetupState.isOpen && !AppsSheetState.isOpen && !WelcomeTipsState.isOpen && !CalPill.focused && !SetupPill.focused) {
                    downs.addLast(eventTime)
                    while (downs.isNotEmpty() && eventTime - downs.first() > CORNER_COMBO_WINDOW_MS) downs.removeFirst()
                    if (downs.size >= CORNER_COMBO_PRESSES) {
                        downs.clear()
                        cornerToastTick++
                    }
                } else downs.clear()
                dpad.addLast(keyCode to eventTime)
                while (dpad.size > CHEAT.size) dpad.removeFirst()
                if (dpad.size == CHEAT.size && dpad.map { it.first } == CHEAT && eventTime - dpad.first().second <= CHEAT_WINDOW_MS) {
                    dpad.clear()
                    Prefs.cheatTheme = !Prefs.cheatTheme
                    Log.i(TAG, "[cheat] theme ${if (Prefs.cheatTheme) "ON" else "OFF"}")
                }
            }
            KeyEvent.KEYCODE_BACK -> {
                backs.addLast(eventTime)
                while (backs.isNotEmpty() && eventTime - backs.first() > SETTINGS_COMBO_WINDOW_MS) backs.removeFirst()
                if (backs.size >= SETTINGS_COMBO_PRESSES) {
                    backs.clear()
                    if (!settingsOpen && !SetupState.isOpen && !AppsSheetState.isOpen && !WelcomeTipsState.isOpen) {
                        openSettings()
                        return true
                    }
                }
            }
        }
        return false
    }
}
