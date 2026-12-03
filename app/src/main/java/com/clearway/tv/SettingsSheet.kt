package com.clearway.tv

import android.util.Log
import android.view.KeyEvent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

private sealed interface SRow
private class SSection(val title: String) : SRow
private class SOpt(val label: String, val value: () -> String, val accent: () -> Boolean, val step: (Int) -> Unit) : SRow
private object SColor : SRow
private class SAction(val id: String, val label: String, val button: String, val showDone: Boolean = true, val run: () -> Unit) : SRow
private class SInfo(val label: String, val value: () -> String, val total: Boolean = false) : SRow

private fun boolOpt(label: String, on: String = "On", off: String = "Off", get: () -> Boolean, set: (Boolean) -> Unit) =
    SOpt(label, { if (get()) on else off }, { get() }, { set(!get()) })

private fun <T> listOpt(label: String, options: List<T>, text: (T) -> String, get: () -> T, set: (T) -> Unit) =
    SOpt(label, { text(get()) }, { false }, { d ->
        val n = options.size
        val i = options.indexOf(get())
        set(options[if (i < 0) 0 else (i + d + n) % n])
    })

private fun buildRows(tiles: List<Tile>): List<SRow> = buildList {
    add(SSection("Display"))
    add(SAction("phone_setup", "Phone Setup (QR)", "Open", showDone = false) {
        KeyCombos.closeSettings()
        SetupState.open()
    })
    add(SColor)
    add(boolOpt("All apps dock button", get = { UserConfig.showAllApps }, set = { UserConfig.setShowAllApps(it) }))
    add(boolOpt("Always show dock labels", get = { Prefs.alwaysShowDockLabels }, set = { Prefs.alwaysShowDockLabels = it }))
    add(listOpt("Auto standby", SET_STANDBY_OPTIONS, { m -> if (m == 0) "Off" else if (m % 60 == 0) "${m / 60} h" else "$m min" }, { Prefs.autoStandbyMinutes }, { Prefs.autoStandbyMinutes = it }))
    add(boolOpt("Fast no-signal return", get = { Prefs.fastNoSignalReturn }, set = { Prefs.fastNoSignalReturn = it }))
    add(boolOpt("Wi-Fi indicator", get = { Prefs.wifiIndicator }, set = { Prefs.wifiIndicator = it }))
    add(SAction("refresh_home", "Refresh home screen", "Refresh", showDone = false) {
        KeyCombos.closeSettings()
        GlassShadows.invalidate()
        MainActivity.requestRestart()
    })
    add(SSection("Ambient"))
    add(boolOpt("Bouncer", get = { Prefs.bouncerEnabled }, set = { Prefs.bouncerEnabled = it }))
    add(boolOpt("Seasonal bouncer", get = { Prefs.seasonalBouncer }, set = { Prefs.seasonalBouncer = it }))
    add(boolOpt("Bouncer follows input", get = { Prefs.bouncerFollowsInput }, set = { Prefs.bouncerFollowsInput = it }))
    add(boolOpt("Corner counter", "Show", "Hide", get = { Prefs.showCornerCount }, set = { Prefs.showCornerCount = it }))
    add(SAction("reset_corner", "Reset corner count", "Reset") { Prefs.cornerCount = 0 })
    add(SSection("Info line"))
    add(boolOpt("Welcome message", get = { Prefs.greetingLine }, set = { Prefs.greetingLine = it }))
    add(boolOpt("Forecast", get = { Prefs.forecastLine }, set = { Prefs.forecastLine = it }))
    add(boolOpt("Weather alerts", get = { Prefs.weatherAlerts }, set = { Prefs.weatherAlerts = it }))
    add(boolOpt("Air quality", get = { Prefs.airQuality }, set = { Prefs.airQuality = it }))
    add(boolOpt("Calendar pill", get = { Prefs.calendarLine }, set = { Prefs.calendarLine = it }))
    add(boolOpt("On this day", get = { Prefs.onThisDay }, set = { Prefs.onThisDay = it }))
    add(boolOpt("Word of the day", get = { Prefs.wordOfTheDay }, set = { Prefs.wordOfTheDay = it }))
    add(boolOpt("WOTD example", get = { Prefs.wotdExample }, set = { Prefs.wotdExample = it }))
    val hdmiTiles = tiles.filter { it.action is TileAction.Hdmi }
    if (hdmiTiles.isNotEmpty()) {
        add(SSection("Today\u2019s TV time"))
        for (t in hdmiTiles) add(SInfo(t.label, { fmtMinutes(Stats.todayMinutes[t.label] ?: 0) }))
        add(SInfo("Last 7 days", { fmtMinutes(Stats.weekMinutes.values.sum()) }, total = true))
    }
}

private fun SRow.height(): Dp = when (this) {
    is SSection -> SET_SECTION_HEIGHT
    is SOpt, is SAction, is SColor -> SET_ROW_HEIGHT
    is SInfo -> if (total) SET_INFO_HEIGHT + 10.dp else SET_INFO_HEIGHT
}

@Composable
fun SettingsHost() {
    SheetReveal(
        KeyCombos.settingsOpen, KeyCombos.settingsOpen || SheetOrigins.settingsFocused, KeyCombos.settingsWarm,
        { SheetOrigins.settings },
        SET_LEFT, SET_TOP, SET_WIDTH, SET_HEIGHT, SET_CORNER,
    ) { a ->
        androidx.compose.runtime.key(KeyCombos.settingsWarm.session) {
            DisposableEffect(Unit) { KeyCombos.settingsWarm.composed = true; onDispose { KeyCombos.settingsWarm.composed = false } }
            SettingsSheet(a)
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun SettingsSheet(active: State<Boolean>) {
    val night = LocalNight.current
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val tilesVersion = UserConfig.tilesVersion
    var pending by remember { mutableIntStateOf(THEME_CHOICES.indexOfFirst { it.id == Prefs.colorway }.coerceAtLeast(0)) }
    val rows = remember(tilesVersion) { buildRows(UserConfig.dockTiles) }
    val focusable = remember(rows) { rows.indices.filter { rows[it] is SOpt || rows[it] is SAction || rows[it] is SColor } }
    val tops = remember(rows) { FloatArray(rows.size).also { var y = 0f; rows.forEachIndexed { i, r -> it[i] = y; y += r.height().value } } }
    var sel by remember { mutableIntStateOf(focusable.first()) }
    LaunchedEffect(focusable) {
        if (sel !in focusable) sel = focusable.first()
    }
    var doneActionId by remember { mutableStateOf<String?>(null) }
    val scroll = rememberScrollState()
    var viewH by remember { mutableIntStateOf(0) }
    val hl = remember { SpringHL().apply { maxStretch = 0.14f } }
    val hlSprite = HlSprites.get(HlStyles.SETTINGS_ROW, density)
    val fr = remember { FocusRequester() }

    LaunchedEffect(active.value) {
        if (!active.value) return@LaunchedEffect
        Log.i("Clearway", "[ui] settings sheet shown")
        withFrameNanos { }
        runCatching { fr.requestFocus() }
    }
    LaunchedEffect(sel, tops, density) {
        val l = SET_PILL_INSET.value * density
        val t = tops[sel] * density
        val w = (SET_WIDTH.value - SET_PILL_INSET.value * 2f) * density
        val h = SET_ROW_HEIGHT.value * density
        if (!hl.placed) {
            hl.snap(l, t, w, h)
            hl.a.snapTo(1f)
        } else {
            hl.moveTo(l, t, w, h)
        }
    }
    LaunchedEffect(sel, viewH) {
        val top = tops[sel] * density
        val bottom = top + rows[sel].height().value * density
        var want = scroll.value.toFloat()
        val t = top - (if (rows.getOrNull(sel - 1) is SSection) 40f else 6f) * density
        if (t < want) want = t else if (bottom > want + viewH - 30f * density) want = bottom - viewH + 40f * density
        if (sel == focusable.first()) want = 0f
        if (sel == focusable.last()) want = scroll.maxValue.toFloat()
        scroll.animateScrollTo(want.roundToInt().coerceIn(0, scroll.maxValue))
    }
    LaunchedEffect(doneActionId) {
        if (doneActionId != null) { delay(SET_RESET_DONE_MS); doneActionId = null }
    }

    fun move(d: Int) {
        val i = focusable.indexOf(sel)
        sel = focusable[(i + d + focusable.size) % focusable.size]
    }
    fun change(d: Int, enter: Boolean) {
        when (val r = rows[sel]) {
            is SOpt -> r.step(d)
            is SColor -> {
                if (enter) Theme.apply(context, THEME_CHOICES[pending])
                else pending = (pending + d + THEME_CHOICES.size) % THEME_CHOICES.size
            }
            is SAction -> if (enter) {
                r.run()
                if (r.showDone) doneActionId = r.id
            }
            else -> Unit
        }
    }

    Box(Modifier.fillMaxSize().then(if (SheetHasScrim) Modifier.background(Color.Black.copy(alpha = SET_SCRIM_ALPHA)) else Modifier)) {
        SheetLens(SET_LEFT, SET_TOP, SET_WIDTH, SET_HEIGHT, SET_CORNER)
        Column(
            Modifier
                .offset(SET_LEFT, SET_TOP)
                .size(SET_WIDTH, SET_HEIGHT)
                .sheetPane(SET_CORNER, night, SET_SHEET_BASE_ALPHA, SET_LEFT, SET_TOP)
                .clip(RoundedCornerShape(SET_CORNER))
                .focusRequester(fr)
                .focusProperties { canFocus = active.value }
                .onPreviewKeyEvent { e ->
                    val k = e.nativeKeyEvent
                    val down = k.action == KeyEvent.ACTION_DOWN
                    when (k.keyCode) {
                        KeyEvent.KEYCODE_BACK -> { if (down && k.repeatCount == 0) KeyCombos.closeSettings(); true }
                        KeyEvent.KEYCODE_DPAD_UP -> { if (down) move(-1); true }
                        KeyEvent.KEYCODE_DPAD_DOWN -> { if (down) move(1); true }
                        KeyEvent.KEYCODE_DPAD_LEFT -> { if (down) change(-1, false); true }
                        KeyEvent.KEYCODE_DPAD_RIGHT -> { if (down) change(1, false); true }
                        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> { if (down && k.repeatCount == 0) change(1, true); true }
                        else -> false
                    }
                }
                .focusable(),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(start = 34.dp, end = 34.dp, top = 22.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom,
            ) {
                BasicText(SET_TITLE, style = textStyle(if (SHEET_STYLE == SheetStyle.CURRENT) SET_TITLE_SP else 22.sp, TEXT_PRIMARY, lineHeight = SET_TITLE_SP * 1.23f, letterSpacing = (-0.3).sp), color = { night.t1() })
                val appliedIdx = THEME_CHOICES.indexOfFirst { it.id == Prefs.colorway }
                val headerHint = if (rows.getOrNull(sel) is SColor && pending != appliedIdx) {
                    "\u2190 \u2192 preview  \u00B7  Select apply"
                } else {
                    SET_HINT
                }
                BasicText(headerHint, style = textStyle(SET_HINT_SP, TEXT_SECONDARY, lineHeight = SET_HINT_SP * 1.4f), color = { night.t2() })
            }
            Box(Modifier.weight(1f).fillMaxWidth().onSizeChanged { viewH = it.height }.fadedEdges(scroll)) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(scroll, enabled = false)
                        .drawBehind { drawSpringHL(hl, hlSprite) },
                ) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 36.dp)) {
                        rows.forEachIndexed { i, r ->
                            when (r) {
                                is SSection -> SectionRow(r, night)
                                is SOpt -> OptRow(r, i == sel, night)
                                is SColor -> ColorRow(pending, i == sel, night)
                                is SAction -> ActionRow(r, i == sel, doneActionId == r.id, night)
                                is SInfo -> InfoRow(r, night)
                            }
                        }
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(start = 34.dp, end = 34.dp, top = 10.dp, bottom = 18.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                val s = textStyle(SET_HINT_SP, TEXT_SECONDARY, lineHeight = SET_HINT_SP * 1.4f)
                BasicText(SET_FOOTER_LEFT, style = s, color = { night.t2() })
                BasicText("Clearway ${BuildConfig.VERSION_NAME}", style = s, color = { night.t2() })
            }
        }
    }
}

@Composable
private fun SectionRow(r: SSection, night: NightUi) {
    Box(Modifier.fillMaxWidth().height(SET_SECTION_HEIGHT).padding(top = 14.dp), contentAlignment = Alignment.CenterStart) {
        BasicText(
            r.title.uppercase(Locale.US),
            style = textStyle(if (SHEET_STYLE == SheetStyle.CURRENT) SET_SECTION_SP else SHEET_SECTION_SP, TEXT_SECONDARY, lineHeight = SET_SECTION_SP * 1.4f, letterSpacing = if (SHEET_STYLE == SheetStyle.CURRENT) 1.0.sp else 1.1.sp),
            color = { night.t2() },
        )
    }
}

@Composable
private fun OptRow(r: SOpt, focused: Boolean, night: NightUi) {
    val value = r.value()
    val accent = r.accent()
    val rowStyle = textStyle(SET_ROW_SP, TEXT_PRIMARY, lineHeight = SET_ROW_SP * 1.3f)
    Row(Modifier.fillMaxWidth().height(SET_ROW_HEIGHT), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        BasicText(r.label, style = rowStyle, maxLines = 1, softWrap = false, color = { night.t1().scaled(if (focused) 1f else SET_LABEL_ALPHA) })
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val chev = textStyle(20.sp, TEXT_PRIMARY, lineHeight = 22.sp)
            val chevAlpha = if (focused) 0.7f else 0f
            BasicText("\u2039", style = chev, color = { night.t1().scaled(chevAlpha) })
            BasicText(value, style = rowStyle, maxLines = 1, softWrap = false, color = { if (accent) night.accent() else night.t1().scaled(SET_VALUE_ALPHA) })
            BasicText("\u203A", style = chev, color = { night.t1().scaled(chevAlpha) })
        }
    }
}

@Composable
private fun ActionRow(r: SAction, focused: Boolean, done: Boolean, night: NightUi) {
    val rowStyle = textStyle(SET_ROW_SP, TEXT_PRIMARY, lineHeight = SET_ROW_SP * 1.3f)
    Row(Modifier.fillMaxWidth().height(SET_ROW_HEIGHT), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        BasicText(r.label, style = rowStyle, maxLines = 1, softWrap = false, color = { night.t1().scaled(if (focused) 1f else SET_LABEL_ALPHA) })
        Box(
            Modifier
                .glassPane(14.dp, fill = if (focused) PILL_FILL else DOCK_FILL, rimScale = if (focused) 0.9f else 0.55f)
                .padding(horizontal = 14.dp, vertical = 3.dp),
        ) {
            BasicText(if (done) "Done" else r.button, style = textStyle(15.sp, TEXT_PRIMARY, lineHeight = 20.sp), color = { if (focused) night.accent() else night.t1().scaled(SET_VALUE_ALPHA) })
        }
    }
}

@Composable
private fun InfoRow(r: SInfo, night: NightUi) {
    val s = textStyle(SET_INFO_SP, TEXT_PRIMARY, lineHeight = SET_INFO_SP * 1.5f, tabular = true)
    val mod = if (r.total) {
        Modifier.padding(top = 4.dp).drawBehind { drawLine(Color.White.copy(alpha = 0.10f), Offset.Zero, Offset(size.width, 0f), 1.dp.toPx()) }.padding(top = 2.dp)
    } else Modifier
    Row(
        Modifier.fillMaxWidth().then(mod).height(if (r.total) SET_INFO_HEIGHT + 4.dp else SET_INFO_HEIGHT),
        horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(r.label, style = s, color = { night.t1().scaled(SET_VALUE_ALPHA) })
        BasicText(r.value(), style = s, color = { night.t1() })
    }
}

@Composable
private fun ColorRow(pending: Int, focused: Boolean, night: NightUi) {
    val pals = remember { THEME_CHOICES.map { c -> c.colorway?.let { Theme.paletteOf(it).day } } }
    val applied = THEME_CHOICES.indexOfFirst { it.id == Prefs.colorway }
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { PHOTO_THEMES.forEach { ThemeThumbs.load(ctx, it) } }
    val rowStyle = textStyle(SET_ROW_SP, TEXT_PRIMARY, lineHeight = SET_ROW_SP * 1.3f)
    Row(Modifier.fillMaxWidth().height(SET_ROW_HEIGHT), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        BasicText("Color", style = rowStyle, maxLines = 1, softWrap = false, color = { night.t1().scaled(if (focused) 1f else SET_LABEL_ALPHA) })
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(SET_COLOR_GAP), verticalAlignment = Alignment.CenterVertically) {
                THEME_CHOICES.forEachIndexed { i, choice ->
                    val on = focused && i == pending
                    val k = animateFloatAsState(if (on) SET_COLOR_DOT_FOCUS / SET_COLOR_DOT else 1f, spring(0.77f, 380f), label = "colorDot")
                    val p = pals[i]
                    val thumb = choice.photo?.let { ThemeThumbs.get(it.id) }
                    Box(
                        Modifier
                            .size(SET_COLOR_DOT)
                            .graphicsLayer { scaleX = k.value; scaleY = k.value }
                            .drawBehind {
                                val r = size.minDimension / 2f
                                if (p != null) {
                                    drawCircle(Brush.verticalGradient(listOf(p.bgTop, p.bgBottom)), r)
                                    drawCircle(p.accent, r * 0.34f)
                                } else if (thumb != null) {
                                    val side = minOf(thumb.width, thumb.height)
                                    val circle = androidx.compose.ui.graphics.Path().apply { addOval(androidx.compose.ui.geometry.Rect(0f, 0f, size.width, size.height)) }
                                    clipPath(circle) {
                                        drawImage(
                                            thumb, srcOffset = androidx.compose.ui.unit.IntOffset((thumb.width - side) / 2, (thumb.height - side) / 2),
                                            srcSize = IntSize(side, side), dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
                                        )
                                    }
                                } else drawCircle(Color(0xFF14382A), r)
                                drawCircle(
                                    Color.White.copy(alpha = if (on) 1f else 0.22f), r,
                                    style = androidx.compose.ui.graphics.drawscope.Stroke((if (on) SET_COLOR_RING.toPx() / k.value else 1.dp.toPx())),
                                )
                                if (i == applied) drawCircle(Color.White.copy(alpha = 0.8f), 1.6.dp.toPx(), Offset(r, size.height + 4.dp.toPx()))
                            },
                    )
                }
            }
            val isApplied = pending == applied
            BasicText(
                if (Theme.applying) "Applying\u2026" else THEME_CHOICES[pending].name,
                style = rowStyle, maxLines = 1, softWrap = false,
                modifier = Modifier.size(width = 112.dp, height = 24.dp),
                color = { if (isApplied && !Theme.applying) night.accent() else night.t1().scaled(SET_VALUE_ALPHA) },
            )
        }
    }
}
