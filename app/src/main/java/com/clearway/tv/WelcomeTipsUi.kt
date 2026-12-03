package com.clearway.tv

import android.view.KeyEvent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object WelcomeTipsState {
    var isOpen by mutableStateOf(false)
        private set

    val warm = SheetWarm()

    fun open() {
        if (isOpen) return
        warm.onOpen(0)
        isOpen = true
    }

    fun hide() {
        isOpen = false
    }

    fun dismiss() {
        Prefs.welcomeTipsShown = true
        isOpen = false
    }
}

@Composable
fun WelcomeTipsHost() {
    SheetReveal(
        WelcomeTipsState.isOpen, false, WelcomeTipsState.warm,
        { null },
        TIPS_LEFT, TIPS_TOP, TIPS_WIDTH, TIPS_HEIGHT, TIPS_CORNER,
    ) { active ->
        androidx.compose.runtime.key(WelcomeTipsState.warm.session) {
            DisposableEffect(Unit) { WelcomeTipsState.warm.composed = true; onDispose { WelcomeTipsState.warm.composed = false } }
            WelcomeTipsSheet(active)
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun WelcomeTipsSheet(active: State<Boolean>) {
    val night = LocalNight.current
    val fr = remember { FocusRequester() }

    LaunchedEffect(active.value) {
        if (!active.value) return@LaunchedEffect
        withFrameNanos { }
        runCatching { fr.requestFocus() }
    }

    Box(Modifier.fillMaxSize().then(if (SheetHasScrim) Modifier.background(Color.Black.copy(alpha = SET_SCRIM_ALPHA)) else Modifier)) {
        SheetLens(TIPS_LEFT, TIPS_TOP, TIPS_WIDTH, TIPS_HEIGHT, TIPS_CORNER)
        Column(
            Modifier
                .offset(TIPS_LEFT, TIPS_TOP)
                .size(TIPS_WIDTH, TIPS_HEIGHT)
                .sheetPane(TIPS_CORNER, night, SET_SHEET_BASE_ALPHA, TIPS_LEFT, TIPS_TOP)
                .clip(RoundedCornerShape(TIPS_CORNER))
                .focusRequester(fr)
                .focusProperties { canFocus = active.value }
                .onPreviewKeyEvent { e ->
                    val k = e.nativeKeyEvent
                    val down = k.action == KeyEvent.ACTION_DOWN
                    when (k.keyCode) {
                        KeyEvent.KEYCODE_BACK,
                        KeyEvent.KEYCODE_DPAD_CENTER,
                        KeyEvent.KEYCODE_ENTER -> {
                            if (down && k.repeatCount == 0) WelcomeTipsState.dismiss()
                            true
                        }
                        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
                        KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> true
                        else -> false
                    }
                }
                .focusable()
                .padding(horizontal = 32.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                BasicText(
                    "Quick tips",
                    style = textStyle(22.sp, TEXT_PRIMARY, lineHeight = 28.sp, letterSpacing = (-0.3).sp).copy(fontWeight = FontWeight.SemiBold),
                    color = { night.t1() },
                )
                Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    TipRow(
                        iconRes = R.drawable.ic_dock_gear_filled,
                        title = "Clearway Settings & Phone Setup",
                        detail = "Hold Select on Settings, or press Back 5\u00D7",
                        night = night,
                    )
                    TipRow(
                        iconRes = R.drawable.ic_dock_power_bold,
                        title = "Sleep Timer",
                        detail = "Hold Select on Power off to cycle timer presets",
                        night = night,
                    )
                    TipRow(
                        iconRes = R.drawable.ic_corner,
                        title = "Corner Hit Counter",
                        detail = "Press Down 3\u00D7 on the dock (turn on Bouncer in Settings)",
                        night = night,
                    )
                }
            }

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText(
                    "Press Select or Back to continue",
                    style = textStyle(SET_HINT_SP, TEXT_SECONDARY, lineHeight = SET_HINT_SP * 1.4f),
                    color = { night.t2() },
                )
                Box(
                    Modifier
                        .glassPane(18.dp, fill = PILL_FILL, base = { night.accent() }, baseAlpha = 0.20f, rimScale = 1.0f, bottomGlowAlpha = 0.10f)
                        .padding(horizontal = 24.dp, vertical = 8.dp),
                ) {
                    BasicText(
                        "Got it",
                        style = textStyle(15.sp, TEXT_PRIMARY, lineHeight = 20.sp).copy(fontWeight = FontWeight.SemiBold),
                        color = { night.t1() },
                    )
                }
            }
        }
    }
}

private val TIP_CARD_FILL = floatArrayOf(0.085f, 0.03f, 0.05f)

@Composable
private fun TipRow(iconRes: Int, title: String, detail: String, night: NightUi) {
    Row(
        Modifier
            .fillMaxWidth()
            .glassPane(18.dp, fill = TIP_CARD_FILL, rimScale = 0.55f)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            Modifier
                .size(36.dp)
                .glassPane(18.dp, fill = PILL_FILL, rimScale = 0.80f),
            contentAlignment = Alignment.Center,
        ) {
            Image(
                painter = painterResource(iconRes),
                contentDescription = null,
                colorFilter = ColorFilter.tint(night.accent()),
                modifier = Modifier.size(18.dp),
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
            BasicText(
                title,
                style = textStyle(15.5.sp, TEXT_PRIMARY, lineHeight = 20.sp).copy(fontWeight = FontWeight.SemiBold),
                color = { night.t1() },
            )
            BasicText(
                detail,
                style = textStyle(13.5.sp, TEXT_SECONDARY, lineHeight = 18.sp),
                color = { night.t1().scaled(0.76f) },
            )
        }
    }
}
