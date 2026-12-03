package com.clearway.tv

import android.view.KeyEvent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

object AppsSheetState {
    var isOpen by mutableStateOf(false)
        private set

    val warm = SheetWarm()

    fun open() {
        if (isOpen) return
        KeyCombos.closeSettings()
        CalAgenda.close()
        SetupState.close()
        WelcomeTipsState.hide()
        warm.onOpen(0)
        isOpen = true
    }

    fun close() {
        isOpen = false
    }
}

@Composable
fun AppsHost() {
    SheetReveal(
        AppsSheetState.isOpen, AppsSheetState.isOpen || SheetOrigins.appsFocused, AppsSheetState.warm,
        { SheetOrigins.apps },
        APPS_LEFT, APPS_TOP, APPS_WIDTH, APPS_HEIGHT, APPS_CORNER,
    ) { active ->
        androidx.compose.runtime.key(AppsSheetState.warm.session) {
            DisposableEffect(Unit) { AppsSheetState.warm.composed = true; onDispose { AppsSheetState.warm.composed = false } }
            AppsSheet(active)
        }
    }
}

private val APPS_COL_GAP = 10.dp
private val APPS_ROW_GAP = 4.dp
private const val APPS_COLS = 2

private enum class AppsMode { BROWSE, EDIT, MOVING, HIDDEN }

private data class AppActionChoice(val id: String, val label: String, val destructive: Boolean = false)

private fun orderVisibleApps(all: List<LaunchableAppInfo>, order: List<String>, hidden: Set<String>): List<LaunchableAppInfo> {
    val visible = all.filter { it.packageName !in hidden }
    if (order.isEmpty()) return visible
    val rank = HashMap<String, Int>(order.size)
    order.forEachIndexed { idx, pkg -> rank[pkg] = idx }
    return visible.sortedWith(compareBy<LaunchableAppInfo>({ rank[it.packageName] ?: Int.MAX_VALUE }, { it.label.lowercase() }))
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun AppsSheet(active: State<Boolean>) {
    val context = LocalContext.current
    val night = LocalNight.current
    val density = LocalDensity.current.density

    var allApps by remember { mutableStateOf<List<LaunchableAppInfo>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }
    val icons = remember { mutableStateMapOf<String, ImageBitmap>() }
    var refreshTick by remember { mutableIntStateOf(0) }

    var mode by remember { mutableStateOf(AppsMode.BROWSE) }
    var headerBtn by remember { mutableIntStateOf(-1) } // -1 = grid, 0 = primary (Edit/Done/Back), 1 = Hidden(N)
    var sel by remember { mutableIntStateOf(0) }
    var movingList by remember { mutableStateOf<List<LaunchableAppInfo>>(emptyList()) }
    var actionMenuApp by remember { mutableStateOf<LaunchableAppInfo?>(null) }
    var actionSel by remember { mutableIntStateOf(0) }
    var longPressFired by remember { mutableStateOf(false) }

    val scroll = rememberScrollState()
    var viewH by remember { mutableIntStateOf(0) }
    val fr = remember { FocusRequester() }
    val hl = remember { SpringHL().apply { maxStretch = 0.08f } }
    val hlSprite = HlSprites.get(HlStyles.LIST_ROW, density)

    val gridWidthDp = APPS_WIDTH - APPS_LIST_PAD * 2
    val colWidthDp = (gridWidthDp - APPS_COL_GAP) / APPS_COLS
    val rowStepDp = APPS_ROW_HEIGHT + APPS_ROW_GAP

    val cfgOrder = UserConfig.appOrder
    val hiddenSet = remember(UserConfig.hiddenApps) { UserConfig.hiddenApps.toSet() }
    val visibleApps = remember(allApps, cfgOrder, hiddenSet) { orderVisibleApps(allApps, cfgOrder, hiddenSet) }
    val hiddenApps = remember(allApps, hiddenSet) { allApps.filter { it.packageName in hiddenSet }.sortedBy { it.label.lowercase() } }

    val displayedApps = when (mode) {
        AppsMode.MOVING -> movingList
        AppsMode.HIDDEN -> hiddenApps
        AppsMode.BROWSE, AppsMode.EDIT -> visibleApps
    }

    LaunchedEffect(Unit, refreshTick) {
        val list = withContext(Dispatchers.IO) { InputSwitcher.listLaunchableApps(context) }
        allApps = list
        loaded = true
        val firstBatch = withContext(Dispatchers.IO) {
            val m = HashMap<String, ImageBitmap>(16)
            for (app in list.take(14)) {
                if (app.packageName !in icons) {
                    TileIcons.loadAppIconBitmap(context, app.packageName)?.asImageBitmap()?.let { m[app.packageName] = it }
                }
            }
            m
        }
        if (firstBatch.isNotEmpty()) icons.putAll(firstBatch)
        if (list.size > 14) {
            val restBatch = withContext(Dispatchers.IO) {
                val m = HashMap<String, ImageBitmap>(list.size - 14)
                for (app in list.drop(14)) {
                    if (app.packageName !in icons) {
                        TileIcons.loadAppIconBitmap(context, app.packageName)?.asImageBitmap()?.let { m[app.packageName] = it }
                    }
                }
                m
            }
            if (restBatch.isNotEmpty()) icons.putAll(restBatch)
        }
    }

    LaunchedEffect(active.value) {
        if (!active.value) return@LaunchedEffect
        refreshTick++
        withFrameNanos { }
        runCatching { fr.requestFocus() }
    }

    LaunchedEffect(displayedApps.size, mode) {
        if (displayedApps.isEmpty()) {
            sel = 0
            if (mode == AppsMode.HIDDEN) {
                mode = AppsMode.EDIT
                headerBtn = -1
            } else if (mode != AppsMode.MOVING && headerBtn < 0) {
                headerBtn = 0
            }
        } else if (sel !in displayedApps.indices) {
            sel = displayedApps.lastIndex.coerceAtLeast(0)
        }
    }

    val showGridHl = headerBtn < 0 && actionMenuApp == null && displayedApps.isNotEmpty() && sel in displayedApps.indices
    LaunchedEffect(sel, displayedApps.size, showGridHl, active.value) {
        if (!showGridHl) {
            hl.fadeTo(0f, HL_FADE_MS)
            return@LaunchedEffect
        }
        val row = sel / APPS_COLS
        val col = sel % APPS_COLS
        val l = (APPS_LIST_PAD.value + col * (colWidthDp.value + APPS_COL_GAP.value)) * density
        val t = row * rowStepDp.value * density
        val w = colWidthDp.value * density
        val h = APPS_ROW_HEIGHT.value * density
        if (!hl.placed || hl.a.value < 0.02f) {
            hl.snap(l, t, w, h)
            hl.fadeTo(1f, FOCUS_ANIM_MS)
        } else {
            hl.moveTo(l, t, w, h)
        }
    }

    LaunchedEffect(sel, viewH, displayedApps.size, headerBtn) {
        if (displayedApps.isEmpty() || viewH <= 0 || headerBtn >= 0) return@LaunchedEffect
        val row = sel / APPS_COLS
        val top = row * rowStepDp.value * density
        val bottom = top + APPS_ROW_HEIGHT.value * density
        val margin = APPS_SCROLL_MARGIN.value * density
        var want = scroll.value.toFloat()
        if (top - margin < want) want = top - margin
        else if (bottom + margin > want + viewH) want = bottom + margin - viewH
        if (row == 0) want = 0f
        scroll.animateScrollTo(want.roundToInt().coerceIn(0, scroll.maxValue))
    }

    fun launchSelected() {
        val app = displayedApps.getOrNull(sel) ?: return
        AppsSheetState.close()
        InputSwitcher.launchApp(context, app.packageName, app.label)
    }

    fun commitMove() {
        if (mode == AppsMode.MOVING) {
            UserConfig.setAppOrder(movingList.map { it.packageName })
            mode = AppsMode.EDIT
            headerBtn = -1
        }
    }

    fun swapMove(targetIdx: Int) {
        if (sel !in movingList.indices || targetIdx !in movingList.indices || sel == targetIdx) return
        val next = movingList.toMutableList()
        val item = next.removeAt(sel)
        next.add(targetIdx, item)
        movingList = next
        sel = targetIdx
    }

    fun actionChoicesFor(app: LaunchableAppInfo): List<AppActionChoice> = buildList {
        add(AppActionChoice("move", "Move"))
        add(AppActionChoice("hide", "Hide from Apps"))
        if (app.canUninstall) add(AppActionChoice("uninstall", "Uninstall", destructive = true))
        add(AppActionChoice("cancel", "Cancel"))
    }

    fun runAction(app: LaunchableAppInfo, choice: AppActionChoice) {
        actionMenuApp = null
        when (choice.id) {
            "move" -> {
                movingList = visibleApps
                val idx = visibleApps.indexOfFirst { it.packageName == app.packageName }
                if (idx >= 0) sel = idx
                mode = AppsMode.MOVING
                headerBtn = -1
            }
            "hide" -> {
                UserConfig.hideApp(app.packageName)
            }
            "uninstall" -> {
                AppsSheetState.close()
                InputSwitcher.uninstallApp(context, app.packageName)
            }
            else -> Unit
        }
    }

    Box(Modifier.fillMaxSize().then(if (SheetHasScrim) Modifier.background(Color.Black.copy(alpha = SET_SCRIM_ALPHA)) else Modifier)) {
        SheetLens(APPS_LEFT, APPS_TOP, APPS_WIDTH, APPS_HEIGHT, APPS_CORNER)
        Box(
            Modifier
                .offset(APPS_LEFT, APPS_TOP)
                .size(APPS_WIDTH, APPS_HEIGHT)
                .sheetPane(APPS_CORNER, night, SET_SHEET_BASE_ALPHA, APPS_LEFT, APPS_TOP)
                .clip(RoundedCornerShape(APPS_CORNER))
                .focusRequester(fr)
                .focusProperties { canFocus = active.value }
                .onPreviewKeyEvent { e ->
                    val k = e.nativeKeyEvent
                    val down = k.action == KeyEvent.ACTION_DOWN
                    val up = k.action == KeyEvent.ACTION_UP
                    val curMenu = actionMenuApp
                    if (curMenu != null) {
                        val choices = actionChoicesFor(curMenu)
                        when (k.keyCode) {
                            KeyEvent.KEYCODE_BACK -> { if (down && k.repeatCount == 0) actionMenuApp = null; true }
                            KeyEvent.KEYCODE_DPAD_UP -> { if (down) actionSel = (actionSel - 1 + choices.size) % choices.size; true }
                            KeyEvent.KEYCODE_DPAD_DOWN -> { if (down) actionSel = (actionSel + 1) % choices.size; true }
                            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> true
                            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                                if (down && k.repeatCount == 0) {
                                    choices.getOrNull(actionSel)?.let { runAction(curMenu, it) }
                                }
                                true
                            }
                            else -> false
                        }
                    } else if (mode == AppsMode.MOVING) {
                        when (k.keyCode) {
                            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                                if (down && k.repeatCount == 0) commitMove()
                                true
                            }
                            KeyEvent.KEYCODE_DPAD_UP -> { if (down && sel >= APPS_COLS) swapMove(sel - APPS_COLS); true }
                            KeyEvent.KEYCODE_DPAD_DOWN -> {
                                if (down && movingList.isNotEmpty()) {
                                    val next = (sel + APPS_COLS).coerceAtMost(movingList.lastIndex)
                                    if (next != sel) swapMove(next)
                                }
                                true
                            }
                            KeyEvent.KEYCODE_DPAD_LEFT -> { if (down && sel > 0) swapMove(sel - 1); true }
                            KeyEvent.KEYCODE_DPAD_RIGHT -> { if (down && sel + 1 < movingList.size) swapMove(sel + 1); true }
                            else -> false
                        }
                    } else if (headerBtn >= 0) {
                        val hasHiddenBtn = mode == AppsMode.EDIT && hiddenApps.isNotEmpty()
                        when (k.keyCode) {
                            KeyEvent.KEYCODE_BACK -> {
                                if (down && k.repeatCount == 0) {
                                    when (mode) {
                                        AppsMode.HIDDEN -> { mode = AppsMode.EDIT; headerBtn = -1; sel = 0 }
                                        AppsMode.EDIT -> { mode = AppsMode.BROWSE; headerBtn = -1 }
                                        else -> AppsSheetState.close()
                                    }
                                }
                                true
                            }
                            KeyEvent.KEYCODE_DPAD_DOWN -> {
                                if (down && displayedApps.isNotEmpty()) headerBtn = -1
                                true
                            }
                            KeyEvent.KEYCODE_DPAD_LEFT -> {
                                if (down && hasHiddenBtn && headerBtn == 0) headerBtn = 1
                                true
                            }
                            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                if (down && hasHiddenBtn && headerBtn == 1) headerBtn = 0
                                true
                            }
                            KeyEvent.KEYCODE_DPAD_UP -> true
                            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                                if (down && k.repeatCount == 0) {
                                    when (mode) {
                                        AppsMode.BROWSE -> { mode = AppsMode.EDIT; headerBtn = if (visibleApps.isEmpty()) 0 else -1 }
                                        AppsMode.EDIT -> {
                                            if (headerBtn == 1 && hiddenApps.isNotEmpty()) {
                                                mode = AppsMode.HIDDEN; headerBtn = -1; sel = 0
                                            } else {
                                                mode = AppsMode.BROWSE; headerBtn = -1
                                            }
                                        }
                                        AppsMode.HIDDEN -> { mode = AppsMode.EDIT; headerBtn = -1; sel = 0 }
                                        AppsMode.MOVING -> commitMove()
                                    }
                                }
                                true
                            }
                            else -> false
                        }
                    } else {
                        when (k.keyCode) {
                            KeyEvent.KEYCODE_BACK -> {
                                if (down && k.repeatCount == 0) {
                                    when (mode) {
                                        AppsMode.HIDDEN -> { mode = AppsMode.EDIT; sel = 0 }
                                        AppsMode.EDIT -> { mode = AppsMode.BROWSE }
                                        else -> AppsSheetState.close()
                                    }
                                }
                                true
                            }
                            KeyEvent.KEYCODE_DPAD_UP -> {
                                if (down) {
                                    if (sel >= APPS_COLS) sel -= APPS_COLS
                                    else headerBtn = 0
                                }
                                true
                            }
                            KeyEvent.KEYCODE_DPAD_DOWN -> {
                                if (down && displayedApps.isNotEmpty()) {
                                    val next = sel + APPS_COLS
                                    sel = when {
                                        next < displayedApps.size -> next
                                        sel % APPS_COLS == 0 && sel + 1 < displayedApps.size -> sel + 1
                                        else -> sel
                                    }
                                }
                                true
                            }
                            KeyEvent.KEYCODE_DPAD_LEFT -> {
                                if (down && sel % APPS_COLS == 1) sel -= 1
                                true
                            }
                            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                if (down && sel % APPS_COLS == 0 && sel + 1 < displayedApps.size) sel += 1
                                true
                            }
                            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                                if (mode == AppsMode.BROWSE) {
                                    if (down) {
                                        if (k.repeatCount == 0) {
                                            longPressFired = false
                                        } else if (!longPressFired && k.eventTime - k.downTime >= SLEEP_LONG_PRESS_MS) {
                                            longPressFired = true
                                            displayedApps.getOrNull(sel)?.let { app ->
                                                mode = AppsMode.EDIT
                                                actionMenuApp = app
                                                actionSel = 0
                                            }
                                        }
                                    } else if (up) {
                                        if (!longPressFired) launchSelected()
                                        longPressFired = false
                                    }
                                } else if (down && k.repeatCount == 0) {
                                    val app = displayedApps.getOrNull(sel)
                                    if (app != null) {
                                        if (mode == AppsMode.EDIT) {
                                            actionMenuApp = app
                                            actionSel = 0
                                        } else if (mode == AppsMode.HIDDEN) {
                                            UserConfig.unhideApp(app.packageName)
                                        }
                                    }
                                }
                                true
                            }
                            else -> false
                        }
                    }
                }
                .focusable(),
        ) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 34.dp, end = 30.dp, top = 20.dp, bottom = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Bottom) {
                        val heading = when (mode) {
                            AppsMode.BROWSE -> "Apps"
                            AppsMode.EDIT -> "Edit Apps"
                            AppsMode.MOVING -> "Move App"
                            AppsMode.HIDDEN -> "Hidden Apps"
                        }
                        BasicText(
                            heading,
                            style = textStyle(if (SHEET_STYLE == SheetStyle.CURRENT) SET_TITLE_SP else 22.sp, TEXT_PRIMARY, lineHeight = 28.sp, letterSpacing = (-0.3).sp),
                            color = { night.t1() },
                        )
                        if (loaded) {
                            BasicText(
                                "${displayedApps.size}",
                                style = textStyle(14.sp, TEXT_SECONDARY, lineHeight = 20.sp, tabular = true),
                                color = { night.t2() },
                                modifier = Modifier.padding(bottom = 2.dp),
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        when (mode) {
                            AppsMode.BROWSE -> {
                                BasicText(
                                    "Hold Select or \u2191",
                                    style = textStyle(13.sp, TEXT_SECONDARY, lineHeight = 18.sp),
                                    color = { night.t2() },
                                )
                                HeaderPill("Edit", focused = headerBtn == 0, accent = false, night = night)
                            }
                            AppsMode.EDIT -> {
                                if (hiddenApps.isNotEmpty()) {
                                    HeaderPill("Hidden (${hiddenApps.size})", focused = headerBtn == 1, accent = false, night = night)
                                }
                                HeaderPill("Done", focused = headerBtn == 0, accent = true, night = night)
                            }
                            AppsMode.MOVING -> {
                                HeaderPill("\u2190 \u2191 \u2193 \u2192 move \u00B7 Select drop", focused = false, accent = true, night = night)
                            }
                            AppsMode.HIDDEN -> {
                                HeaderPill("Back to Edit", focused = headerBtn == 0, accent = false, night = night)
                            }
                        }
                    }
                }

                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .onSizeChanged { viewH = it.height }
                        .fadedEdges(scroll),
                ) {
                    if (!loaded) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            BasicText("Loading apps\u2026", style = textStyle(16.sp, TEXT_SECONDARY), color = { night.t2() })
                        }
                    } else if (displayedApps.isEmpty()) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            val emptyMsg = if (mode == AppsMode.HIDDEN) "No hidden apps" else "No apps shown \u2014 open Hidden to restore"
                            BasicText(emptyMsg, style = textStyle(16.sp, TEXT_SECONDARY), color = { night.t2() })
                        }
                    } else {
                        val rowCount = (displayedApps.size + APPS_COLS - 1) / APPS_COLS
                        val totalHeight = rowStepDp * rowCount
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .verticalScroll(scroll, enabled = false)
                                .height(totalHeight),
                        ) {
                            Box(
                                Modifier
                                    .fillMaxSize()
                                    .graphicsLayer { }
                                    .drawBehind { drawSpringHL(hl, hlSprite) },
                            )
                            Column(
                                Modifier.fillMaxWidth().padding(horizontal = APPS_LIST_PAD),
                                verticalArrangement = Arrangement.spacedBy(APPS_ROW_GAP),
                            ) {
                                for (r in 0 until rowCount) {
                                    Row(
                                        Modifier.fillMaxWidth().height(APPS_ROW_HEIGHT),
                                        horizontalArrangement = Arrangement.spacedBy(APPS_COL_GAP),
                                    ) {
                                        for (c in 0 until APPS_COLS) {
                                            val idx = r * APPS_COLS + c
                                            val app = displayedApps.getOrNull(idx)
                                            if (app != null) {
                                                val isFocused = headerBtn < 0 && actionMenuApp == null && idx == sel
                                                val isMovingThis = mode == AppsMode.MOVING && idx == sel
                                                AppRowCell(
                                                    app = app,
                                                    icon = icons[app.packageName],
                                                    focused = isFocused,
                                                    moving = isMovingThis,
                                                    editMode = mode == AppsMode.EDIT,
                                                    hiddenMode = mode == AppsMode.HIDDEN,
                                                    night = night,
                                                    modifier = Modifier.width(colWidthDp).height(APPS_ROW_HEIGHT),
                                                )
                                            } else {
                                                Spacer(Modifier.width(colWidthDp).height(APPS_ROW_HEIGHT))
                                            }
                                        }
                                    }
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
                    val leftHint = when (mode) {
                        AppsMode.BROWSE -> "Back to close"
                        AppsMode.EDIT -> "Select app to move, hide, or uninstall"
                        AppsMode.MOVING -> "Press Select or Back to drop"
                        AppsMode.HIDDEN -> "Select app to restore"
                    }
                    val rightHint = when (mode) {
                        AppsMode.BROWSE -> displayedApps.getOrNull(sel)?.packageName.orEmpty()
                        AppsMode.EDIT -> "Back to finish"
                        AppsMode.MOVING -> displayedApps.getOrNull(sel)?.label.orEmpty()
                        AppsMode.HIDDEN -> "Back to Edit"
                    }
                    BasicText(leftHint, style = s, color = { night.t2() })
                    BasicText(rightHint, style = s, maxLines = 1, softWrap = false, color = { night.t2() })
                }
            }

            val menuApp = actionMenuApp
            if (menuApp != null) {
                val choices = actionChoicesFor(menuApp)
                Box(
                    Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        Modifier
                            .width(340.dp)
                            .glassPane(26.dp, fill = SHEET_GLASS_FILL, base = { Color(0xFF101318) }, baseAlpha = 0.86f, rimScale = 0.95f, bottomGlowAlpha = 0.08f)
                            .clip(RoundedCornerShape(26.dp))
                            .padding(horizontal = 22.dp, vertical = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            val bmp = icons[menuApp.packageName]
                            Box(
                                Modifier.size(34.dp).clip(RoundedCornerShape(8.dp)).background(Color.White.copy(alpha = if (bmp == null) 0.10f else 0f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (bmp != null) Image(bitmap = bmp, contentDescription = null, modifier = Modifier.fillMaxSize())
                            }
                            Column(Modifier.weight(1f)) {
                                BasicText(
                                    menuApp.label,
                                    style = textStyle(18.sp, TEXT_PRIMARY, lineHeight = 22.sp).copy(fontWeight = FontWeight.SemiBold),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    color = { night.t1() },
                                )
                                if (!menuApp.canUninstall) {
                                    BasicText(
                                        "System app",
                                        style = textStyle(12.sp, TEXT_SECONDARY, lineHeight = 16.sp),
                                        color = { night.t2() },
                                    )
                                }
                            }
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            choices.forEachIndexed { i, ch ->
                                val on = i == actionSel
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .height(42.dp)
                                        .then(
                                            if (on) {
                                                Modifier.glassPane(
                                                    15.dp,
                                                    fill = PILL_FILL,
                                                    base = if (ch.destructive) ({ Theme.palette.armed }) else ({ night.accent() }),
                                                    baseAlpha = if (ch.destructive) 0.24f else 0.16f,
                                                    rimScale = 1.0f,
                                                )
                                            } else {
                                                Modifier.restTileGlass(15.dp)
                                            },
                                        )
                                        .padding(horizontal = 16.dp),
                                    contentAlignment = Alignment.CenterStart,
                                ) {
                                    BasicText(
                                        ch.label,
                                        style = textStyle(15.5.sp, TEXT_PRIMARY, lineHeight = 20.sp).copy(
                                            fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium,
                                        ),
                                        color = {
                                            when {
                                                ch.destructive && on -> Color(0xFFFFB4B6)
                                                ch.destructive -> Color(0xFFFF9A9E).copy(alpha = 0.82f)
                                                on -> night.t1()
                                                else -> night.t1().scaled(0.80f)
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HeaderPill(label: String, focused: Boolean, accent: Boolean, night: NightUi) {
    val bgBase: (() -> Color)? = when {
        focused || accent -> ({ night.accent() })
        else -> null
    }
    val baseAlpha = when {
        focused -> 0.26f
        accent -> 0.14f
        else -> 0f
    }
    Box(
        Modifier
            .glassPane(
                14.dp,
                fill = if (focused) PILL_FILL else DOCK_FILL,
                base = bgBase,
                baseAlpha = baseAlpha,
                rimScale = if (focused) 1.0f else 0.65f,
            )
            .padding(horizontal = 14.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            label,
            style = textStyle(13.5.sp, TEXT_PRIMARY, lineHeight = 18.sp).copy(
                fontWeight = if (focused || accent) FontWeight.SemiBold else FontWeight.Medium,
            ),
            maxLines = 1,
            softWrap = false,
            color = { if (focused) night.t1() else if (accent) night.accent() else night.t1().scaled(0.85f) },
        )
    }
}

private fun Modifier.restTileGlass(corner: Dp): Modifier = drawWithCache {
    val r = CornerRadius(corner.toPx())
    val fill = Brush.verticalGradient(
        0f to Color.White.copy(alpha = 0.055f),
        0.5f to Color.White.copy(alpha = 0.02f),
        1f to Color.White.copy(alpha = 0.035f),
    )
    val rim = Brush.linearGradient(
        0f to Color.White.copy(alpha = 0.21f),
        0.35f to Color.White.copy(alpha = 0.04f),
        1f to Color.White.copy(alpha = 0.09f),
        start = Offset.Zero,
        end = Offset(size.width, size.height),
    )
    val stroke = Stroke(1.dp.toPx())
    onDrawBehind {
        drawRoundRect(fill, cornerRadius = r)
        drawRoundRect(rim, cornerRadius = r, style = stroke)
    }
}

@Composable
private fun AppRowCell(
    app: LaunchableAppInfo,
    icon: ImageBitmap?,
    focused: Boolean,
    moving: Boolean,
    editMode: Boolean,
    hiddenMode: Boolean,
    night: NightUi,
    modifier: Modifier,
) {
    Row(
        modifier
            .then(
                when {
                    moving -> Modifier.glassPane(APPS_ROW_CORNER, fill = PILL_FILL, base = { night.accent() }, baseAlpha = 0.22f, rimScale = 1.0f)
                    !focused -> Modifier.restTileGlass(APPS_ROW_CORNER)
                    else -> Modifier
                },
            )
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Color.White.copy(alpha = if (icon == null) 0.10f else 0f)),
            contentAlignment = Alignment.Center,
        ) {
            if (icon != null) {
                Image(
                    bitmap = icon,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        BasicText(
            text = app.label,
            modifier = Modifier.weight(1f),
            style = textStyle(16.sp, TEXT_PRIMARY, lineHeight = 20.sp).copy(
                fontWeight = if (focused || moving) FontWeight.SemiBold else FontWeight.Medium,
            ),
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            color = { night.t1().scaled(if (focused || moving) 1f else 0.78f) },
        )
        when {
            moving -> BasicText(
                "\u2190\u2191\u2193\u2192",
                style = textStyle(12.sp, TEXT_PRIMARY, lineHeight = 16.sp).copy(fontWeight = FontWeight.SemiBold),
                color = { night.accent() },
            )
            hiddenMode && focused -> BasicText(
                "Restore",
                style = textStyle(12.5.sp, TEXT_PRIMARY, lineHeight = 16.sp).copy(fontWeight = FontWeight.SemiBold),
                color = { night.accent() },
            )
            editMode && focused -> BasicText(
                "Options",
                style = textStyle(12.5.sp, TEXT_PRIMARY, lineHeight = 16.sp),
                color = { night.t2() },
            )
        }
    }
}
