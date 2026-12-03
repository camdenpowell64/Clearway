package com.clearway.tv

import android.content.Context
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

data class Sun(val sunrise: List<Long>, val sunset: List<Long>)

data class Weather(val temp: Int, val summary: String, val sun: Sun? = null)

object WeatherRepo {
    private const val PREFS = "weather"
    private const val MAX_CACHE_AGE_MS = 6 * 60 * 60 * 1000L

    var sunVersion by mutableIntStateOf(0)
        private set

    private fun locKey(lat: Double, lon: Double, celsius: Boolean) = "%.3f,%.3f|%b".format(Locale.US, lat, lon, celsius)

    fun cachedSun(context: Context): Sun? {
        val lat = UserConfig.weatherLat ?: return null
        val lon = UserConfig.weatherLon ?: return null
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (p.getString("sun_loc", null) != "%.3f,%.3f".format(Locale.US, lat, lon)) return null
        fun longs(key: String) = p.getString(key, null)?.split(",")?.mapNotNull { it.toLongOrNull() }.orEmpty()
        val rise = longs("sunrise")
        val set = longs("sunset")
        return if (rise.isEmpty() || set.isEmpty()) null else Sun(rise, set)
    }

    fun cached(context: Context): Weather? {
        val lat = UserConfig.weatherLat ?: return null
        val lon = UserConfig.weatherLon ?: return null
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (p.getString("loc", null) != locKey(lat, lon, UserConfig.useCelsius)) return null
        val savedAt = p.getLong("at", 0L)
        if (System.currentTimeMillis() - savedAt > MAX_CACHE_AGE_MS) return null
        val summary = p.getString("summary", null) ?: return null
        return Weather(p.getInt("temp", 0), summary)
    }

    suspend fun fetch(context: Context): Weather? = withContext(Dispatchers.IO) {
        val lat = UserConfig.weatherLat ?: return@withContext null
        val lon = UserConfig.weatherLon ?: return@withContext null
        val celsius = UserConfig.useCelsius
        val unit = if (celsius) "celsius" else "fahrenheit"
        runCatching {
            val url = URL(
                "https://api.open-meteo.com/v1/forecast" +
                    "?latitude=$lat&longitude=$lon" +
                    "&current=temperature_2m,weather_code&temperature_unit=$unit" +
                    "&hourly=precipitation_probability,weather_code" +
                    "&daily=sunrise,sunset,temperature_2m_max,temperature_2m_min,uv_index_max" +
                    "&timezone=auto&forecast_days=2",
            )
            val conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 5_000
                readTimeout = 5_000
            }
            try {
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val json = JSONObject(body)
                val current = json.getJSONObject("current")
                WeatherExtras.ingestForecast(json)
                Weather(
                    temp = current.getDouble("temperature_2m").roundToInt(),
                    summary = describe(current.getInt("weather_code")),
                    sun = runCatching { parseSun(json) }.getOrNull(),
                )
            } finally {
                conn.disconnect()
            }
        }.getOrNull()?.also { save(context, it, lat, lon, celsius) }
    }

    private fun parseSun(json: JSONObject): Sun {
        val offset = ZoneOffset.ofTotalSeconds(json.getInt("utc_offset_seconds"))
        val daily = json.getJSONObject("daily")
        fun times(key: String) = daily.getJSONArray(key).let { a ->
            List(minOf(a.length(), 2)) { LocalDateTime.parse(a.getString(it)).toEpochSecond(offset) * 1000L }
        }
        return Sun(times("sunrise"), times("sunset"))
    }

    private fun save(context: Context, w: Weather, lat: Double, lon: Double, celsius: Boolean) {
        val e = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("loc", locKey(lat, lon, celsius))
            .putInt("temp", w.temp)
            .putString("summary", w.summary)
            .putLong("at", System.currentTimeMillis())
        w.sun?.let {
            e.putString("sun_loc", "%.3f,%.3f".format(Locale.US, lat, lon))
            e.putString("sunrise", it.sunrise.joinToString(","))
            e.putString("sunset", it.sunset.joinToString(","))
        }
        e.apply()
        if (w.sun != null) sunVersion++
    }

    private fun describe(code: Int) = when (code) {
        0 -> "Clear"
        1 -> "Mostly clear"
        2 -> "Partly cloudy"
        3 -> "Cloudy"
        45, 48 -> "Fog"
        in 51..57 -> "Drizzle"
        in 61..67 -> "Rain"
        in 71..77 -> "Snow"
        in 80..82 -> "Showers"
        85, 86 -> "Snow showers"
        in 95..99 -> "Thunderstorms"
        else -> ""
    }
}

data class LineItem(val priority: Int, val text: String)

data class WeatherAlert(val event: String, val headline: String, val endsAtMs: Long?)

data class WeatherExtrasState(
    val forecastLine: String? = null,
    val aqiLine: String? = null,
    val uvLine: String? = null,
    val alert: WeatherAlert? = null,
)

object WeatherExtras {
    private const val TAG = "Clearway"
    private val _state = MutableStateFlow(WeatherExtrasState())
    val state: StateFlow<WeatherExtrasState> = _state.asStateFlow()

    private val _items = MutableStateFlow<List<LineItem>>(emptyList())
    val items: StateFlow<List<LineItem>> = _items.asStateFlow()

    @Volatile private var forecastAt = 0L

    fun clear() {
        forecastAt = 0L
        _state.value = WeatherExtrasState()
        _items.value = emptyList()
    }

    private fun update(f: (WeatherExtrasState) -> WeatherExtrasState) {
        val n = f(_state.value)
        _state.value = n
        _items.value = buildItems(n)
    }

    private fun buildItems(s: WeatherExtrasState): List<LineItem> = buildList {
        s.alert?.let {
            val until = it.endsAtMs?.let { e -> " until " + fmtEnd(e) }.orEmpty()
            add(LineItem(LINE_PRIO_ALERT, it.event + until))
        }
        s.aqiLine?.let { add(LineItem(LINE_PRIO_AQI, it)) }
        s.uvLine?.let { add(LineItem(LINE_PRIO_UV, it)) }
        s.forecastLine?.let { add(LineItem(if (it.startsWith("Rain") || it.startsWith("Snow") || it.startsWith("Thunder")) LINE_PRIO_RAIN else LINE_PRIO_FORECAST, it)) }
    }.sortedByDescending { it.priority }

    private fun fmtEnd(ms: Long): String {
        val z = ZoneId.systemDefault()
        val t = Instant.ofEpochMilli(ms).atZone(z)
        val sameDay = t.toLocalDate() == java.time.LocalDate.now(z)
        val pattern = when {
            UserConfig.use24HourClock && sameDay -> "HH:mm"
            UserConfig.use24HourClock -> "EEE HH:mm"
            sameDay -> "h a"
            else -> "EEE h a"
        }
        return t.format(DateTimeFormatter.ofPattern(pattern, Locale.US))
    }

    fun ingestForecast(json: JSONObject) {
        runCatching {
            val line = forecastLine(json)
            val uv = json.getJSONObject("daily").getJSONArray("uv_index_max").optDouble(0, Double.NaN)
            val uvLine = if (!uv.isNaN() && uv >= WX_UV_MIN) {
                "UV ${if (uv >= 11) "extreme" else "very high"} today (${uv.roundToInt()})"
            } else null
            forecastAt = System.currentTimeMillis()
            update { it.copy(forecastLine = line, uvLine = uvLine) }
        }.onFailure { Log.w(TAG, "[weather] forecast parse failed: ${it.javaClass.simpleName}") }
    }

    private fun forecastLine(json: JSONObject): String? {
        val daily = json.getJSONObject("daily")
        val hi = daily.getJSONArray("temperature_2m_max").getDouble(0).roundToInt()
        val lo = daily.getJSONArray("temperature_2m_min").getDouble(0).roundToInt()
        val offset = ZoneOffset.ofTotalSeconds(json.getInt("utc_offset_seconds"))
        val hourly = json.getJSONObject("hourly")
        val times = hourly.getJSONArray("time")
        val prob = hourly.getJSONArray("precipitation_probability")
        val codes = hourly.getJSONArray("weather_code")
        val now = System.currentTimeMillis()
        val horizon = now + WX_RAIN_LOOKAHEAD_H * 3_600_000L
        val hourFmt = DateTimeFormatter.ofPattern(if (UserConfig.use24HourClock) "HH:00" else "h a", Locale.US)
        for (i in 0 until times.length()) {
            val t = LocalDateTime.parse(times.getString(i)).toEpochSecond(offset) * 1000L
            if (t + 3_600_000L <= now || t > horizon) continue
            if (prob.optInt(i, 0) >= WX_RAIN_PROB_PCT) {
                val code = codes.optInt(i, 61)
                val what = when (code) { in 71..77, 85, 86 -> "Snow"; in 95..99 -> "Thunderstorms"; else -> "Rain" }
                val hour = LocalDateTime.ofEpochSecond(maxOf(t, now) / 1000L, 0, offset).format(hourFmt)
                return "$what likely at $hour \u00B7 High $hi\u00B0"
            }
        }
        return "High $hi\u00B0 \u00B7 Low $lo\u00B0"
    }

    private fun get(url: String): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8_000
            readTimeout = 8_000
            setRequestProperty("User-Agent", HTTP_USER_AGENT)
            setRequestProperty("Accept", "application/json")
        }
        try {
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private suspend fun refreshForecast() = withContext(Dispatchers.IO) {
        val lat = UserConfig.weatherLat ?: return@withContext
        val lon = UserConfig.weatherLon ?: return@withContext
        val unit = if (UserConfig.useCelsius) "celsius" else "fahrenheit"
        runCatching {
            val body = get(
                "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
                    "&hourly=precipitation_probability,weather_code" +
                    "&daily=temperature_2m_max,temperature_2m_min,uv_index_max" +
                    "&temperature_unit=$unit&timezone=auto&forecast_days=2",
            )
            ingestForecast(JSONObject(body))
        }.onFailure { Log.w(TAG, "[weather] forecast fetch failed: ${it.javaClass.simpleName}") }
        runCatching {
            val aqi = JSONObject(
                get("https://air-quality-api.open-meteo.com/v1/air-quality?latitude=$lat&longitude=$lon&current=us_aqi"),
            ).getJSONObject("current").getInt("us_aqi")
            update { it.copy(aqiLine = aqiLine(aqi)) }
        }.onFailure { Log.w(TAG, "[weather] aqi fetch failed: ${it.javaClass.simpleName}") }
    }

    fun aqiLine(aqi: Int): String? {
        if (aqi <= WX_AQI_MIN) return null
        val cat = when {
            aqi <= 150 -> "Unhealthy for sensitive groups"
            aqi <= 200 -> "Unhealthy"
            aqi <= 300 -> "Very unhealthy"
            else -> "Hazardous"
        }
        return "Air quality: $cat (AQI $aqi)"
    }

    private fun severityRank(s: String) = when (s) { "Extreme" -> 4; "Severe" -> 3; "Moderate" -> 2; "Minor" -> 1; else -> 0 }

    private suspend fun fetchAlert(): Result<WeatherAlert?> = withContext(Dispatchers.IO) {
        val lat = UserConfig.weatherLat
        val lon = UserConfig.weatherLon
        if (lat == null || lon == null || !UserConfig.nwsAlertsEnabled) return@withContext Result.success(null)
        runCatching {
            val feats = JSONObject(get("https://api.weather.gov/alerts/active?point=$lat,$lon")).getJSONArray("features")
            val now = System.currentTimeMillis()
            var best: WeatherAlert? = null
            var bestRank = -1
            for (i in 0 until feats.length()) {
                val p = feats.getJSONObject(i).getJSONObject("properties")
                val endStr = p.optString("ends").takeIf { it.isNotBlank() && it != "null" } ?: p.optString("expires").takeIf { it.isNotBlank() && it != "null" }
                val end = endStr?.let { runCatching { java.time.OffsetDateTime.parse(it).toInstant().toEpochMilli() }.getOrNull() }
                if (end != null && end < now) continue
                val rank = severityRank(p.optString("severity"))
                if (rank > bestRank) {
                    bestRank = rank
                    val event = p.optString("event")
                    val headline = p.optString("headline").ifBlank { event }
                    best = WeatherAlert(event.ifBlank { headline }, headline, end)
                }
            }
            best
        }.onFailure { Log.w(TAG, "[weather] alert fetch failed: ${it.javaClass.simpleName}") }
    }

    suspend fun run(context: Context) {
        if (UserConfig.weatherLat == null || UserConfig.weatherLon == null) {
            clear()
            return
        }
        clear()
        coroutineScope {
            launch {
                while (true) {
                    if (System.currentTimeMillis() - forecastAt >= WX_FORECAST_REFRESH_MIN * 60_000L) refreshForecast()
                    delay(WX_FORECAST_REFRESH_MIN * 60_000L)
                }
            }
            launch {
                while (true) {
                    fetchAlert().onSuccess { a -> update { it.copy(alert = a) } }
                    delay((if (_state.value.alert != null) WX_ALERT_ACTIVE_REFRESH_MIN else WX_ALERT_IDLE_REFRESH_MIN) * 60_000L)
                }
            }
        }
    }
}
