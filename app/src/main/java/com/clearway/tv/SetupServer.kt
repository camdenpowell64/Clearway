package com.clearway.tv

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.security.SecureRandom
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

enum class SetupStatus { OFFLINE, WAITING, CONNECTED, SAVED }

object SetupServer {
    private const val TAG = "Clearway"
    private const val TOKEN_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"

    var url by mutableStateOf<String?>(null)
        private set

    var status by mutableStateOf(SetupStatus.OFFLINE)
        private set

    private val mainHandler = Handler(Looper.getMainLooper())
    private val rng = SecureRandom()

    @Volatile private var serverSocket: ServerSocket? = null
    @Volatile private var acceptThread: Thread? = null
    @Volatile private var workers: ExecutorService? = null
    @Volatile private var activeToken: String = ""
    @Volatile private var appContext: Context? = null

    @Synchronized
    fun start(context: Context) {
        if (serverSocket != null) return
        val app = context.applicationContext
        appContext = app
        val ip = findLanIpv4()
        if (ip == null) {
            url = null
            status = SetupStatus.OFFLINE
            Log.w(TAG, "[setup] no LAN IPv4 address")
            return
        }
        val socket = runCatching { ServerSocket(SETUP_SERVER_PORT) }.getOrNull()
            ?: runCatching { ServerSocket(0) }.getOrNull()
        if (socket == null) {
            url = null
            status = SetupStatus.OFFLINE
            Log.w(TAG, "[setup] failed to bind server socket")
            return
        }
        val token = buildString(6) { repeat(6) { append(TOKEN_CHARS[rng.nextInt(TOKEN_CHARS.length)]) } }
        activeToken = token
        serverSocket = socket
        val pool = Executors.newFixedThreadPool(4) { r -> Thread(r, "setup-http").apply { isDaemon = true } }
        workers = pool
        val activeUrl = "http://$ip:${socket.localPort}/$token/"
        url = activeUrl
        status = SetupStatus.WAITING
        Log.i(TAG, "[setup] server listening on port ${socket.localPort}")

        acceptThread = Thread({
            while (!socket.isClosed) {
                val client = try {
                    socket.accept()
                } catch (_: Exception) {
                    break
                }
                pool.execute { handleClient(client) }
            }
        }, "setup-accept").apply {
            isDaemon = true
            start()
        }
    }

    @Synchronized
    fun stop() {
        val s = serverSocket
        serverSocket = null
        activeToken = ""
        url = null
        status = SetupStatus.OFFLINE
        runCatching { s?.close() }
        workers?.shutdownNow()
        workers = null
        acceptThread = null
        if (s != null) Log.i(TAG, "[setup] server stopped")
    }

    private fun postStatus(next: SetupStatus) {
        mainHandler.post {
            if (serverSocket != null) status = next
        }
    }

    private fun handleClient(socket: Socket) {
        socket.use { s ->
            s.soTimeout = 10_000
            val input = BufferedInputStream(s.getInputStream())
            val out = s.getOutputStream()
            val reqLine = readLine(input) ?: return
            val parts = reqLine.split(' ')
            if (parts.size < 2) {
                writeResponse(out, 400, "text/plain", "Bad Request".toByteArray())
                return
            }
            val method = parts[0].uppercase()
            val rawPath = parts[1].substringBefore('?')
            val headers = HashMap<String, String>()
            while (true) {
                val line = readLine(input) ?: break
                if (line.isEmpty()) break
                val idx = line.indexOf(':')
                if (idx > 0) headers[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
            }

            val token = activeToken
            val prefix = "/$token"
            if (token.isEmpty() || (rawPath != prefix && !rawPath.startsWith("$prefix/"))) {
                writeResponse(out, 403, "text/plain; charset=utf-8", "Forbidden".toByteArray())
                return
            }
            val subPath = rawPath.removePrefix(prefix).ifEmpty { "/" }

            val contentLen = headers["content-length"]?.toIntOrNull() ?: 0
            if (contentLen < 0 || contentLen > SETUP_MAX_BODY_BYTES) {
                writeResponse(out, 413, "text/plain; charset=utf-8", "Payload Too Large".toByteArray())
                return
            }
            val body = if (contentLen > 0) readExact(input, contentLen) ?: run {
                writeResponse(out, 400, "text/plain", "Incomplete Body".toByteArray())
                return
            } else ByteArray(0)

            val ctx = appContext ?: return
            if (status == SetupStatus.WAITING) postStatus(SetupStatus.CONNECTED)

            when {
                method == "GET" && (subPath == "/" || subPath == "/index.html") -> {
                    val html = runCatching { ctx.assets.open("setup/index.html").use { it.readBytes() } }.getOrNull()
                    if (html != null) writeResponse(out, 200, "text/html; charset=utf-8", html)
                    else writeResponse(out, 500, "text/plain", "Missing setup page".toByteArray())
                }
                method == "GET" && subPath == "/api/config" -> {
                    val obj = UserConfigCodec.toJson(UserConfig.data)
                        .put("colorway", Prefs.colorway)
                        .put("display", displayPrefsJson())
                    writeJson(out, 200, obj.toString())
                }
                method == "POST" && subPath == "/api/config" -> {
                    val rawBody = body.toString(Charsets.UTF_8)
                    val jsonObj = runCatching { JSONObject(rawBody) }.getOrNull()
                    val parsed = jsonObj?.let { runCatching { UserConfigCodec.fromJson(it) }.getOrNull() }
                    if (jsonObj == null || parsed == null) {
                        writeJson(out, 400, """{"error":"Invalid config JSON"}""")
                        return
                    }
                    val reqColorway = jsonObj.optString("colorway", "").trim().takeIf { it.isNotEmpty() }
                    val validThemeId = reqColorway?.takeIf { id -> COLORWAYS.any { it.id == id } || photoThemeById(id) != null }
                    val dispObj = jsonObj.optJSONObject("display")
                    val merged = parsed.copy(
                        appOrder = if (jsonObj.has("appOrder")) parsed.appOrder else UserConfig.appOrder,
                        hiddenApps = if (jsonObj.has("hiddenApps")) parsed.hiddenApps else UserConfig.hiddenApps,
                    )
                    val respObj = UserConfigCodec.toJson(merged.copy(setupCompleted = true))
                        .put("colorway", validThemeId ?: Prefs.colorway)
                        .put("display", dispObj ?: displayPrefsJson())
                    writeJson(out, 200, respObj.toString())

                    mainHandler.post {
                        UserConfig.update(merged, markSetupCompleted = true)
                        dispObj?.let { applyDisplayPrefs(it) }
                        if (validThemeId != null && validThemeId != Prefs.colorway) {
                            Prefs.colorway = validThemeId
                            PhotoBg.clear()
                            if (photoThemeById(validThemeId) != null) {
                                Prefs.photoSwapAt = 0L
                                BackgroundCache.evictAll()
                            } else {
                                BackgroundCache.evictExcept(validThemeId)
                            }
                        }
                        GlassShadows.invalidate()
                        WeatherExtras.clear()
                        if (serverSocket != null) status = SetupStatus.SAVED
                    }
                    mainHandler.postDelayed({
                        SetupState.close()
                        MainActivity.requestRestart()
                    }, 350L)
                }
                method == "GET" && subPath == "/api/device" -> {
                    writeJson(out, 200, buildDeviceJson(ctx))
                }
                method == "POST" && subPath == "/api/icons" -> {
                    val preferred = headers["x-filename"]?.let {
                        runCatching { URLDecoder.decode(it, "UTF-8") }.getOrDefault(it)
                    }.orEmpty().ifBlank { "custom" }
                    val key = TileIcons.saveCustomIcon(ctx, body, preferred)
                    if (key == null) {
                        writeJson(out, 400, """{"error":"Invalid image"}""")
                    } else {
                        val resp = JSONObject().put("iconKey", key).toString()
                        writeJson(out, 200, resp)
                    }
                }
                method == "DELETE" && subPath.startsWith("/api/icons/") -> {
                    val name = runCatching { URLDecoder.decode(subPath.removePrefix("/api/icons/"), "UTF-8") }.getOrDefault("")
                    if (TileIcons.deleteCustomIcon(ctx, name)) {
                        writeJson(out, 200, """{"ok":true}""")
                    } else {
                        writeJson(out, 404, """{"error":"Not found"}""")
                    }
                }
                method == "GET" && subPath.startsWith("/api/icon-preview/") -> {
                    val name = runCatching { URLDecoder.decode(subPath.removePrefix("/api/icon-preview/"), "UTF-8") }.getOrDefault("")
                    val f = TileIcons.customFile(ctx, name)
                    if (f != null) {
                        writeResponse(out, 200, "image/png", f.readBytes())
                    } else {
                        writeResponse(out, 404, "text/plain", "Not Found".toByteArray())
                    }
                }
                method == "GET" && subPath.startsWith("/api/theme-thumb/") -> {
                    val id = runCatching { URLDecoder.decode(subPath.removePrefix("/api/theme-thumb/"), "UTF-8") }.getOrDefault("")
                    val def = photoThemeById(id)
                    val bytes = def?.let { runCatching { ctx.assets.open("${it.dir}/${it.thumbFile}").use { s -> s.readBytes() } }.getOrNull() }
                    if (bytes != null) {
                        writeResponse(out, 200, "image/webp", bytes)
                    } else {
                        writeResponse(out, 404, "text/plain", "Not Found".toByteArray())
                    }
                }
                else -> {
                    writeResponse(out, 404, "text/plain; charset=utf-8", "Not Found".toByteArray())
                }
            }
        }
    }

    private fun buildDeviceJson(context: Context): String {
        val hdmiArr = JSONArray()
        for (h in InputSwitcher.listHdmiInputs(context)) {
            hdmiArr.put(JSONObject().put("id", h.id).put("label", h.label).put("state", h.state))
        }
        val appArr = JSONArray()
        for (a in InputSwitcher.listLaunchableApps(context)) {
            appArr.put(JSONObject().put("packageName", a.packageName).put("label", a.label))
        }
        val builtInArr = JSONArray()
        for (ic in TileIcons.BUILT_IN) {
            builtInArr.put(JSONObject().put("key", ic.key).put("label", ic.label))
        }
        val customArr = JSONArray()
        for (c in TileIcons.listCustomIcons(context)) customArr.put(c)
        val colorwaysArr = JSONArray()
        for (cw in COLORWAYS) {
            val day = Theme.paletteOf(cw).day
            colorwaysArr.put(
                JSONObject()
                    .put("id", cw.id)
                    .put("name", cw.name)
                    .put("bgTop", colorToHex(day.bgTop))
                    .put("bgBottom", colorToHex(day.bgBottom))
                    .put("accent", colorToHex(day.accent)),
            )
        }
        val photoThemesArr = JSONArray()
        for (pt in PHOTO_THEMES) {
            photoThemesArr.put(
                JSONObject()
                    .put("id", pt.id)
                    .put("name", pt.name)
                    .put("thumbUrl", "/api/theme-thumb/${pt.id}"),
            )
        }
        val model = listOf(Build.MANUFACTURER, Build.MODEL).filter { it.isNotBlank() }.distinct().joinToString(" ")
        return JSONObject()
            .put("hdmiInputs", hdmiArr)
            .put("apps", appArr)
            .put("builtInIcons", builtInArr)
            .put("customIcons", customArr)
            .put("colorways", colorwaysArr)
            .put("photoThemes", photoThemesArr)
            .put("accessibilityEnabled", PowerService.isConnected)
            .put("deviceModel", model)
            .toString()
    }

    private fun colorToHex(c: Color): String = String.format(Locale.US, "#%06X", c.toArgb() and 0xFFFFFF)

    private fun displayPrefsJson(): JSONObject = JSONObject()
        .put("autoStandbyMinutes", Prefs.autoStandbyMinutes)
        .put("fastNoSignalReturn", Prefs.fastNoSignalReturn)
        .put("wifiIndicator", Prefs.wifiIndicator)
        .put("alwaysShowDockLabels", Prefs.alwaysShowDockLabels)
        .put("bouncerEnabled", Prefs.bouncerEnabled)
        .put("seasonalBouncer", Prefs.seasonalBouncer)
        .put("bouncerFollowsInput", Prefs.bouncerFollowsInput)
        .put("showCornerCount", Prefs.showCornerCount)
        .put("greetingLine", Prefs.greetingLine)
        .put("forecastLine", Prefs.forecastLine)
        .put("weatherAlerts", Prefs.weatherAlerts)
        .put("airQuality", Prefs.airQuality)
        .put("calendarLine", Prefs.calendarLine)
        .put("onThisDay", Prefs.onThisDay)
        .put("wordOfTheDay", Prefs.wordOfTheDay)
        .put("wotdExample", Prefs.wotdExample)

    private fun applyDisplayPrefs(j: JSONObject) {
        if (j.has("autoStandbyMinutes")) {
            val m = j.optInt("autoStandbyMinutes", Prefs.autoStandbyMinutes)
            if (m in SET_STANDBY_OPTIONS) Prefs.autoStandbyMinutes = m
        }
        if (j.has("fastNoSignalReturn")) Prefs.fastNoSignalReturn = j.optBoolean("fastNoSignalReturn", Prefs.fastNoSignalReturn)
        if (j.has("wifiIndicator")) Prefs.wifiIndicator = j.optBoolean("wifiIndicator", Prefs.wifiIndicator)
        if (j.has("alwaysShowDockLabels")) Prefs.alwaysShowDockLabels = j.optBoolean("alwaysShowDockLabels", Prefs.alwaysShowDockLabels)
        if (j.has("bouncerEnabled")) Prefs.bouncerEnabled = j.optBoolean("bouncerEnabled", Prefs.bouncerEnabled)
        if (j.has("seasonalBouncer")) Prefs.seasonalBouncer = j.optBoolean("seasonalBouncer", Prefs.seasonalBouncer)
        if (j.has("bouncerFollowsInput")) Prefs.bouncerFollowsInput = j.optBoolean("bouncerFollowsInput", Prefs.bouncerFollowsInput)
        if (j.has("showCornerCount")) Prefs.showCornerCount = j.optBoolean("showCornerCount", Prefs.showCornerCount)
        if (j.has("greetingLine")) Prefs.greetingLine = j.optBoolean("greetingLine", Prefs.greetingLine)
        if (j.has("forecastLine")) Prefs.forecastLine = j.optBoolean("forecastLine", Prefs.forecastLine)
        if (j.has("weatherAlerts")) Prefs.weatherAlerts = j.optBoolean("weatherAlerts", Prefs.weatherAlerts)
        if (j.has("airQuality")) Prefs.airQuality = j.optBoolean("airQuality", Prefs.airQuality)
        if (j.has("calendarLine")) Prefs.calendarLine = j.optBoolean("calendarLine", Prefs.calendarLine)
        if (j.has("onThisDay")) Prefs.onThisDay = j.optBoolean("onThisDay", Prefs.onThisDay)
        if (j.has("wordOfTheDay")) Prefs.wordOfTheDay = j.optBoolean("wordOfTheDay", Prefs.wordOfTheDay)
        if (j.has("wotdExample")) Prefs.wotdExample = j.optBoolean("wotdExample", Prefs.wotdExample)
    }

    private fun writeJson(out: OutputStream, code: Int, json: String) =
        writeResponse(out, code, "application/json; charset=utf-8", json.toByteArray(Charsets.UTF_8))

    private fun writeResponse(out: OutputStream, code: Int, contentType: String, body: ByteArray) {
        val reason = when (code) {
            200 -> "OK"
            400 -> "Bad Request"
            403 -> "Forbidden"
            404 -> "Not Found"
            413 -> "Payload Too Large"
            else -> "Error"
        }
        val header = buildString {
            append("HTTP/1.1 $code $reason\r\n")
            append("Content-Type: $contentType\r\n")
            append("Content-Length: ${body.size}\r\n")
            append("Cache-Control: no-store\r\n")
            append("Connection: close\r\n\r\n")
        }
        out.write(header.toByteArray(Charsets.US_ASCII))
        out.write(body)
        out.flush()
    }

    private fun readLine(input: InputStream): String? {
        val buf = ByteArrayOutputStream()
        var prev = -1
        while (true) {
            val b = input.read()
            if (b == -1) return if (buf.size() == 0) null else buf.toString("UTF-8")
            if (b == '\n'.code) {
                val bytes = buf.toByteArray()
                val len = if (prev == '\r'.code && bytes.isNotEmpty()) bytes.size - 1 else bytes.size
                return String(bytes, 0, len, Charsets.UTF_8)
            }
            if (buf.size() > 8192) return null
            buf.write(b)
            prev = b
        }
    }

    private fun readExact(input: InputStream, count: Int): ByteArray? {
        val out = ByteArray(count)
        var off = 0
        while (off < count) {
            val n = input.read(out, off, count - off)
            if (n <= 0) return null
            off += n
        }
        return out
    }

    private fun findLanIpv4(): String? {
        val candidates = ArrayList<Pair<Int, String>>()
        val ifaces = runCatching { NetworkInterface.getNetworkInterfaces() }.getOrNull() ?: return null
        while (ifaces.hasMoreElements()) {
            val iface = ifaces.nextElement()
            if (!iface.isUp || iface.isLoopback || iface.isVirtual) continue
            val name = iface.name.lowercase()
            val prio = when {
                name.startsWith("eth") -> 0
                name.startsWith("wlan") -> 1
                else -> 2
            }
            val addrs = iface.inetAddresses
            while (addrs.hasMoreElements()) {
                val addr = addrs.nextElement()
                if (addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress) {
                    addr.hostAddress?.let { candidates.add(prio to it) }
                }
            }
        }
        return candidates.minByOrNull { it.first }?.second
    }
}
