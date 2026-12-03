package com.clearway.tv

import android.content.Context
import android.util.Log
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.util.concurrent.Executors
import java.util.zip.CRC32

@Immutable
class CalOcc(
    val title: String,
    val startMs: Long,
    val endMs: Long,
    val source: String,
    val secondaryColor: Boolean,
    val location: String?,
    val organizer: String?,
    val allDay: Boolean,
    val notes: String? = null,
)

@Immutable
class CalDay(
    val date: LocalDate, val startMs: Long, val endMs: Long,
    val timed: List<CalOcc>, val allDay: List<CalOcc>, val lane: IntArray, val laneCount: IntArray,
)

@Immutable
class CalSnapshot(
    val windowStart: LocalDate,
    val occurrences: List<CalOcc>,
    val days: List<CalDay>,
    val monthStart: LocalDate = windowStart,
    val monthDays: List<CalDay> = emptyList(),
) {
    fun indexOf(d: LocalDate): Int = ChronoUnit.DAYS.between(windowStart, d).toInt().takeIf { it in days.indices } ?: -1
    fun day(d: LocalDate): CalDay? = indexOf(d).let { if (it < 0) null else days[it] }
    fun monthIndexOf(d: LocalDate): Int = ChronoUnit.DAYS.between(monthStart, d).toInt().takeIf { it in monthDays.indices } ?: -1
    fun anyDay(d: LocalDate): CalDay? = day(d) ?: monthIndexOf(d).let { if (it < 0) null else monthDays[it] }

    companion object { val EMPTY = CalSnapshot(LocalDate.MIN, emptyList(), emptyList()) }
}

object CalendarFeed {
    private const val TAG = "Clearway"
    private const val SNAP_VERSION = 2

    private class Feed(val cfg: CalendarFeedConfig) {
        var etag: String? = null
        var lastModified: String? = null
        var bodyKey: Long = 0L
    }

    val enabled: Boolean get() = UserConfig.calendarFeeds.isNotEmpty()

    private val _snapshot = MutableStateFlow(CalSnapshot.EMPTY)
    val snapshot: StateFlow<CalSnapshot> = _snapshot.asStateFlow()

    internal class Ev(
        val source: String,
        val secondaryColor: Boolean,
        val uid: String,
        val summary: String,
        val start: ZonedDateTime,
        val durationSec: Long,
        val rrule: Map<String, String>?,
        val untilMs: Long?,
        val location: String?,
        val organizer: String?,
        val allDay: Boolean,
        rawNotes: String?,
        cleanedNotes: String? = null,
        val exStarts: MutableSet<Long> = mutableSetOf(),
    ) {
        @Volatile private var raw: String? = rawNotes
        @Volatile private var cleaned: String? = cleanedNotes

        fun notes(): String? {
            raw?.let { r -> cleaned = CalNotes.clean(r, CAL_NOTES_MAX_CHARS); raw = null }
            return cleaned
        }
    }

    @Volatile private var events: Map<String, List<Ev>> = emptyMap()
    private val unknownZones = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    private val parseDispatcher = Executors.newSingleThreadExecutor { r ->
        Thread({ android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND); r.run() }, "cal-parse")
    }.asCoroutineDispatcher()

    suspend fun run(context: Context) {
        val dir = context.applicationContext.filesDir
        UserConfig.calendarFeedsFlow.collectLatest { configs ->
            val feeds = configs.map { Feed(it) }
            val activeIds = feeds.map { it.cfg.id }.toSet()
            events = events.filterKeys { it in activeIds }
            pruneCaches(dir, activeIds)
            if (feeds.isEmpty()) {
                _snapshot.value = CalSnapshot.EMPTY
                return@collectLatest
            }
            coroutineScope {
                for (f in feeds) launch(parseDispatcher) {
                    runCatching { loadCache(dir, f); recompute() }
                }
            }
            coroutineScope {
                launch {
                    while (true) {
                        coroutineScope { feeds.forEach { f -> launch { refresh(dir, f) } } }
                        recompute()
                        delay(CAL_REFRESH_MINUTES * 60_000L)
                    }
                }
                launch {
                    while (true) {
                        val zone = ZoneId.systemDefault()
                        val next = LocalDate.now(zone).plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
                        delay((next - System.currentTimeMillis()).coerceAtLeast(1_000L) + 1_000L)
                        recompute()
                    }
                }
            }
        }
    }

    private fun safeId(id: String) = id.replace(Regex("[^A-Za-z0-9_-]"), "_").ifEmpty { "feed" }
    private fun snapFile(dir: File, f: Feed) = File(dir, "cal_${safeId(f.cfg.id)}.snap")
    private fun cacheFile(dir: File, f: Feed) = File(dir, "cal_${safeId(f.cfg.id)}.ics")

    private fun pruneCaches(dir: File, activeIds: Set<String>) {
        val keep = activeIds.flatMap { listOf("cal_${safeId(it)}.snap", "cal_${safeId(it)}.ics") }.toSet()
        dir.listFiles()?.forEach { f ->
            if (f.name.startsWith("cal_") && (f.name.endsWith(".snap") || f.name.endsWith(".ics")) && f.name !in keep) {
                f.delete()
            }
        }
    }

    private fun loadCache(dir: File, f: Feed) {
        val snap = readSnap(snapFile(dir, f), f.cfg)
        if (snap != null) {
            f.bodyKey = snap.first
            put(f, snap.second)
            return
        }
        val ics = cacheFile(dir, f)
        if (!ics.exists()) return
        val body = ics.readText()
        val list = parse(f.cfg, body, windowStartMs())
        f.bodyKey = keyOf(body, f.cfg)
        put(f, list)
        writeSnap(snapFile(dir, f), f.bodyKey, list)
    }

    private fun keyOf(body: String, cfg: CalendarFeedConfig): Long {
        val b = body.toByteArray()
        val crc = CRC32().apply {
            update(b)
            update(if (cfg.filterFree) 1 else 0)
            update(if (cfg.secondaryColor) 2 else 0)
            update(cfg.name.toByteArray())
        }.value
        return crc or (b.size.toLong() shl 32)
    }

    private fun writeOpt(o: DataOutputStream, v: String?) { o.writeBoolean(v != null); if (v != null) o.writeUTF(v) }
    private fun readOpt(i: DataInputStream): String? = if (i.readBoolean()) i.readUTF() else null

    private fun writeSnap(file: File, key: Long, list: List<Ev>) {
        runCatching {
            val tmp = File(file.path + ".tmp")
            DataOutputStream(BufferedOutputStream(FileOutputStream(tmp))).use { o ->
                o.writeInt(SNAP_VERSION); o.writeLong(key); o.writeInt(list.size)
                for (e in list) {
                    o.writeUTF(e.uid); o.writeUTF(e.summary)
                    o.writeLong(e.start.toInstant().toEpochMilli()); o.writeUTF(e.start.zone.id); o.writeLong(e.durationSec)
                    writeOpt(o, e.rrule?.entries?.joinToString(";") { it.key + "=" + it.value })
                    o.writeLong(e.untilMs ?: Long.MIN_VALUE)
                    writeOpt(o, e.location); writeOpt(o, e.organizer); o.writeBoolean(e.allDay); writeOpt(o, e.notes())
                    o.writeInt(e.exStarts.size); e.exStarts.forEach { o.writeLong(it) }
                }
            }
            if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
        }
    }

    private fun readSnap(file: File, cfg: CalendarFeedConfig): Pair<Long, List<Ev>>? = runCatching {
        if (!file.exists()) return null
        DataInputStream(BufferedInputStream(FileInputStream(file))).use { i ->
            if (i.readInt() != SNAP_VERSION) return null
            val key = i.readLong()
            val n = i.readInt()
            val out = ArrayList<Ev>(n)
            repeat(n) {
                val uid = i.readUTF(); val summary = i.readUTF()
                val startMs = i.readLong(); val zone = ZoneId.of(i.readUTF()); val dur = i.readLong()
                val rule = readOpt(i)?.let { parseRule(it) }
                val until = i.readLong().takeIf { it != Long.MIN_VALUE }
                val loc = readOpt(i); val org = readOpt(i); val allDay = i.readBoolean(); val notes = readOpt(i)
                val ex = HashSet<Long>(); repeat(i.readInt()) { ex.add(i.readLong()) }
                out.add(Ev(cfg.name, cfg.secondaryColor, uid, summary, Instant.ofEpochMilli(startMs).atZone(zone), dur, rule, until, loc, org, allDay, null, notes, ex))
            }
            key to out
        }
    }.getOrNull()

    @Synchronized private fun put(f: Feed, list: List<Ev>) {
        events = events + (f.cfg.id to list)
    }

    private fun mondayOf(d: LocalDate): LocalDate = d.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    private fun windowStartMs(): Long = mondayOf(LocalDate.now()).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private suspend fun refresh(dir: File, f: Feed) {
        try {
            val result = withContext(Dispatchers.IO) {
                val conn = (URL(f.cfg.url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = CAL_CONNECT_TIMEOUT_MS
                    readTimeout = CAL_READ_TIMEOUT_MS
                    instanceFollowRedirects = true
                    f.etag?.let { setRequestProperty("If-None-Match", it) }
                    f.lastModified?.let { setRequestProperty("If-Modified-Since", it) }
                }
                try {
                    when (val code = conn.responseCode) {
                        200 -> {
                            val body = conn.inputStream.bufferedReader().use { it.readText() }
                            f.etag = conn.getHeaderField("ETag")
                            f.lastModified = conn.getHeaderField("Last-Modified")
                            val key = keyOf(body, f.cfg)
                            if (key != f.bodyKey) runCatching { cacheFile(dir, f).writeText(body) }
                            Triple(code, body, key)
                        }
                        else -> Triple(code, null, 0L)
                    }
                } finally {
                    conn.disconnect()
                }
            }
            val (code, body, key) = result
            when {
                code == 304 -> Log.i(TAG, "[cal] ${f.cfg.name}: 304")
                body != null && key == f.bodyKey -> Log.i(TAG, "[cal] ${f.cfg.name}: unchanged")
                body != null -> {
                    val parsed = withContext(parseDispatcher) { parse(f.cfg, body, windowStartMs()).also { writeSnap(snapFile(dir, f), key, it) } }
                    f.bodyKey = key
                    put(f, parsed)
                    Log.i(TAG, "[cal] ${f.cfg.name}: ${parsed.size} events")
                }
                else -> Log.w(TAG, "[cal] ${f.cfg.name}: HTTP $code")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.w(TAG, "[cal] ${f.cfg.name}: ${e.javaClass.simpleName}")
        }
    }

    private suspend fun recompute() {
        val snap = withContext(Dispatchers.Default) {
            runCatching { buildSnapshot(events.values.flatten(), LocalDate.now()) }.getOrNull()
        } ?: return
        _snapshot.value = snap
    }

    internal fun buildSnapshot(all: List<Ev>, today: LocalDate): CalSnapshot {
        val zone = ZoneId.systemDefault()
        val monday = mondayOf(today)
        val windowStart = monday.atStartOfDay(zone).toInstant().toEpochMilli()
        val windowEnd = monday.plusDays(CAL_WINDOW_DAYS.toLong()).atStartOfDay(zone).toInstant().toEpochMilli()

        val firstOfMonth = today.withDayOfMonth(1)
        val leadDays = firstOfMonth.dayOfWeek.value % 7 // Sun = 0 .. Sat = 6
        val monthGridStart = firstOfMonth.minusDays(leadDays.toLong())
        val lastOfMonth = today.withDayOfMonth(today.lengthOfMonth())
        val trailDays = 6 - (lastOfMonth.dayOfWeek.value % 7)
        val monthGridCount = ChronoUnit.DAYS.between(monthGridStart, lastOfMonth).toInt() + 1 + trailDays
        val monthStartMs = monthGridStart.atStartOfDay(zone).toInstant().toEpochMilli()
        val monthEndMs = monthGridStart.plusDays(monthGridCount.toLong()).atStartOfDay(zone).toInstant().toEpochMilli()

        val spanStart = minOf(windowStart, monthStartMs)
        val spanEnd = maxOf(windowEnd, monthEndMs)
        val occ = ArrayList<CalOcc>()
        for (ev in all) {
            for (s in occurrences(ev, spanStart - 86_400_000L, spanEnd - 1)) {
                val end = if (ev.allDay) {
                    val days = (ev.durationSec / 86_400L).coerceAtLeast(1L)
                    Instant.ofEpochMilli(s).atZone(zone).toLocalDate().plusDays(days).atStartOfDay(zone).toInstant().toEpochMilli()
                } else s + ev.durationSec * 1000L
                if (end <= spanStart && s < spanStart) continue
                occ.add(CalOcc(ev.summary, s, end, ev.source, ev.secondaryColor, ev.location, ev.organizer, ev.allDay, ev.notes()))
            }
        }
        occ.sortWith(compareBy({ it.startMs }, { it.endMs }))
        val byDate = HashMap<LocalDate, CalDay>(CAL_WINDOW_DAYS + monthGridCount)
        val days = List(CAL_WINDOW_DAYS) { i ->
            val dt = monday.plusDays(i.toLong())
            buildDay(dt, occ, zone).also { byDate[dt] = it }
        }
        val monthDays = List(monthGridCount) { i ->
            val dt = monthGridStart.plusDays(i.toLong())
            byDate[dt] ?: buildDay(dt, occ, zone)
        }
        return CalSnapshot(monday, occ, days, monthGridStart, monthDays)
    }

    private fun buildDay(date: LocalDate, occ: List<CalOcc>, zone: ZoneId): CalDay {
        val ds = date.atStartOfDay(zone).toInstant().toEpochMilli()
        val de = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val timed = occ.filter { !it.allDay && ((it.startMs < de && it.endMs > ds) || (it.startMs == it.endMs && it.startMs in ds until de)) }
        val allDay = occ.filter { it.allDay && it.startMs < de && it.endMs > ds }
        val lane = IntArray(timed.size)
        val laneCount = IntArray(timed.size)
        val laneEnds = ArrayList<Long>()
        var clusterStart = 0
        var clusterEnd = Long.MIN_VALUE
        fun flush(to: Int) {
            for (k in clusterStart until to) laneCount[k] = laneEnds.size
            laneEnds.clear()
            clusterStart = to
            clusterEnd = Long.MIN_VALUE
        }
        timed.forEachIndexed { i, o ->
            val s = maxOf(o.startMs, ds)
            val e = maxOf(minOf(o.endMs, de), s + CAL_LANE_MIN_MINUTES * 60_000L)
            if (i > clusterStart && s >= clusterEnd) flush(i)
            var l = laneEnds.indexOfFirst { it <= s }
            if (l < 0) { l = laneEnds.size; laneEnds.add(e) } else laneEnds[l] = e
            lane[i] = l
            clusterEnd = maxOf(clusterEnd, e)
        }
        flush(timed.size)
        return CalDay(date, ds, de, timed, allDay, lane, laneCount)
    }

    private val windowsZones = mapOf(
        "pacific standard time" to "America/Los_Angeles",
        "mountain standard time" to "America/Denver",
        "us mountain standard time" to "America/Phoenix",
        "central standard time" to "America/Chicago",
        "eastern standard time" to "America/New_York",
        "us eastern standard time" to "America/Indiana/Indianapolis",
        "alaskan standard time" to "America/Anchorage",
        "hawaiian standard time" to "Pacific/Honolulu",
        "atlantic standard time" to "America/Halifax",
        "greenwich standard time" to "Atlantic/Reykjavik",
        "gmt standard time" to "Europe/London",
        "utc" to "UTC",
        "w. europe standard time" to "Europe/Berlin",
        "central europe standard time" to "Europe/Budapest",
        "romance standard time" to "Europe/Paris",
        "india standard time" to "Asia/Kolkata",
        "tokyo standard time" to "Asia/Tokyo",
        "china standard time" to "Asia/Shanghai",
        "aus eastern standard time" to "Australia/Sydney",
    )

    private fun zoneFor(tzid: String?): ZoneId {
        val sys = ZoneId.systemDefault()
        if (tzid.isNullOrBlank()) return sys
        windowsZones[tzid.trim().lowercase()]?.let { return ZoneId.of(it) }
        return runCatching { ZoneId.of(tzid.trim()) }.getOrNull() ?: run {
            if (unknownZones.add(tzid)) Log.w(TAG, "[cal] unknown TZID '$tzid'")
            sys
        }
    }

    private fun unfold(s: String): List<String> {
        val out = ArrayList<String>()
        var cur: String? = null
        var sb: StringBuilder? = null
        var pos = 0
        val n = s.length
        while (pos <= n) {
            val nl = s.indexOf('\n', pos).let { if (it < 0) n else it }
            var end = nl
            if (end > pos && s[end - 1] == '\r') end--
            if (end > pos && (s[pos] == ' ' || s[pos] == '\t') && cur != null) {
                if (sb == null) sb = StringBuilder(cur)
                sb.append(s, pos + 1, end)
            } else {
                cur?.let { out.add(sb?.toString() ?: it) }
                cur = s.substring(pos, end)
                sb = null
            }
            pos = nl + 1
        }
        cur?.let { out.add(sb?.toString() ?: it) }
        return out
    }

    private fun unescape(s: String) = s.replace("\\n", " ").replace("\\N", " ").replace("\\,", ",").replace("\\;", ";").replace("\\\\", "\\")

    private class Line(val name: String, val params: Map<String, String>, val value: String)

    private val wanted = setOf("SUMMARY", "UID", "STATUS", "TRANSP", "X-MICROSOFT-CDO-BUSYSTATUS", "DTSTART", "DTEND", "RRULE", "RECURRENCE-ID", "EXDATE", "LOCATION", "ORGANIZER", "DESCRIPTION")

    private fun lineName(l: String): String? {
        var e = -1
        for (k in l.indices) { val c = l[k]; if (c == ':' || c == ';') { e = k; break } }
        if (e <= 0 || l.indexOf(':') < 0) return null
        return l.substring(0, e).uppercase().takeIf { it in wanted }
    }

    private fun parseLine(l: String): Line? {
        val colon = l.indexOf(':')
        if (colon < 0) return null
        val head = l.substring(0, colon).split(';')
        val name = head[0].uppercase()
        if (name !in wanted) return null
        val params = head.drop(1).mapNotNull { p -> p.indexOf('=').takeIf { it > 0 }?.let { p.substring(0, it).uppercase() to p.substring(it + 1).trim('"') } }.toMap()
        return Line(name, params, l.substring(colon + 1))
    }

    private fun parseTime(l: Line): Pair<ZonedDateTime, Boolean>? {
        val v = l.value.trim()
        val sys = ZoneId.systemDefault()
        if (l.params["VALUE"] == "DATE" || (v.length == 8 && !v.contains('T'))) {
            val d = LocalDate.parse(v, DateTimeFormatter.BASIC_ISO_DATE)
            return d.atStartOfDay(sys) to true
        }
        val utc = v.endsWith("Z")
        val ldt = LocalDateTime.parse(v.removeSuffix("Z"), DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss"))
        val zone = if (utc) ZoneOffset.UTC else zoneFor(l.params["TZID"])
        return ldt.atZone(zone) to false
    }

    private fun parseRule(v: String): Map<String, String> =
        v.split(';').mapNotNull { p -> p.indexOf('=').takeIf { it > 0 }?.let { p.substring(0, it).uppercase() to p.substring(it + 1) } }.toMap()

    internal fun parse(cfg: CalendarFeedConfig, text: String, todayStartMs: Long): List<Ev> {
        val lines = unfold(text)
        val list = ArrayList<Ev>()
        val overrides = ArrayList<Pair<String, Long>>()
        var i = 0
        while (i < lines.size) {
            if (lines[i].trim() != "BEGIN:VEVENT") { i++; continue }
            var summary = ""
            var uid = ""
            var start: Pair<ZonedDateTime, Boolean>? = null
            var end: Pair<ZonedDateTime, Boolean>? = null
            var rrule: Map<String, String>? = null
            var recId: Long? = null
            var status = ""
            var locIdx = -1
            var orgIdx = -1
            var descIdx = -1
            var free = false
            val ex = mutableListOf<Long>()
            i++
            while (i < lines.size && lines[i].trim() != "END:VEVENT") {
                val name = lineName(lines[i])
                val idx = i; i++
                if (name == null) continue
                if (name == "LOCATION") { locIdx = idx; continue }
                if (name == "ORGANIZER") { orgIdx = idx; continue }
                if (name == "DESCRIPTION") { descIdx = idx; continue }
                val l = parseLine(lines[idx]) ?: continue
                runCatching {
                    when (l.name) {
                        "SUMMARY" -> summary = unescape(l.value).trim()
                        "UID" -> uid = l.value.trim()
                        "STATUS" -> status = l.value.trim().uppercase()
                        "TRANSP" -> if (l.value.trim().uppercase() == "TRANSPARENT") free = true
                        "X-MICROSOFT-CDO-BUSYSTATUS" -> if (l.value.trim().uppercase() == "FREE") free = true
                        "DTSTART" -> start = parseTime(l)
                        "DTEND" -> end = parseTime(l)
                        "RRULE" -> rrule = parseRule(l.value)
                        "RECURRENCE-ID" -> recId = parseTime(l)?.first?.toInstant()?.toEpochMilli()
                        "EXDATE" -> l.value.split(',').forEach { v -> parseTime(Line(l.name, l.params, v.trim()))?.let { ex.add(it.first.toInstant().toEpochMilli()) } }
                    }
                }
            }
            recId?.let { overrides.add(uid to it) }
            val s = start ?: continue
            if (status == "CANCELLED" || summary.isBlank()) continue
            if (summary.startsWith("Canceled:", true) || summary.startsWith("Cancelled:", true)) continue
            if (cfg.filterFree && free) continue
            val e = end
            val allDay = s.second
            val dur = when {
                allDay -> (if (e != null && e.second) ChronoUnit.DAYS.between(s.first.toLocalDate(), e.first.toLocalDate()).coerceAtLeast(1L) else 1L) * 86_400L
                e != null && !e.second -> java.time.Duration.between(s.first, e.first).seconds.coerceAtLeast(0)
                else -> 0L
            }
            val rule = if (recId != null) null else rrule
            val startMs = s.first.toInstant().toEpochMilli()
            var untilMs: Long? = null
            if (rule != null) {
                untilMs = rule["UNTIL"]?.let { u -> runCatching { parseUntil(u, s.first.zone) }.getOrNull() }
                if (untilMs != null && untilMs + dur * 1000L < todayStartMs) continue
            } else if (startMs + dur * 1000L < todayStartMs) continue
            val location = if (locIdx < 0) null else parseLine(lines[locIdx])?.let { friendlyLocation(unescape(it.value).trim()) }
            val organizer = if (orgIdx < 0) null else parseLine(lines[orgIdx])?.let { l ->
                l.params["CN"]?.trim()?.takeIf { it.isNotEmpty() }
                    ?: l.value.trim().replace(Regex("^(?i)mailto:"), "").substringBefore('@').takeIf { it.isNotEmpty() }
            }
            val rawNotes = if (descIdx < 0) null else parseLine(lines[descIdx])?.value
            list.add(Ev(cfg.name, cfg.secondaryColor, uid, summary, s.first, dur, rule, untilMs, location, organizer, allDay, rawNotes).also { it.exStarts.addAll(ex) })
        }
        val byUid = list.filter { it.rrule != null }.groupBy { it.uid }
        for ((uid, orig) in overrides) byUid[uid]?.forEach { it.exStarts.add(orig) }
        return list
    }

    private fun parseUntil(u: String, zone: ZoneId): Long {
        val v = u.trim()
        if (v.length == 8) return LocalDate.parse(v, DateTimeFormatter.BASIC_ISO_DATE).plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1
        val ldt = LocalDateTime.parse(v.removeSuffix("Z"), DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss"))
        return ldt.atZone(if (v.endsWith("Z")) ZoneOffset.UTC else zone).toInstant().toEpochMilli()
    }

    private fun dayOf(s: String): DayOfWeek? = when (s.takeLast(2).uppercase()) {
        "MO" -> DayOfWeek.MONDAY; "TU" -> DayOfWeek.TUESDAY; "WE" -> DayOfWeek.WEDNESDAY; "TH" -> DayOfWeek.THURSDAY
        "FR" -> DayOfWeek.FRIDAY; "SA" -> DayOfWeek.SATURDAY; "SU" -> DayOfWeek.SUNDAY; else -> null
    }

    private fun byDayMatches(d: LocalDate, token: String): Boolean {
        if (dayOf(token) != d.dayOfWeek) return false
        val n = token.dropLast(2).toIntOrNull() ?: return true
        return when {
            n > 0 -> (d.dayOfMonth - 1) / 7 + 1 == n
            n < 0 -> (d.lengthOfMonth() - d.dayOfMonth) / 7 + 1 == -n
            else -> true
        }
    }

    private fun monthDayMatches(d: LocalDate, rule: Map<String, String>, startDate: LocalDate): Boolean {
        val byMonthDay = rule["BYMONTHDAY"]?.split(',')?.mapNotNull { it.trim().toIntOrNull() }
        if (!byMonthDay.isNullOrEmpty()) return byMonthDay.any { if (it > 0) d.dayOfMonth == it else d.lengthOfMonth() + it + 1 == d.dayOfMonth }
        val byDay = rule["BYDAY"]?.split(',')
        if (!byDay.isNullOrEmpty()) return byDay.any { byDayMatches(d, it.trim()) }
        return d.dayOfMonth == startDate.dayOfMonth
    }

    private fun dayMatches(d: LocalDate, rule: Map<String, String>, startDate: LocalDate): Boolean {
        val interval = rule["INTERVAL"]?.toIntOrNull()?.coerceAtLeast(1) ?: 1
        return when (rule["FREQ"]) {
            "DAILY" -> ChronoUnit.DAYS.between(startDate, d) % interval == 0L
            "WEEKLY" -> {
                val byDay = rule["BYDAY"]?.split(',')?.mapNotNull { dayOf(it.trim()) }?.toSet() ?: setOf(startDate.dayOfWeek)
                val wkst = rule["WKST"]?.let { dayOf(it) } ?: DayOfWeek.MONDAY
                val adj = TemporalAdjusters.previousOrSame(wkst)
                val weeks = ChronoUnit.WEEKS.between(startDate.with(adj), d.with(adj))
                d.dayOfWeek in byDay && weeks % interval == 0L
            }
            "MONTHLY" -> {
                val months = (d.year - startDate.year) * 12L + d.monthValue - startDate.monthValue
                months % interval == 0L && monthDayMatches(d, rule, startDate)
            }
            "YEARLY" -> {
                val byMonth = rule["BYMONTH"]?.split(',')?.mapNotNull { it.trim().toIntOrNull() } ?: listOf(startDate.monthValue)
                (d.year - startDate.year) % interval == 0 && d.monthValue in byMonth && monthDayMatches(d, rule, startDate)
            }
            else -> false
        }
    }

    internal fun occurrences(ev: Ev, fromMs: Long, toMs: Long): List<Long> {
        val rule = ev.rrule
        val firstMs = ev.start.toInstant().toEpochMilli()
        fun ok(s: Long) = s in fromMs..toMs && s !in ev.exStarts
        if (rule == null) return if (ok(firstMs)) listOf(firstMs) else emptyList()
        val zone = ev.start.zone
        val startDate = ev.start.toLocalDate()
        val time = ev.start.toLocalTime()
        val count = rule["COUNT"]?.toIntOrNull()
        val windowStart = Instant.ofEpochMilli(fromMs).atZone(zone).toLocalDate()
        val windowEnd = Instant.ofEpochMilli(toMs).atZone(zone).toLocalDate()
        var d = if (count != null) startDate else maxOf(startDate, windowStart.minusDays(1))
        val out = ArrayList<Long>()
        var n = 0
        var guard = 0
        while (!d.isAfter(windowEnd) && guard++ < 20_000) {
            if (dayMatches(d, rule, startDate)) {
                val s = ZonedDateTime.of(d, time, zone).toInstant().toEpochMilli()
                if (ev.untilMs != null && s > ev.untilMs) break
                n++
                if (count != null && n > count) break
                if (ok(s)) out.add(s)
            }
            d = d.plusDays(1)
        }
        return out
    }
}
