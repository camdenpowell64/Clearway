package com.clearway.tv

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import java.time.LocalTime
import kotlin.reflect.KProperty

object Prefs {
    private lateinit var sp: SharedPreferences

    fun init(context: Context) {
        sp = context.applicationContext.getSharedPreferences("clearway_settings", Context.MODE_PRIVATE)
        sp.edit().apply { RETIRED_KEYS.forEach { remove(it) } }.apply()
    }

    private val RETIRED_KEYS = listOf("nightDeepStartMin", "nightDeepEndMin", "clockStyle", "iconStyle", "dockIconPct", "pillPct", "lensEnabled")

    private class BoolPref(val key: String, val default: Boolean) {
        private var state: MutableState<Boolean>? = null
        private fun s() = state ?: mutableStateOf(sp.getBoolean(key, default)).also { state = it }
        operator fun getValue(t: Any?, p: KProperty<*>): Boolean = s().value
        operator fun setValue(t: Any?, p: KProperty<*>, v: Boolean) {
            s().value = v
            sp.edit().putBoolean(key, v).apply()
        }
    }

    private class IntPref(val key: String, val default: Int) {
        private var state: MutableState<Int>? = null
        private fun s() = state ?: mutableStateOf(sp.getInt(key, default)).also { state = it }
        operator fun getValue(t: Any?, p: KProperty<*>): Int = s().value
        operator fun setValue(t: Any?, p: KProperty<*>, v: Int) {
            s().value = v
            sp.edit().putInt(key, v).apply()
        }
    }

    private class StringPref(val key: String) {
        private var state: MutableState<String?>? = null
        private fun s() = state ?: mutableStateOf(sp.getString(key, null)).also { state = it }
        operator fun getValue(t: Any?, p: KProperty<*>): String? = s().value
        operator fun setValue(t: Any?, p: KProperty<*>, v: String?) {
            s().value = v
            sp.edit().putString(key, v).apply()
        }
    }

    private class EnumPref<T : Enum<T>>(val key: String, val default: T, val values: Array<T>) {
        private var state: MutableState<T>? = null
        private fun s() = state ?: mutableStateOf(
            values.firstOrNull { it.name == sp.getString(key, null) } ?: default,
        ).also { state = it }
        operator fun getValue(t: Any?, p: KProperty<*>): T = s().value
        operator fun setValue(t: Any?, p: KProperty<*>, v: T) {
            s().value = v
            sp.edit().putString(key, v.name).apply()
        }
    }

    var autoStandbyMinutes by IntPref("autoStandbyMinutes", AUTO_STANDBY_DEFAULT_MINUTES)

    private var nightDeepStartMin by IntPref("nightDeepStartMin", NIGHT_DEEP_START.hour * 60 + NIGHT_DEEP_START.minute)
    private var nightDeepEndMin by IntPref("nightDeepEndMin", NIGHT_DEEP_END.hour * 60 + NIGHT_DEEP_END.minute)
    var nightDeepStart: LocalTime
        get() = LocalTime.of(nightDeepStartMin / 60, nightDeepStartMin % 60)
        set(v) { nightDeepStartMin = v.hour * 60 + v.minute }
    var nightDeepEnd: LocalTime
        get() = LocalTime.of(nightDeepEndMin / 60, nightDeepEndMin % 60)
        set(v) { nightDeepEndMin = v.hour * 60 + v.minute }

    var clockStyle by EnumPref("clockStyle", CLOCK_STYLE, ClockStyle.values())
    var iconStyle by EnumPref("iconStyle", ICON_STYLE, IconStyle.values())
    private var dockIconPct by IntPref("dockIconPct", Math.round(DOCK_ICON_SCALE * 100))
    private var pillPct by IntPref("pillPct", Math.round(DOCK_PILL_SCALE * 100))
    var dockIconScale: Float
        get() = dockIconPct / 100f
        set(v) { dockIconPct = Math.round(v * 100) }
    var pillScale: Float
        get() = pillPct / 100f
        set(v) { pillPct = Math.round(v * 100) }

    private var colorwayRaw by StringPref("colorway")
    var colorway: String
        get() = colorwayRaw ?: COLORWAYS[0].id
        set(v) { colorwayRaw = v }

    var photoOrder by StringPref("photoOrder")
    var photoBucket by StringPref("photoBucket")
    var photoPos by IntPref("photoPos", 0)
    var photoSwapAt: Long
        get() = sp.getLong("photoSwapAt", 0L)
        set(v) { sp.edit().putLong("photoSwapAt", v).apply() }

    var bouncerEnabled by BoolPref("bouncerEnabled", false)
    var alwaysShowDockLabels by BoolPref("alwaysShowDockLabels", false)
    var lensEnabled by BoolPref("lensEnabled", LENS_ENABLED)

    var wifiIndicator by BoolPref("wifiIndicator", DEFAULT_WIFI_INDICATOR)
    var greetingLine by BoolPref("greetingLine", DEFAULT_GREETING_LINE)
    var forecastLine by BoolPref("forecastLine", DEFAULT_FORECAST_LINE)
    var weatherAlerts by BoolPref("weatherAlerts", DEFAULT_WEATHER_ALERTS)
    var airQuality by BoolPref("airQuality", DEFAULT_AIR_QUALITY)
    var calendarLine by BoolPref("calendarLine", DEFAULT_CALENDAR_LINE)
    var onThisDay by BoolPref("onThisDay", DEFAULT_ON_THIS_DAY)
    var wordOfTheDay by BoolPref("wordOfTheDay", WORD_OF_THE_DAY_ENABLED)
    var wotdExample by BoolPref("wotdExample", DEFAULT_WOTD_EXAMPLE)
    var seasonalBouncer by BoolPref("seasonalBouncer", DEFAULT_SEASONAL_BOUNCER)
    var bouncerFollowsInput by BoolPref("bouncerFollowsInput", DEFAULT_BOUNCER_FOLLOWS_INPUT)
    var showCornerCount by BoolPref("showCornerCount", DEFAULT_SHOW_CORNER_COUNT)
    var fastNoSignalReturn by BoolPref("fastNoSignalReturn", DEFAULT_FAST_NO_SIGNAL_RETURN)
    var welcomeTipsShown by BoolPref("welcomeTipsShown", false)
    var initialSetupPrompted by BoolPref("initialSetupPrompted", false)

    var lastInputId by StringPref("lastInputId")
    var cheatTheme by BoolPref("cheatTheme", false)
    var cornerCount by IntPref("cornerCount", 0)

    var sleepEndsAt: Long
        get() = sp.getLong("sleepEndsAt", 0L)
        set(v) { sp.edit().putLong("sleepEndsAt", v).apply() }
    var sleepPreset: Int
        get() = sp.getInt("sleepPreset", 0)
        set(v) { sp.edit().putInt("sleepPreset", v).apply() }
}
