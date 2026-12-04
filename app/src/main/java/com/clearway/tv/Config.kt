package com.clearway.tv

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Colours
val BASE = Color(0xFF14382A)
val TEXT_PRIMARY = Color(0xFFF3EFE7)
val TEXT_SECONDARY = TEXT_PRIMARY.copy(alpha = 0.41f)
val ACCENT = Color(0xFF52B788)
val ARMED = Color(0xFFE5484D)
val ARMED_GLYPH = Color(0xFFFFB4B6)

// Fonts
val FONT_FAMILY: FontFamily = FontFamily(
    Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold),
)
val DISPLAY_FONT_FAMILY: FontFamily = FontFamily(Font(R.font.inter_display_medium, FontWeight.Medium))

// Background
val BG_TOP = Color(0xFF1B4A37)
val BG_BOTTOM = Color(0xFF0C261C)
const val BG_WASH_ALPHA = 0.18f
const val BG_WASH_W = 0.90f
const val BG_WASH_H = 0.75f
const val GLOW_FADE_END = 0.70f
const val VIGNETTE_ALPHA = 0.12f
const val VIGNETTE_CX = 0.50f
const val VIGNETTE_CY = 0.45f
const val VIGNETTE_RX = 1.20f
const val VIGNETTE_RY = 0.90f
const val VIGNETTE_START = 0.55f
const val DITHER_AMPLITUDE = 2f
const val BG_FADE_MS = 150

// Night mode
enum class NightStyle { DEEP_FOREST, MOONLIT, DIMMED, DARKER, DARKEST }
val NIGHT_EARLY_STYLE = NightStyle.DARKER
val NIGHT_DEEP_STYLE = NightStyle.DARKEST
val NIGHT_DEEP_START: java.time.LocalTime = java.time.LocalTime.of(20, 0)
val NIGHT_DEEP_END: java.time.LocalTime = java.time.LocalTime.of(4, 30)
const val NIGHT_FADE_MS = 2500
val NIGHT_FALLBACK_START: java.time.LocalTime = java.time.LocalTime.of(17, 0)
val NIGHT_FALLBACK_END: java.time.LocalTime = java.time.LocalTime.of(6, 30)

val NIGHT_FOREST_TOP = Color(0xFF10301F)
val NIGHT_FOREST_BOTTOM = Color(0xFF06140D)
const val NIGHT_FOREST_WASH_ALPHA = 0.08f
val NIGHT_MOON_TOP = Color(0xFF0F2A2C)
val NIGHT_MOON_BOTTOM = Color(0xFF050F12)
val NIGHT_MOON_WASH = Color(90, 160, 180)
const val NIGHT_MOON_WASH_ALPHA = 0.09f
const val NIGHT_VIGNETTE_ALPHA = 0.32f

val NIGHT_DIM_T1 = Color(0xFFD2CFC8)
val NIGHT_DIM_T2 = NIGHT_DIM_T1.copy(alpha = 0.55f)
const val NIGHT_DIM_DOCK_GLASS = 0.8f
const val NIGHT_DIM_BOUNCER_ALPHA = 0.25f
val NIGHT_DIM_ACCENT = Color(0xFF4A9873)

val NIGHT_DARKER_TOP = Color(0xFF0B2417)
val NIGHT_DARKER_BOTTOM = Color(0xFF040E09)
const val NIGHT_DARKER_WASH_ALPHA = 0.06f
const val NIGHT_DARKER_VIGNETTE_ALPHA = 0.38f
val NIGHT_DARKER_T1 = Color(0xFFC9C6BF)
val NIGHT_DARKER_T2 = NIGHT_DARKER_T1.copy(alpha = 0.38f)
const val NIGHT_DARKER_DOCK_GLASS = 0.80f
const val NIGHT_DARKER_BOUNCER_ALPHA = 0.22f
val NIGHT_DARKER_ACCENT = Color(0xFF46916E)

val NIGHT_DARKEST_TOP = Color(0xFF081A10)
val NIGHT_DARKEST_BOTTOM = Color(0xFF030B06)
const val NIGHT_DARKEST_WASH_ALPHA = 0.04f
const val NIGHT_DARKEST_VIGNETTE_ALPHA = 0.42f
val NIGHT_DARKEST_T1 = Color(0xFFBDBAB3)
val NIGHT_DARKEST_T2 = NIGHT_DARKEST_T1.copy(alpha = 0.34f)
const val NIGHT_DARKEST_DOCK_GLASS = 0.70f
const val NIGHT_DARKEST_BOUNCER_ALPHA = 0.20f
val NIGHT_DARKEST_ACCENT = Color(0xFF387056)

class NightDim(val t1: Color, val t2: Color, val dockGlass: Float, val bouncerAlpha: Float, val accent: Color)
fun nightDim(style: NightStyle): NightDim? = when (style) {
    NightStyle.DIMMED -> NightDim(NIGHT_DIM_T1, NIGHT_DIM_T2, NIGHT_DIM_DOCK_GLASS, NIGHT_DIM_BOUNCER_ALPHA, NIGHT_DIM_ACCENT)
    NightStyle.DARKER -> NightDim(NIGHT_DARKER_T1, NIGHT_DARKER_T2, NIGHT_DARKER_DOCK_GLASS, NIGHT_DARKER_BOUNCER_ALPHA, NIGHT_DARKER_ACCENT)
    NightStyle.DARKEST -> NightDim(NIGHT_DARKEST_T1, NIGHT_DARKEST_T2, NIGHT_DARKEST_DOCK_GLASS, NIGHT_DARKEST_BOUNCER_ALPHA, NIGHT_DARKEST_ACCENT)
    else -> null
}

// Clock style
enum class ClockStyle { SOLID, GLASS_RIM, GLASS_BRIGHT, FULL_GLASS }
val CLOCK_STYLE = ClockStyle.GLASS_BRIGHT
const val CLOCK_CORNER_RADIUS_PX = 5f
const val CLOCK_ROUND_RADIUS_PX = 5f
const val CLOCK_ROUND_EDGE_PX = 1.2f
const val CLOCK_GLASS_FILL_TOP_ALPHA = 0.48f
const val CLOCK_GLASS_FILL_BOTTOM_ALPHA = 0.30f
const val CLOCK_GLASS_HIGHLIGHT_ALPHA = 0.55f
const val CLOCK_GLASS_HIGHLIGHT_SHIFT_PX = 1.2f
const val CLOCK_GLASS_EDGE_ALPHA = 0.32f
const val CLOCK_GLASS_SHADOW_ALPHA = 0.30f
const val CLOCK_GLASS_SHADOW_BLUR_PX = 5f
const val CLOCK_GLASS_SHADOW_DY_PX = 3f
const val CLOCK_FULL_FILL_TOP_ALPHA = 0.30f
const val CLOCK_FULL_FILL_BOTTOM_ALPHA = 0.12f
const val CLOCK_FULL_HIGHLIGHT_ALPHA = 0.85f
const val CLOCK_FULL_EDGE_ALPHA = 0.40f
const val CLOCK_FULL_RIM_SHIFT_PX = 1.5f
const val CLOCK_FULL_GLOW_ALPHA = 0.15f
const val CLOCK_FULL_GLOW_WIDTH_PX = 2.2f
const val CLOCK_FULL_GLOW_BLUR_PX = 1.4f
const val CLOCK_FULL_SHADOW_ALPHA = 0.26f
const val CLOCK_FULL_SHADOW_BLUR_PX = 7f
const val CLOCK_LENS_SCALE = 1.2f
const val CLOCK_LENS_SHIFT_DP = 4f
const val CLOCK_LENS_ALPHA_MULT = 1.6f
const val CLOCK_NIGHT_BLEND_STEPS = 10

// Dock icon style
enum class IconStyle { SOLID, FROSTED, FROSTED_SHADOW, SOFT, GLASS }
val ICON_STYLE = IconStyle.GLASS
const val ICON_FROSTED_TOP_ALPHA = 0.85f
const val ICON_FROSTED_BOTTOM_ALPHA = 0.58f
const val LABEL_FROSTED_ALPHA = 0.70f
const val ICON_SOFT_ALPHA = 0.72f
const val LABEL_SOFT_ALPHA = 0.62f
const val ICON_SHADOW_ALPHA = 0.25f
const val ICON_SHADOW_BLUR_PX = 2f
const val ICON_SHADOW_DY_PX = 2f

// Header (960x540dp design space)
val DATE_TOP = 72.dp
val DATE_LINE_HEIGHT = 26.dp
val DATE_SP = 20.sp
val WEATHER_ICON_SIZE = 20.dp
val WEATHER_ICON_GAP = 6.dp
val DATE_SEPARATOR_MARGIN = 10.dp
val CLOCK_TOP = 86.dp
val CLOCK_SP = 132.sp
val CLOCK_LETTER_SPACING = (-5.3).sp
val ROTATE_LINE_TOP = 230.dp
val ROTATE_LINE_SP = 17.5.sp
const val ROTATING_LINE_ALPHA = 0.60f
const val ROTATING_LINE_WORD_ALPHA = 0.70f
const val ROTATE_LINE_SECONDS = 18
const val ROTATE_FADE_MS = 600
val ROTATE_DRIFT = 4.dp

// Dock geometry
val DOCK_HEIGHT = 150.dp
val DOCK_INSET = 12.dp
val DOCK_CORNER = 48.dp
val DOCK_BOTTOM_Y = 492.dp
val CELL_WIDTH = 112.dp
val POWER_WIDTH = 116.dp
val CELL_GAP = 10.dp
val DOCK_SPLIT = 33.dp
val DIVIDER_HEIGHT = 64.dp
const val DIVIDER_ALPHA = 0.14f
val DOCK_CELL_HEIGHT = DOCK_HEIGHT - DOCK_INSET * 2
val DOCK_TOP_Y = DOCK_BOTTOM_Y - DOCK_HEIGHT
val PILL_CORNER = DOCK_CORNER - DOCK_INSET

const val MAX_DOCK_TILES = 6

data class DockMetrics(
    val dockWidth: Dp,
    val cellWidth: Dp,
    val powerWidth: Dp,
    val cellGap: Dp,
    val split: Dp,
)

fun dockMetricsFor(inputCount: Int, utilityCount: Int = 2): DockMetrics {
    val n = inputCount.coerceIn(1, MAX_DOCK_TILES)
    val u = utilityCount.coerceIn(2, 3)
    val cellW: Dp
    val powerW: Dp
    val gap: Dp
    val split: Dp
    if (u == 2) {
        when {
            n <= 4 -> { cellW = CELL_WIDTH; powerW = POWER_WIDTH; gap = CELL_GAP; split = DOCK_SPLIT }
            n == 5 -> { cellW = 100.dp; powerW = 104.dp; gap = 8.dp; split = 26.dp }
            else -> { cellW = 90.dp; powerW = 94.dp; gap = 8.dp; split = 22.dp }
        }
    } else {
        when {
            n <= 3 -> { cellW = CELL_WIDTH; powerW = 108.dp; gap = CELL_GAP; split = 30.dp }
            n == 4 -> { cellW = 104.dp; powerW = 100.dp; gap = 8.dp; split = 26.dp }
            n == 5 -> { cellW = 94.dp; powerW = 90.dp; gap = 8.dp; split = 22.dp }
            else -> { cellW = 86.dp; powerW = 84.dp; gap = 6.dp; split = 18.dp }
        }
    }
    val w = DOCK_INSET * 2 + cellW * n + gap * (n - 1) + split + powerW * u + gap * (u - 1)
    return DockMetrics(w, cellW, powerW, gap, split)
}

fun dockWidthFor(inputCount: Int, utilityCount: Int = 2): Dp = dockMetricsFor(inputCount, utilityCount).dockWidth

val DEVICE_GLYPH_WIDTH = 64.dp
val DEVICE_GLYPH_HEIGHT = 54.dp
val ICON_GLYPH_SIZE = 40.dp
val GLYPH_LABEL_GAP = 8.dp
val CELL_LABEL_SP = 15.sp
val GLYPH_LIFT = 2.dp
const val FOCUS_ANIM_MS = 180
const val POWER_LABEL = "Power off"
const val POWER_ARMED_LABEL = "Press again"
const val POWER_ARM_SECONDS = 4
const val ARMED_ANIM_MS = 150

// Focus pill motion
const val PILL_SPRING_DAMPING = 0.77f
const val PILL_SPRING_STIFFNESS = 380f
const val PILL_STRETCH_PER_SPEED = 0.00025f
const val PILL_STRETCH_MAX = 0.18f
const val HL_CROSS_SHRINK = 0.4f
const val HL_TOP_RELEASE_MS = 40L
const val HL_FADE_MS = 140
val HL_SWITCH_CORNER = 14.dp

// Glass finish
val DOCK_FILL = floatArrayOf(0.06f, 0.02f, 0.03f)
val PILL_FILL = floatArrayOf(0.20f, 0.08f, 0.11f)
val GLASS_FILL_POS = floatArrayOf(0f, 0.48f, 1f)
val RIM_WIDTH = 1.25.dp
val RIM_ALPHA = floatArrayOf(0.55f, 0.10f, 0.03f, 0.22f)
val RIM_POS = floatArrayOf(0f, 0.30f, 0.60f, 1f)
const val DOCK_RIM_SCALE = 0.7f
val PILL_RIM_ALPHA = floatArrayOf(0.85f, 0.10f, 0.03f, 0.35f)
val TOP_LINE_HEIGHT = 1.dp
const val DOCK_TOP_LINE_ALPHA = 0.12f
const val PILL_TOP_LINE_ALPHA = 0.18f
val BOTTOM_GLOW_HEIGHT = 10.dp
const val DOCK_BOTTOM_GLOW_ALPHA = 0.07f
const val PILL_BOTTOM_GLOW_ALPHA = 0.10f
const val ARMED_FILL_ALPHA = 0.30f
val ARMED_RIM_ALPHA = floatArrayOf(0.95f, 0.35f, 0.55f, 0.90f)
val ARMED_RIM_POS = floatArrayOf(0f, 0.40f, 0.70f, 1f)
const val PILL_GLOW_ALPHA = 0.26f
const val ARMED_GLOW_ALPHA = 0.28f
val PILL_GLOW_BLUR = 28.dp
val PILL_GLOW_OFFSET_Y = 6.dp
const val DOCK_SHADOW_ALPHA = 0.45f
val DOCK_SHADOW_BLUR = 24.dp
val DOCK_SHADOW_OFFSET_Y = 10.dp
val DOCK_SHADOW_INSET = 8.dp
const val SHADOW_BITMAP_SCALE = 0.5f

// Auto-return
const val AUTO_HOME_ENABLED = true
const val AUTO_HOME_DELAY_SECONDS = 1
const val NO_SIGNAL_GRACE_SECONDS = 15
const val UNMANAGED_NO_SIGNAL_SECONDS = 20

// Greeting & bouncer
const val GREETING_ROTATE_MIN_SECONDS = 120
const val GREETING_ROTATE_MAX_SECONDS = 180
const val BOUNCER_ENABLED = false
const val BOUNCER_SIZE_DP = 72
const val BOUNCER_SPEED_DP = 45f
const val BOUNCER_ALPHA = 0.35f
const val BOUNCER_FLASH_ALPHA = 0.9f
val BOUNCER_COLOR = ACCENT
const val BOUNCER_SWAP_MIN_SECONDS = 180f
const val BOUNCER_SWAP_MAX_SECONDS = 300f
val BOUNCER_ICONS = listOf(R.drawable.wiz_star)
const val BOUNCER_SPEED_MIN_MULT = 0.75f
const val BOUNCER_SPEED_MAX_MULT = 2.5f
const val BOUNCER_SPEED_CHANGE_MIN_SECONDS = 60f
const val BOUNCER_SPEED_CHANGE_MAX_SECONDS = 120f
const val BOUNCER_SUPERSONIC_CHANCE = 0.01f
const val BOUNCER_SUPERSONIC_MULT = 25f
const val BOUNCER_SUPERSONIC_SECONDS = 8f
const val WORD_OF_THE_DAY_ENABLED = true

// Dock tiles
data class Tile(
    val id: String,
    val label: String,
    val iconKey: String,
    val glyphWidth: Dp,
    val glyphHeight: Dp,
    val iconOffsetY: Dp = 0.dp,
    val action: TileAction,
    val appIconGlass: Boolean = true,
)

sealed interface TileAction {
    data class Hdmi(val port: Int, val inputIdOverride: String? = null) : TileAction
    data class App(val packageName: String) : TileAction
    data object OpenApps : TileAction
    data object OpenSettings : TileAction
}

// Lensing
const val LENS_ENABLED = true
const val LENS_BEZEL_DP = 18
const val LENS_MAX_DISP_DP = 5f
const val LENS_MESH = 16
const val LENS_INCLUDE_PILL = true
const val LENS_PILL_K = 0.8f
const val LENS_BUMP_SKEW = 0.6f
const val LENS_BUMP_POWER = 1.5f

// Data feeds
const val HTTP_USER_AGENT = "Clearway/1.0 (Android TV launcher)"
const val LINE_PRIO_ALERT = 100
const val LINE_PRIO_AQI = 80
const val LINE_PRIO_UV = 70
const val LINE_PRIO_RAIN = 60
const val LINE_PRIO_FORECAST = 40
const val LINE_PRIO_OTD = 20
const val WX_FORECAST_REFRESH_MIN = 60L
const val WX_ALERT_ACTIVE_REFRESH_MIN = 15L
const val WX_ALERT_IDLE_REFRESH_MIN = 60L
const val WX_RAIN_PROB_PCT = 50
const val WX_RAIN_LOOKAHEAD_H = 12
const val WX_AQI_MIN = 100
const val WX_UV_MIN = 8.0
const val WOTD_EXAMPLE_MAX_CHARS = 110
const val OTD_MAX_CHARS = 100
const val NET_WIFI_LEVELS = 4
const val NET_WIFI_POLL_MS = 30_000L

// Core features
const val AUTO_STANDBY_DEFAULT_MINUTES = 120
const val STANDBY_WARNING_SECONDS = 60
val SLEEP_TIMER_PRESETS = listOf(30, 60, 90)
const val SLEEP_LONG_PRESS_MS = 600L
const val HDMI_LONG_PRESS_ON_VIA_SWITCH = true
const val DOCK_TURNING_ON_LABEL = "Turning on\u2026"
const val DOCK_NOT_SUPPORTED_LABEL = "Not supported"
const val DOCK_LONG_PRESS_FEEDBACK_MS = 2_000L
const val CONSOLE_ON_DEBOUNCE_SECONDS = 5L
const val STATS_FLUSH_SECONDS = 60L
const val STATS_KEEP_DAYS = 7
const val CHEAT_WINDOW_MS = 4_000L
const val SETTINGS_COMBO_PRESSES = 5
const val SETTINGS_COMBO_WINDOW_MS = 3_000L

class BouncerSeason(val name: String, val start: java.time.MonthDay, val end: java.time.MonthDay)
val BOUNCER_SEASONS = listOf(
    BouncerSeason("december", java.time.MonthDay.of(12, 1), java.time.MonthDay.of(12, 31)),
    BouncerSeason("halloween", java.time.MonthDay.of(10, 25), java.time.MonthDay.of(10, 31)),
)

const val DEFAULT_WIFI_INDICATOR = true
const val DEFAULT_GREETING_LINE = true
const val DEFAULT_FORECAST_LINE = true
const val DEFAULT_WEATHER_ALERTS = true
const val DEFAULT_AIR_QUALITY = true
const val DEFAULT_CALENDAR_LINE = true
const val DEFAULT_ON_THIS_DAY = true
const val DEFAULT_WOTD_EXAMPLE = true
const val DEFAULT_SEASONAL_BOUNCER = true
const val DEFAULT_BOUNCER_FOLLOWS_INPUT = true
const val DEFAULT_SHOW_CORNER_COUNT = true
const val DEFAULT_FAST_NO_SIGNAL_RETURN = true

// Home UI
val WIFI_SIZE = 20.dp
val WIFI_MARGIN = 24.dp
const val WIFI_UNLIT_ALPHA = 0.2f
const val WIFI_GLYPH_ALPHA = 0.55f

val CONSOLE_DOT_SIZE = 5.dp
val CONSOLE_DOT_BOTTOM = 8.dp
const val CONSOLE_DOT_GLOW_ALPHA = 0.22f
const val CONSOLE_DOT_GLOW_SCALE = 2.4f
const val CONSOLE_DOT_FADE_MS = 300
const val SLEEP_LABEL_FORMAT = "Off in %s"

val STANDBY_TOAST_BOTTOM = 208.dp
val STANDBY_TOAST_HEIGHT = 46.dp
val STANDBY_TOAST_CORNER = 23.dp
val STANDBY_TOAST_PAD_START = 14.dp
val STANDBY_TOAST_PAD_END = 22.dp
val STANDBY_TOAST_GAP = 11.dp
val STANDBY_TOAST_SP = 17.sp
const val STANDBY_TOAST_TEXT_ALPHA = 0.70f
const val STANDBY_TOAST_FADE_MS = 400
val STANDBY_RING_SIZE = 24.dp
val STANDBY_RING_STROKE = 2.4.dp
const val STANDBY_RING_TRACK_ALPHA = 0.16f
const val STANDBY_TOAST_PREFIX = "Turning off in "
const val STANDBY_TOAST_SUFFIX = " \u00B7 press any key"

val ROTATE_LINE_ORDER = listOf("greeting", "wotd", "forecast", "alert", "example", "aqi", "uv", "alert", "otd")
val ROTATE_ITEM_GAP = 10.dp
val ALERT_DOT_SIZE = 9.dp
val ALERT_DOT_GLOW_PAD = 3.6.dp
const val ALERT_DOT_GLOW_ALPHA = 0.35f
val ALERT_AMBER_DAY = Color(0xFFDDA55E)
val ALERT_AMBER_EARLY = Color(0xFFBD8C52)
val ALERT_AMBER_DEEP = Color(0xFFA47A48)
const val ROTATE_GREETING_FADE_MS = 900

const val CORNER_TOAST_SECONDS = 5
const val CORNER_COMBO_PRESSES = 3
const val CORNER_COMBO_WINDOW_MS = 1500L
val CORNER_TOAST_HEIGHT = 38.dp
val CORNER_TOAST_MARGIN = 24.dp
val CORNER_TOAST_PAD_START = 13.dp
val CORNER_TOAST_PAD_END = 16.dp
val CORNER_TOAST_GAP = 8.dp
val CORNER_TOAST_SP = 15.sp
val CORNER_TOAST_ICON = 17.dp
const val CORNER_TOAST_TEXT_ALPHA = 0.70f
const val CORNER_TOAST_FADE_MS = 450
const val CORNER_TOAST_TEXT = "Corner hit \u00B7 %d"

val BOUNCER_CHEAT_ICON = R.drawable.wiz_flame
val BOUNCER_SEASON_ICONS = mapOf(
    "december" to R.drawable.wiz_snowflake,
    "halloween" to R.drawable.ic_bn_pumpkin,
    "birthday" to R.drawable.ic_bn_cake,
)

const val BG_PRELOAD_DELAY_MS = 3000L
const val BG_CACHE_PRUNE_DAYS = 30L
const val ARMED_CLASH_DEG = 35.0
const val ARMED_CLASH_L_DROP = 0.10
val SET_COLOR_DOT = 15.dp
val SET_COLOR_DOT_FOCUS = 24.dp
val SET_COLOR_GAP = 7.dp
val SET_COLOR_RING = 2.dp

// Settings sheet
const val SET_SHEET_BASE_ALPHA = 0.99f
val SET_SHEET_FILL = floatArrayOf(0.09f, 0.065f, 0.04f)
const val SET_SCRIM_ALPHA = 0.52f
const val SET_FADE_MS = 300
const val SET_START_SCALE = 0.96f
val SET_LEFT = 150.dp
val SET_TOP = 34.dp
val SET_WIDTH = 660.dp
val SET_HEIGHT = 474.dp
val SET_CORNER = 36.dp
val SET_ROW_HEIGHT = 42.dp
val SET_SECTION_HEIGHT = 36.dp
val SET_INFO_HEIGHT = 30.dp
val SET_TITLE_SP = 26.sp
val SET_ROW_SP = 17.sp
val SET_SECTION_SP = 14.sp
val SET_INFO_SP = 16.sp
val SET_HINT_SP = 14.sp
const val SET_LABEL_ALPHA = 0.85f
const val SET_VALUE_ALPHA = 0.75f
val SET_PILL_INSET = 10.dp
val SET_PILL_CORNER = 21.dp
const val SET_PILL_RING_ALPHA = 0.35f
const val SET_TITLE = "Settings"
const val SET_HINT = "\u2191 \u2193 move  \u00B7  \u2190 \u2192 change"
const val SET_FOOTER_LEFT = "Back to close"
val SET_STANDBY_OPTIONS = listOf(0, 60, 120, 180, 240)
const val SET_RESET_DONE_MS = 1400L

// Calendar
const val CAL_REFRESH_MINUTES = 15L
const val CAL_NOW_GRACE_MINUTES = 5L
const val CAL_SOON_MINUTES = 15L
const val LINE_PRIO_CAL_SOON = 110
const val CAL_COUNTDOWN_MAX_MINUTES = 60L
val CAL_TOMORROW_AFTER: java.time.LocalTime = java.time.LocalTime.of(18, 0)
const val CAL_TITLE_MAX_CHARS = 42
const val CAL_CONNECT_TIMEOUT_MS = 10_000
const val CAL_READ_TIMEOUT_MS = 20_000

val ROTATE_LINE_MAX_WIDTH = 600.dp
const val ROTATE_LINE_MAX_LINES = 2
const val ROTATE_LINE_LINE_HEIGHT = 1.3f

val CONSOLE_DOT_BESIDE_GAP = 6.dp
val CONSOLE_DOT_BESIDE_NUDGE = 1.4.dp

const val CAL_WINDOW_DAYS = 14
const val CAL_LANE_MIN_MINUTES = 25L
val CAL_PILL_RIGHT = 32.dp
val CAL_PILL_TOP = 18.dp
val CAL_PILL_HEIGHT = 44.dp
val CAL_PILL_PAD_START = 12.dp
val CAL_PILL_PAD_END = 14.dp
val CAL_PILL_GAP = 9.dp
val CAL_PILL_ICON = 20.dp
val CAL_PILL_MAX_WIDTH = 230.dp
val CAL_PILL_CAPTION_SP = 10.sp
val CAL_PILL_TITLE_SP = 13.sp
val CAL_PILL_TITLE_MAX_WIDTH = 120.dp
const val CAL_PILL_CAPTION_FOCUS_ALPHA = 0.75f
const val CAL_PILL_TOMORROW_PREFIX = "Tomorrow \u00B7 "
const val CAL_PILL_TITLE_ALPHA = 0.88f
const val CAL_PILL_TIME_ALPHA = 0.60f
const val CAL_PILL_ICON_ALPHA = 0.80f
const val CAL_PILL_SOON_FILL_TOP = 0.20f
const val CAL_PILL_SOON_FILL_BOTTOM = 0.08f
const val CAL_PILL_SOON_GLOW_ALPHA = 0.85f
val CAL_PILL_SOON_RIM_ALPHA = floatArrayOf(0.75f, 0.14f, 0.03f, 0.38f)
const val CAL_PILL_GLOW_RINGS = 6
val CAL_PILL_GLOW_STEP = 2.5.dp
const val CAL_PILL_MAX_INPROGRESS_MINUTES = 180L
const val CAL_PILL_NOW_PREFIX = "Now \u00B7 until "
const val CAL_PILL_IN_PREFIX = "in "
const val CAL_PILL_AT_PREFIX = "at "

val CAL_AG_LEFT = 100.dp
val CAL_AG_TOP = 50.dp
val CAL_AG_WIDTH = 760.dp
val CAL_AG_HEIGHT = 440.dp
val CAL_AG_CORNER = 36.dp
const val CAL_AG_FADE_MS = 0
const val PANE_PRERENDER_RADIUS = 3
val CAL_AG_TITLE_SP = 26.sp
val CAL_AG_HINT_SP = 14.sp
val CAL_AG_HEADER_PAD_H = 30.dp
val CAL_AG_HEADER_PAD_TOP = 18.dp
val CAL_AG_HEADER_PAD_BOTTOM = 6.dp
val CAL_AG_FOOTER_PAD_TOP = 6.dp
val CAL_AG_FOOTER_PAD_BOTTOM = 14.dp
const val CAL_AG_GRID_FRACTION = 0.6f
val CAL_AG_AXIS_WIDTH = 34.dp
const val CAL_AG_DP_PER_MINUTE = 1.1f
val CAL_AG_MIN_BLOCK_HEIGHT = 26.dp
val CAL_AG_GRID_PAD_V = 10.dp
val CAL_AG_GRID_PAD_H = 14.dp
const val CAL_AG_WINDOW_MARGIN_MINUTES = 30
val CAL_AG_BLOCK_CORNER = 12.dp
val CAL_AG_BLOCK_TALL = 46.dp
val CAL_AG_BLOCK_TITLE2 = 70.dp
val CAL_AG_BLOCK_TITLE_SP = 14.sp
val CAL_AG_BLOCK_TIME_SP = 12.sp
val CAL_AG_HOUR_SP = 12.sp
val CAL_AG_NOW_SP = 11.5.sp
const val CAL_AG_PAST_ALPHA = 0.40f
const val CAL_AG_PAST_FOCUS_ALPHA = 0.82f
const val CAL_AG_HOUR_LINE_ALPHA = 0.09f
const val CAL_AG_HALF_LINE_ALPHA = 0.04f
val CAL_AG_SCROLL_MARGIN = 30.dp
const val CAL_AG_NOW_FRACTION = 0.33f
val CAL_AG_CHIP_HEIGHT = 24.dp
val CAL_AG_CHIP_MAX_WIDTH = 200.dp
val CAL_AG_DETAIL_PAD_START = 24.dp
val CAL_AG_DETAIL_PAD_END = 26.dp
val CAL_AG_DETAIL_GAP = 14.dp
val CAL_AG_DETAIL_TITLE_SP = 22.sp
val CAL_AG_DETAIL_TIME_SP = 16.sp
val CAL_AG_DETAIL_LABEL_SP = 11.5.sp
val CAL_AG_DETAIL_VALUE_SP = 15.sp
const val CAL_NOTES_MIN_LETTERS = 4
const val CAL_ENDING_NOW_TEXT = "In progress \u00B7 ending now"
const val CAL_NOTES_MAX_CHARS = 220
const val CAL_NOTES_MAX_LINES = 4
val CAL_NOTES_SP = 13.sp
const val CAL_NOTES_ALPHA = 0.62f
const val CAL_AG_HINT = "\u2191 \u2193 event  \u00B7  \u2190 \u2192 day  \u00B7  Back to close"
const val CAL_AG_EMPTY = "No events"
const val CAL_AG_BASE_ALPHA = 0.99f
val CAL_AG_GRID_TOP_PAD = 12.dp

val CAL_WK_LEFT = 20.dp
val CAL_WK_TOP = 20.dp
val CAL_WK_WIDTH = 920.dp
val CAL_WK_HEIGHT = 500.dp
val CAL_WK_CORNER = 32.dp
val CAL_WK_PAD_H = 18.dp
const val CAL_WK_DEFAULT_START_HOUR = 8
const val CAL_WK_DEFAULT_END_HOUR = 18
val CAL_WK_AVAIL_HEIGHT = 336.dp
const val CAL_WK_MIN_DP_PER_MINUTE = 0.7f
const val CAL_WK_MAX_DP_PER_MINUTE = 1.0f
val CAL_WK_MIN_BLOCK_HEIGHT = 18.dp
val CAL_WK_BLOCK_TITLE_SP = 13.sp
val CAL_WK_BLOCK_TIME_SP = 11.5.sp
val CAL_WK_HEAD_HEIGHT = 46.dp
val CAL_WK_HEAD_LABEL_SP = 11.5.sp
val CAL_WK_HEAD_DATE_SP = 19.sp
val CAL_WK_ALLDAY_HEIGHT = 28.dp
val CAL_WK_CARD_WIDTH = 230.dp
val CAL_WK_CARD_GAP = 8.dp
const val CAL_WK_HINT = "\u2191 \u2193 event  \u00B7  \u2190 \u2192 day  \u00B7  Select opens day  \u00B7  Back to close"
const val CAL_MO_HINT = "\u2191 \u2193 \u2190 \u2192 day  \u00B7  Select opens day  \u00B7  Back to close"
const val CAL_WK_FOOTER_RIGHT = "Mon \u2013 Fri"
val CAL_AG_FADE_BOTTOM = 22.dp

// Dock icons & labels
const val DOCK_ICON_SCALE = 1.15f
fun dockGlyph(base: Dp, cellWidth: Dp = CELL_WIDTH): Dp = minOf(base * Prefs.dockIconScale, cellWidth - 12.dp)
val DOCK_DOT_ICON_GAP = 13.dp
val DOCK_SLEEP_SHORT_SP = 12.5.sp
const val DOCK_LABEL_ALPHA = 0.70f
const val DOCK_LABEL_HIDE_MS = 2500L
const val DOCK_WARM_ENABLED = true
const val DOCK_WARM_DELAY_MS = 1500L
const val DOCK_WARM_MOVE_MS = 500L
const val ROTATE_PRESTAGE_DELAY_MS = 3000L
const val ROTATE_HIDDEN_ALPHA = 0.004f
const val CLOCK_PRERENDER_DELAY_MS = 2000L
const val DOCK_LABEL_HIDE_ANIM_MS = 150
const val DOCK_LABEL_HIDE_SCALE = 0.85f
val DOCK_DOT_EDGE_MIN = 8.dp
const val DOCK_UTILITY_ALPHA_SCALE = 0.75f
const val DOCK_UTILITY_FOCUS_ALPHA_SCALE = 0.88f
const val ICON_GLASS_TOP_ALPHA = 0.55f
const val ICON_GLASS_BOTTOM_ALPHA = 0.32f
const val ICON_GLASS_FOCUS_TOP_ALPHA = 0.85f
const val ICON_GLASS_FOCUS_BOTTOM_ALPHA = 0.65f
const val ICON_GLASS_HIGHLIGHT_ALPHA = 0.55f
const val ICON_GLASS_EDGE_ALPHA = 0.32f
const val ICON_GLASS_EDGE_PX = 1.2f
const val DOCK_PILL_SCALE = 1.0f
val DOCK_PILL_MIN_MARGIN = 4.dp
fun dockPillCap(): Float = (DOCK_HEIGHT - DOCK_PILL_MIN_MARGIN * 2) / DOCK_CELL_HEIGHT
val GEAR_DY = 1.3.dp
val POWER_DY = 0.dp
val CORNER_TOAST_LEFT = 32.dp
val CORNER_TOAST_TOP = 18.dp
const val POWER_GLYPH_SCALE = 1.1f

// Photo themes
const val PHOTO_ROTATE_MINUTES = 30
const val PHOTO_FORCE_SWAP_SECONDS = 0
const val PHOTO_PRELOAD_LEAD_SECONDS = 60
const val PHOTO_DIM_DARKER = 0.58f
const val PHOTO_DIM_DARKEST = 0.42f
const val PHOTO_SCRIM_STRENGTH = 1f
const val PHOTO_GLASS_DARKEN = 0.15f
const val PHOTO_GLASS_PEAK_DP = 3.5f
const val PHOTO_PILL_BEZEL_DP = 8f
const val PHOTO_PILL_PEAK_DP = 2f
const val CLOCK_LENS_PEAK_DP = 2f
const val CLOCK_LENS_BEZEL_DP = 6f
const val PHOTO_TEXT_HALO_ALPHA = 0.9f
const val PHOTO_TEXT_HALO_BLUR_PX = 12f
const val PHOTO_TEXT_HALO_DY_PX = 2f
const val PHOTO_DATE_ALPHA_DAY = 0.70f
const val PHOTO_DATE_ALPHA_NIGHT = 0.60f

// Sheet motion & glass style
enum class SheetOpenAnim { INSTANT, REVEAL }
enum class SheetStyle { CURRENT, CLEAR_GLASS, CLEAR_GLASS_DARK }
val SHEET_OPEN_ANIM = SheetOpenAnim.REVEAL
val SHEET_STYLE = SheetStyle.CLEAR_GLASS_DARK
const val SHEET_OPEN_MS = 260
const val SHEET_CLOSE_MS = 180
const val SHEET_REVEAL_START_SCALE = 0.92f
const val SHEET_REVEAL_RIM_DP = 1.5f
const val SHEET_REVEAL_RIM_ALPHA = 0.45f
const val SHEET_PHOTO_DARKEN_CLEAR = 0.30f
const val SHEET_PHOTO_DARKEN_DARK = 0.56f
const val SHEET_COLOUR_BACKING_CLEAR = 0.45f
const val SHEET_COLOUR_BACKING_DARK = 0.66f
val SHEET_GLASS_FILL = floatArrayOf(0.10f, 0.03f, 0.055f)
const val SHEET_LENS = true
const val SHEET_LENS_BEZEL_DP = 18f
const val SHEET_LENS_PEAK_DP = 4f
const val SHEET_HL_DAMPING = 0.85f
const val SHEET_HL_STIFFNESS = 1200f
const val SHEET_PRECOMPOSE = true
const val SHEET_PRECOMPOSE_QUIET_MS = 350L
const val SHEET_PRECOMPOSE_KEEP_MS = 4000L
const val SHEET_RIM_CACHE = 8
const val SHEET_RIM_SETTLE_MS = 120L
const val SHEET_SNAP_SETTLE_MS = 500L
const val SHEET_CLOSE_WITH_PICTURE = true
const val LATENCY_LOG = false
val SHEET_TITLE_SP = 20.sp
val SHEET_SECTION_SP = 12.sp

// Setup sheet
val SETUP_LEFT = 120.dp
val SETUP_TOP = 60.dp
val SETUP_WIDTH = 720.dp
val SETUP_HEIGHT = 420.dp
val SETUP_CORNER = 36.dp
const val SETUP_SERVER_PORT = 8472
const val SETUP_MAX_BODY_BYTES = 2 * 1024 * 1024
const val CUSTOM_ICON_MAX_PX = 256

// All Apps breakout sheet
val APPS_LEFT = 120.dp
val APPS_TOP = 40.dp
val APPS_WIDTH = 720.dp
val APPS_HEIGHT = 460.dp
val APPS_CORNER = 36.dp
val APPS_LIST_PAD = 28.dp
val APPS_ROW_CORNER = 18.dp
val APPS_ROW_HEIGHT = 54.dp
val APPS_SCROLL_MARGIN = 24.dp

// Post-setup welcome tips sheet
val TIPS_LEFT = 170.dp
val TIPS_TOP = 90.dp
val TIPS_WIDTH = 620.dp
val TIPS_HEIGHT = 360.dp
val TIPS_CORNER = 36.dp
