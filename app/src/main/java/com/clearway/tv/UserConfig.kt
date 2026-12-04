package com.clearway.tv

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.time.MonthDay

data class WeatherConfig(
    val lat: Double? = null,
    val lon: Double? = null,
    val label: String = "",
    val useCelsius: Boolean = false,
    val nwsAlertsEnabled: Boolean = true,
)

data class ClockConfig(
    val use24Hour: Boolean = false,
    val showAmPm: Boolean = false,
)

data class CalendarFeedConfig(
    val id: String,
    val name: String,
    val url: String,
    val filterFree: Boolean = false,
    val secondaryColor: Boolean = false,
)

data class DockTileConfig(
    val id: String,
    val label: String,
    val kind: String,
    val hdmiPort: Int? = null,
    val hdmiInputId: String? = null,
    val appPackage: String? = null,
    val iconKey: String = "hdmi",
    val iconScale: Float = 1.0f,
    val iconOffsetY: Float = 0.0f,
    val appIconGlass: Boolean = true,
)

data class UserConfigData(
    val version: Int = 1,
    val setupCompleted: Boolean = false,
    val showAllApps: Boolean = true,
    val ownerName: String = "",
    val birthdayMonthDay: String? = null,
    val birthYear: Int? = null,
    val weather: WeatherConfig = WeatherConfig(),
    val clock: ClockConfig = ClockConfig(),
    val calendars: List<CalendarFeedConfig> = emptyList(),
    val tiles: List<DockTileConfig> = emptyList(),
    val appOrder: List<String> = emptyList(),
    val hiddenApps: List<String> = emptyList(),
)

object UserConfigCodec {
    fun toJson(c: UserConfigData): JSONObject = JSONObject().apply {
        put("version", c.version)
        put("setupCompleted", c.setupCompleted)
        put("showAllApps", c.showAllApps)
        put("ownerName", c.ownerName)
        put("birthdayMonthDay", c.birthdayMonthDay ?: JSONObject.NULL)
        put("birthYear", c.birthYear ?: JSONObject.NULL)
        put("weather", JSONObject().apply {
            put("lat", c.weather.lat ?: JSONObject.NULL)
            put("lon", c.weather.lon ?: JSONObject.NULL)
            put("label", c.weather.label)
            put("useCelsius", c.weather.useCelsius)
            put("nwsAlertsEnabled", c.weather.nwsAlertsEnabled)
        })
        put("clock", JSONObject().apply {
            put("use24Hour", c.clock.use24Hour)
            put("showAmPm", c.clock.showAmPm)
        })
        put("calendars", JSONArray().apply {
            for (f in c.calendars) {
                put(JSONObject().apply {
                    put("id", f.id)
                    put("name", f.name)
                    put("url", f.url)
                    put("filterFree", f.filterFree)
                    put("secondaryColor", f.secondaryColor)
                })
            }
        })
        put("tiles", JSONArray().apply {
            for (t in c.tiles) {
                put(JSONObject().apply {
                    put("id", t.id)
                    put("label", t.label)
                    put("kind", t.kind)
                    put("hdmiPort", t.hdmiPort ?: JSONObject.NULL)
                    put("hdmiInputId", t.hdmiInputId ?: JSONObject.NULL)
                    put("appPackage", t.appPackage ?: JSONObject.NULL)
                    put("iconKey", t.iconKey)
                    put("iconScale", t.iconScale.toDouble())
                    put("iconOffsetY", t.iconOffsetY.toDouble())
                    put("appIconGlass", t.appIconGlass)
                })
            }
        })
        put("appOrder", JSONArray().apply { c.appOrder.forEach { put(it) } })
        put("hiddenApps", JSONArray().apply { c.hiddenApps.forEach { put(it) } })
    }

    fun fromJson(raw: String): UserConfigData? = runCatching { fromJson(JSONObject(raw)) }.getOrNull()

    private fun JSONObject.optCleanString(key: String): String =
        if (isNull(key)) "" else optString(key, "").trim().let { if (it.equals("null", ignoreCase = true)) "" else it }

    fun fromJson(j: JSONObject): UserConfigData {
        val wObj = j.optJSONObject("weather")
        val lat = wObj?.optDouble("lat", Double.NaN)?.takeIf { !it.isNaN() && it in -90.0..90.0 }
        val lon = wObj?.optDouble("lon", Double.NaN)?.takeIf { !it.isNaN() && it in -180.0..180.0 }
        val weather = WeatherConfig(
            lat = if (lat != null && lon != null) lat else null,
            lon = if (lat != null && lon != null) lon else null,
            label = wObj?.optString("label", "")?.trim()?.take(80).orEmpty(),
            useCelsius = wObj?.optBoolean("useCelsius", false) ?: false,
            nwsAlertsEnabled = wObj?.optBoolean("nwsAlertsEnabled", true) ?: true,
        )
        val cObj = j.optJSONObject("clock")
        val clock = ClockConfig(
            use24Hour = cObj?.optBoolean("use24Hour", false) ?: false,
            showAmPm = cObj?.optBoolean("showAmPm", false) ?: false,
        )
        val calArr = j.optJSONArray("calendars")
        val calendars = buildList {
            if (calArr != null) {
                for (i in 0 until minOf(calArr.length(), 10)) {
                    val o = calArr.optJSONObject(i) ?: continue
                    val url = o.optString("url", "").trim()
                    if (!url.startsWith("https://", ignoreCase = true)) continue
                    val id = o.optString("id", "").trim().ifEmpty { "cal_${i + 1}" }
                    val name = o.optString("name", "").trim().take(32).ifEmpty { "Calendar ${i + 1}" }
                    add(
                        CalendarFeedConfig(
                            id = id,
                            name = name,
                            url = url,
                            filterFree = o.optBoolean("filterFree", false),
                            secondaryColor = o.optBoolean("secondaryColor", false),
                        ),
                    )
                }
            }
        }
        val tileArr = j.optJSONArray("tiles")
        val tiles = buildList {
            if (tileArr != null) {
                for (i in 0 until minOf(tileArr.length(), MAX_DOCK_TILES)) {
                    val o = tileArr.optJSONObject(i) ?: continue
                    val kind = o.optString("kind", "hdmi").lowercase().let { if (it == "app") "app" else "hdmi" }
                    val label = o.optString("label", "").trim().take(28).ifEmpty { if (kind == "app") "App" else "HDMI ${i + 1}" }
                    val id = o.optString("id", "").trim().ifEmpty { "tile_${i + 1}" }
                    val hdmiPort = if (kind == "hdmi") o.optInt("hdmiPort", i + 1).coerceIn(1, 16) else null
                    val hdmiInputId = if (kind == "hdmi") o.optCleanString("hdmiInputId").ifEmpty { null } else null
                    val appPkg = if (kind == "app") o.optCleanString("appPackage").ifEmpty { null } else null
                    if (kind == "app" && appPkg == null) continue
                    val iconKey = o.optString("iconKey", if (kind == "app") "app_icon" else "hdmi").trim().ifEmpty { "hdmi" }
                    val scale = o.optDouble("iconScale", 1.0).toFloat().coerceIn(0.5f, 1.8f)
                    val offsetY = o.optDouble("iconOffsetY", 0.0).toFloat().coerceIn(-12f, 12f)
                    val appGlass = o.optBoolean("appIconGlass", true)
                    add(DockTileConfig(id, label, kind, hdmiPort, hdmiInputId, appPkg, iconKey, scale, offsetY, appGlass))
                }
            }
        }
        val md = j.optString("birthdayMonthDay", "").trim().takeIf { parseMonthDay(it) != null }
        val by = if (j.isNull("birthYear")) null else j.optInt("birthYear", -1).takeIf { it in 1900..2100 }
        fun readPkgList(key: String): List<String> {
            val arr = j.optJSONArray(key) ?: return emptyList()
            val out = LinkedHashSet<String>()
            for (i in 0 until minOf(arr.length(), 400)) {
                val p = arr.optString(i, "").trim()
                if (p.isNotEmpty()) out.add(p)
            }
            return out.toList()
        }
        return UserConfigData(
            version = j.optInt("version", 1),
            setupCompleted = j.optBoolean("setupCompleted", false),
            showAllApps = j.optBoolean("showAllApps", true),
            ownerName = j.optString("ownerName", "").trim().take(40),
            birthdayMonthDay = md,
            birthYear = by,
            weather = weather,
            clock = clock,
            calendars = calendars,
            tiles = tiles,
            appOrder = readPkgList("appOrder"),
            hiddenApps = readPkgList("hiddenApps"),
        )
    }

    fun parseMonthDay(s: String?): MonthDay? {
        if (s.isNullOrBlank()) return null
        val parts = s.trim().split('-')
        if (parts.size != 2) return null
        val m = parts[0].toIntOrNull() ?: return null
        val d = parts[1].toIntOrNull() ?: return null
        return runCatching { MonthDay.of(m, d) }.getOrNull()
    }
}

object UserConfig {
    private const val PREFS_NAME = "clearway_config"
    private const val KEY_JSON = "config_json"

    private lateinit var sp: SharedPreferences

    var data by mutableStateOf(UserConfigData())
        private set

    var weatherVersion by mutableIntStateOf(0)
        private set

    var tilesVersion by mutableIntStateOf(0)
        private set

    private val _calendarFeedsFlow = MutableStateFlow<List<CalendarFeedConfig>>(emptyList())
    val calendarFeedsFlow: StateFlow<List<CalendarFeedConfig>> = _calendarFeedsFlow.asStateFlow()

    val setupCompleted: Boolean get() = data.setupCompleted
    val showAllApps: Boolean get() = data.showAllApps
    val ownerName: String get() = data.ownerName
    val birthdayMonthDay: MonthDay? get() = UserConfigCodec.parseMonthDay(data.birthdayMonthDay)
    val birthYear: Int? get() = data.birthYear
    val weatherLat: Double? get() = data.weather.lat
    val weatherLon: Double? get() = data.weather.lon
    val weatherLabel: String get() = data.weather.label
    val useCelsius: Boolean get() = data.weather.useCelsius
    val nwsAlertsEnabled: Boolean get() = data.weather.nwsAlertsEnabled
    val use24HourClock: Boolean get() = data.clock.use24Hour
    val showAmPm: Boolean get() = data.clock.showAmPm
    val calendarFeeds: List<CalendarFeedConfig> get() = data.calendars
    val tileConfigs: List<DockTileConfig> get() = data.tiles
    val appOrder: List<String> get() = data.appOrder
    val hiddenApps: List<String> get() = data.hiddenApps

    val dockTiles: List<Tile>
        get() = buildList {
            for (t in data.tiles) {
                val action = when (t.kind) {
                    "app" -> t.appPackage?.let { TileAction.App(it) } ?: continue
                    else -> TileAction.Hdmi(port = t.hdmiPort ?: 1, inputIdOverride = t.hdmiInputId)
                }
                add(
                    Tile(
                        id = t.id,
                        label = t.label,
                        iconKey = t.iconKey,
                        glyphWidth = DEVICE_GLYPH_WIDTH * t.iconScale,
                        glyphHeight = DEVICE_GLYPH_HEIGHT * t.iconScale,
                        iconOffsetY = t.iconOffsetY.dp,
                        action = action,
                        appIconGlass = t.appIconGlass,
                    ),
                )
            }
            if (data.showAllApps) {
                add(
                    Tile(
                        id = "apps",
                        label = "Apps",
                        iconKey = "apps",
                        glyphWidth = ICON_GLYPH_SIZE,
                        glyphHeight = ICON_GLYPH_SIZE,
                        iconOffsetY = 0.dp,
                        action = TileAction.OpenApps,
                    ),
                )
            }
            add(
                Tile(
                    id = "settings",
                    label = "Settings",
                    iconKey = "builtin:gear",
                    glyphWidth = ICON_GLYPH_SIZE,
                    glyphHeight = ICON_GLYPH_SIZE,
                    iconOffsetY = GEAR_DY,
                    action = TileAction.OpenSettings,
                ),
            )
        }

    fun init(context: Context) {
        val app = context.applicationContext
        sp = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = sp.getString(KEY_JSON, null)
        val loaded = raw?.let { UserConfigCodec.fromJson(it) }
        val resolved = if (loaded != null && loaded.tiles.isNotEmpty()) {
            loaded
        } else {
            val seeded = seedDefaults(app)
            persist(seeded)
            seeded
        }
        data = resolved
        _calendarFeedsFlow.value = resolved.calendars
    }

    fun update(next: UserConfigData, markSetupCompleted: Boolean = true) {
        val sanitizedTiles = next.tiles.ifEmpty { data.tiles }.take(MAX_DOCK_TILES)
        val final = next.copy(
            setupCompleted = markSetupCompleted || next.setupCompleted,
            tiles = sanitizedTiles,
        )
        val prev = data
        data = final
        persist(final)
        if (prev.weather != final.weather) weatherVersion++
        if (prev.tiles != final.tiles || prev.showAllApps != final.showAllApps) tilesVersion++
        if (prev.calendars != final.calendars) _calendarFeedsFlow.value = final.calendars
    }

    fun setShowAllApps(enabled: Boolean) {
        if (data.showAllApps == enabled) return
        update(data.copy(showAllApps = enabled), markSetupCompleted = data.setupCompleted)
    }

    fun setAppOrder(order: List<String>) {
        val clean = order.distinct()
        if (data.appOrder == clean) return
        update(data.copy(appOrder = clean), markSetupCompleted = data.setupCompleted)
    }

    fun hideApp(packageName: String) {
        if (packageName in data.hiddenApps) return
        update(data.copy(hiddenApps = data.hiddenApps + packageName), markSetupCompleted = data.setupCompleted)
    }

    fun unhideApp(packageName: String) {
        if (packageName !in data.hiddenApps) return
        update(data.copy(hiddenApps = data.hiddenApps.filterNot { it == packageName }), markSetupCompleted = data.setupCompleted)
    }

    fun toJsonString(): String = UserConfigCodec.toJson(data).toString()

    private fun persist(c: UserConfigData) {
        sp.edit().putString(KEY_JSON, UserConfigCodec.toJson(c).toString()).apply()
    }

    private fun seedDefaults(context: Context): UserConfigData {
        val hdmi = runCatching { InputSwitcher.listHdmiInputs(context) }.getOrDefault(emptyList())
        val tiles = if (hdmi.isNotEmpty()) {
            hdmi.take(3).mapIndexed { i, h ->
                DockTileConfig(
                    id = "hdmi_${i + 1}",
                    label = h.label.ifBlank { "HDMI ${i + 1}" },
                    kind = "hdmi",
                    hdmiPort = i + 1,
                    hdmiInputId = h.id,
                    iconKey = "hdmi",
                )
            }
        } else {
            val apps = runCatching { InputSwitcher.listLaunchableApps(context) }.getOrDefault(emptyList())
            if (apps.isNotEmpty()) {
                apps.take(3).mapIndexed { i, a ->
                    DockTileConfig(
                        id = "app_${i + 1}",
                        label = a.label,
                        kind = "app",
                        appPackage = a.packageName,
                        iconKey = "app_icon",
                    )
                }
            } else {
                listOf(
                    DockTileConfig("hdmi_1", "HDMI 1", "hdmi", hdmiPort = 1, iconKey = "hdmi"),
                    DockTileConfig("hdmi_2", "HDMI 2", "hdmi", hdmiPort = 2, iconKey = "hdmi"),
                    DockTileConfig("hdmi_3", "HDMI 3", "hdmi", hdmiPort = 3, iconKey = "hdmi"),
                )
            }
        }
        return UserConfigData(tiles = tiles)
    }
}
