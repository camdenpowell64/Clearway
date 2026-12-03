package com.clearway.tv

import android.view.KeyEvent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object SetupState {
    var isOpen by mutableStateOf(false)
        private set

    val warm = SheetWarm()

    fun open() {
        if (isOpen) return
        warm.onOpen(0)
        isOpen = true
    }

    fun close() {
        isOpen = false
        SetupServer.stop()
    }
}

object SetupPill {
    var visible by mutableStateOf(false)
    var focused by mutableStateOf(false)
    val requester = FocusRequester()
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun SetupPillView(modifier: Modifier = Modifier) {
    val show = !UserConfig.setupCompleted
    SideEffect { if (SetupPill.visible != show) SetupPill.visible = show }
    LaunchedEffect(show) {
        if (!show && SetupPill.focused) {
            SetupPill.focused = false
            CalPill.returnToDock()
        }
    }
    if (!show) return

    val night = LocalNight.current
    var focused by remember { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    val titleStyle = textStyle(CAL_PILL_TITLE_SP, TEXT_PRIMARY, lineHeight = CAL_PILL_TITLE_SP * 1.3f)

    Row(
        modifier
            .height(CAL_PILL_HEIGHT)
            .glassPane(CAL_PILL_HEIGHT / 2, alpha = { night.dockGlassAlpha() })
            .focusRequester(SetupPill.requester)
            .focusProperties {
                up = if (CalPill.visible) CalPill.requester else FocusRequester.Cancel
                left = FocusRequester.Cancel
                right = FocusRequester.Cancel
                down = FocusRequester.Cancel
            }
            .onFocusChanged {
                focused = it.isFocused
                SetupPill.focused = it.isFocused
            }
            .onPreviewKeyEvent { e ->
                val k = e.nativeKeyEvent
                if (k.keyCode != KeyEvent.KEYCODE_DPAD_DOWN) return@onPreviewKeyEvent false
                if (k.action == KeyEvent.ACTION_DOWN && k.repeatCount == 0) CalPill.returnToDock()
                true
            }
            .clickable(interactionSource = interaction, indication = null) { SetupState.open() }
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(night.accent()),
        )
        BasicText(
            "Set up Clearway",
            style = titleStyle,
            maxLines = 1,
            softWrap = false,
            color = { night.t1().scaled(if (focused) 1f else CAL_PILL_TITLE_ALPHA) },
        )
    }
}

@Composable
fun SetupHost() {
    SheetReveal(
        SetupState.isOpen, SetupState.isOpen || SetupPill.focused, SetupState.warm,
        { TopPills.setup },
        SETUP_LEFT, SETUP_TOP, SETUP_WIDTH, SETUP_HEIGHT, SETUP_CORNER,
    ) { active ->
        androidx.compose.runtime.key(SetupState.warm.session) {
            DisposableEffect(Unit) { SetupState.warm.composed = true; onDispose { SetupState.warm.composed = false } }
            SetupSheet(active)
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun SetupSheet(active: State<Boolean>) {
    val context = LocalContext.current
    val night = LocalNight.current
    val fr = remember { FocusRequester() }

    DisposableEffect(SetupState.isOpen) {
        if (SetupState.isOpen) SetupServer.start(context)
        onDispose { if (!SetupState.isOpen) SetupServer.stop() }
    }

    LaunchedEffect(active.value) {
        if (!active.value) return@LaunchedEffect
        withFrameNanos { }
        runCatching { fr.requestFocus() }
    }

    val activeUrl = SetupServer.url
    val status = SetupServer.status
    val qrBitmap = remember(activeUrl) { activeUrl?.let { QrCode.generate(it, 420) } }

    val statusText = when (status) {
        SetupStatus.OFFLINE -> "No Wi-Fi or Ethernet connection"
        SetupStatus.WAITING -> "Waiting for connection\u2026"
        SetupStatus.CONNECTED -> "Phone connected"
        SetupStatus.SAVED -> "Saved \u2713 \u2014 Restarting\u2026"
    }
    val statusAccent = status == SetupStatus.CONNECTED || status == SetupStatus.SAVED

    Box(Modifier.fillMaxSize().then(if (SheetHasScrim) Modifier.background(Color.Black.copy(alpha = SET_SCRIM_ALPHA)) else Modifier)) {
        SheetLens(SETUP_LEFT, SETUP_TOP, SETUP_WIDTH, SETUP_HEIGHT, SETUP_CORNER)
        Column(
            Modifier
                .offset(SETUP_LEFT, SETUP_TOP)
                .size(SETUP_WIDTH, SETUP_HEIGHT)
                .sheetPane(SETUP_CORNER, night, SET_SHEET_BASE_ALPHA, SETUP_LEFT, SETUP_TOP)
                .clip(RoundedCornerShape(SETUP_CORNER))
                .focusRequester(fr)
                .focusProperties { canFocus = active.value }
                .onPreviewKeyEvent { e ->
                    val k = e.nativeKeyEvent
                    val down = k.action == KeyEvent.ACTION_DOWN
                    when (k.keyCode) {
                        KeyEvent.KEYCODE_BACK -> { if (down && k.repeatCount == 0) SetupState.close(); true }
                        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
                        KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> true
                        else -> false
                    }
                }
                .focusable()
                .padding(horizontal = 36.dp, vertical = 28.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                Modifier.fillMaxWidth().weight(1f),
                horizontalArrangement = Arrangement.spacedBy(36.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(214.dp)
                        .glassPane(26.dp, fill = PILL_FILL, rimScale = 0.85f, bottomGlowAlpha = 0.08f)
                        .padding(8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(18.dp))
                            .background(if (qrBitmap != null) Color.White else Color.White.copy(alpha = 0.08f))
                            .padding(8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (qrBitmap != null) {
                            Image(
                                bitmap = qrBitmap,
                                contentDescription = null,
                                filterQuality = FilterQuality.None,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            BasicText(
                                "Offline",
                                style = textStyle(18.sp, TEXT_SECONDARY),
                                color = { night.t2() },
                            )
                        }
                    }
                }

                Column(
                    Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    val firstTime = !UserConfig.setupCompleted
                    if (firstTime) {
                        val appLabel = remember(context) { context.getString(R.string.app_name) }
                        Box(
                            Modifier
                                .glassPane(12.dp, fill = PILL_FILL, base = { night.accent() }, baseAlpha = 0.16f, rimScale = 0.75f)
                                .padding(horizontal = 12.dp, vertical = 5.dp),
                        ) {
                            BasicText(
                                "Welcome to $appLabel",
                                style = textStyle(13.sp, TEXT_PRIMARY, lineHeight = 16.sp, letterSpacing = 0.3.sp).copy(fontWeight = FontWeight.SemiBold),
                                color = { night.accent() },
                            )
                        }
                    }
                    BasicText(
                        "Set up from your phone",
                        style = textStyle(26.sp, TEXT_PRIMARY, lineHeight = 32.sp, letterSpacing = (-0.3).sp).copy(fontWeight = FontWeight.SemiBold),
                        color = { night.t1() },
                    )
                    BasicText(
                        when {
                            activeUrl != null && firstTime -> "Personalize your dock, weather, and look in a minute \u2014 scan on the same Wi-Fi, or open this link:"
                            activeUrl != null -> "Scan on the same Wi-Fi, or open this link:"
                            firstTime -> "Connect this TV to Wi-Fi or Ethernet to personalize your dock, weather, and look from your phone."
                            else -> "Connect this TV to Wi-Fi or Ethernet, then reopen Setup."
                        },
                        style = textStyle(15.5.sp, TEXT_SECONDARY, lineHeight = 22.sp),
                        color = { night.t1().scaled(0.74f) },
                    )
                    if (activeUrl != null) {
                        Box(
                            Modifier
                                .glassPane(14.dp, fill = PILL_FILL, rimScale = 0.75f)
                                .padding(horizontal = 16.dp, vertical = 9.dp),
                        ) {
                            BasicText(
                                activeUrl,
                                style = textStyle(15.sp, TEXT_PRIMARY, lineHeight = 20.sp, tabular = true),
                                color = { night.t1() },
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(if (statusAccent) night.accent() else night.t2()),
                        )
                        BasicText(
                            statusText,
                            style = textStyle(15.sp, TEXT_PRIMARY, lineHeight = 20.sp),
                            color = { if (statusAccent) night.accent() else night.t2() },
                        )
                    }
                }
            }

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val hintStyle = textStyle(SET_HINT_SP, TEXT_SECONDARY, lineHeight = SET_HINT_SP * 1.4f)
                BasicText(if (!UserConfig.setupCompleted) "Press Back to explore first" else "Press Back to close", style = hintStyle, color = { night.t2() })
                BasicText("Clearway ${BuildConfig.VERSION_NAME}", style = hintStyle, color = { night.t2() })
            }
        }
    }
}
