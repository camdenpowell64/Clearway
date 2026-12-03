package com.clearway.tv

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

class StagePalette(
    val bgTop: Color,
    val bgBottom: Color,
    val washAlpha: Float,
    val vignetteAlpha: Float,
    val t1: Color,
    val t2: Color,
    val dockGlass: Float,
    val bouncerAlpha: Float,
    val accent: Color,
)

class ThemePalette(
    val base: Color,
    val day: StagePalette,
    val darker: StagePalette,
    val darkest: StagePalette,
    val textPrimary: Color,
    val armed: Color,
    val armedGlyph: Color,
    val amberDay: Color,
    val amberEarly: Color,
    val amberDeep: Color,
)

class Colorway(val name: String, val hue: Float, val chroma: Float = 1f) {
    val id: String = name.lowercase().filter { it.isLetterOrDigit() }
}

fun colorwayById(id: String?): Colorway = COLORWAYS.firstOrNull { it.id == id } ?: COLORWAYS[0]

const val FOREST_HUE = 160.9f

val COLORWAYS = listOf(
    Colorway("Slate", 250f, 0.3f),
    Colorway("Graphite", 250f, 0.06f),
    Colorway("Forest", FOREST_HUE),
    Colorway("Teal", 192f),
    Colorway("Ocean", 232f),
    Colorway("Midnight blue", 262f),
    Colorway("Violet", 292f),
    Colorway("Plum", 332f, 0.9f),
    Colorway("Rose", 8f, 0.9f),
    Colorway("Ember", 42f),
    Colorway("Amber", 72f),
    Colorway("Olive", 115f, 0.85f),
)

fun paletteFor(c: Colorway): ThemePalette = paletteFor(c.hue, c.chroma)

fun paletteFor(seed: Color): ThemePalette {
    val (_, c, h) = Oklch.fromArgb(seed.toArgb())
    return paletteFor(h.toFloat(), (c / Oklch.fromArgb(0xFF52B788.toInt()).second).toFloat())
}

fun paletteFor(hue: Float, chromaScale: Float = 1f, accentDL: Float = 0f): ThemePalette {
    val dh = hue.toDouble() - FOREST_HUE
    fun d(argb: Long): Color = Color(Oklch.shift(argb.toInt(), dh, chromaScale.toDouble()))
    fun a(argb: Long): Color {
        val s = Oklch.shift(argb.toInt(), dh, chromaScale.toDouble())
        return if (accentDL == 0f) Color(s) else Color(Oklch.withL(s, Oklch.fromArgb(s).first + accentDL))
    }
    fun stage(top: Long, bot: Long, wash: Float, vig: Float, t1: Color, t2a: Float, glass: Float, bounce: Float, acc: Long) =
        StagePalette(d(top), d(bot), wash, vig, t1, t1.copy(alpha = t2a), glass, bounce, a(acc))
    return ThemePalette(
        base = d(0xFF14382A),
        day = stage(0xFF1B4A37, 0xFF0C261C, BG_WASH_ALPHA, VIGNETTE_ALPHA, TEXT_PRIMARY, 0.41f, 1f, BOUNCER_ALPHA, 0xFF52B788),
        darker = stage(0xFF0B2417, 0xFF040E09, NIGHT_DARKER_WASH_ALPHA, NIGHT_DARKER_VIGNETTE_ALPHA, NIGHT_DARKER_T1, 0.38f, NIGHT_DARKER_DOCK_GLASS, NIGHT_DARKER_BOUNCER_ALPHA, 0xFF46916E),
        darkest = stage(0xFF081A10, 0xFF030B06, NIGHT_DARKEST_WASH_ALPHA, NIGHT_DARKEST_VIGNETTE_ALPHA, NIGHT_DARKEST_T1, 0.34f, NIGHT_DARKEST_DOCK_GLASS, NIGHT_DARKEST_BOUNCER_ALPHA, 0xFF387056),
        textPrimary = TEXT_PRIMARY, armed = armedFor(hue.toDouble()), armedGlyph = ARMED_GLYPH,
        amberDay = ALERT_AMBER_DAY, amberEarly = ALERT_AMBER_EARLY, amberDeep = ALERT_AMBER_DEEP,
    )
}

fun armedFor(hue: Double): Color {
    val (l, c, h) = Oklch.fromArgb(ARMED.toArgb())
    var d = Math.abs(hue - h) % 360; if (d > 180) d = 360 - d
    return if (d < ARMED_CLASH_DEG) Color(Oklch.withL(ARMED.toArgb(), l - ARMED_CLASH_L_DROP)) else ARMED
}

object Oklch {
    private fun toLin(c: Int): Double { val v = c / 255.0; return if (v <= 0.04045) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4) }
    private fun fromLin(v: Double): Double = if (v <= 0.0031308) 12.92 * v else 1.055 * v.pow(1 / 2.4) - 0.055

    fun fromArgb(argb: Int): Triple<Double, Double, Double> {
        val r = toLin((argb shr 16) and 255); val g = toLin((argb shr 8) and 255); val b = toLin(argb and 255)
        val l = cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b)
        val m = cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b)
        val s = cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b)
        val bigL = 0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s
        val a = 1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s
        val bb = 0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s
        return Triple(bigL, hypot(a, bb), Math.toDegrees(atan2(bb, a)).let { if (it < 0) it + 360 else it })
    }

    private fun lin(bigL: Double, c: Double, hDeg: Double): DoubleArray {
        val a = c * cos(Math.toRadians(hDeg)); val b = c * sin(Math.toRadians(hDeg))
        val l = (bigL + 0.3963377774 * a + 0.2158037573 * b).let { it * it * it }
        val m = (bigL - 0.1055613458 * a - 0.0638541728 * b).let { it * it * it }
        val s = (bigL - 0.0894841775 * a - 1.2914855480 * b).let { it * it * it }
        return doubleArrayOf(
            4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s,
            -1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s,
            -0.0041960863 * l - 0.7034186147 * m + 1.7076147010 * s,
        )
    }

    private fun inGamut(v: DoubleArray) = v.all { it > -0.0005 && it < 1.0005 }

    fun withL(argb: Int, l: Double): Int {
        val (_, c0, h) = fromArgb(argb)
        var c = c0
        if (!inGamut(lin(l, c, h))) {
            var lo = 0.0; var hi = c
            repeat(24) { val mid = (lo + hi) / 2; if (inGamut(lin(l, mid, h))) lo = mid else hi = mid }
            c = lo
        }
        val v = lin(l, c, h)
        fun ch(x: Double) = (fromLin(x.coerceIn(0.0, 1.0)) * 255).roundToInt().coerceIn(0, 255)
        return (0xFF shl 24) or (ch(v[0]) shl 16) or (ch(v[1]) shl 8) or ch(v[2])
    }

    fun shift(argb: Int, dh: Double, cs: Double): Int {
        val (bigL, c0, h) = fromArgb(argb)
        val h2 = h + dh
        var c = c0 * cs
        var v = lin(bigL, c, h2)
        if (!inGamut(v)) {
            var lo = 0.0; var hi = c
            repeat(24) { val mid = (lo + hi) / 2; if (inGamut(lin(bigL, mid, h2))) lo = mid else hi = mid }
            c = lo; v = lin(bigL, c, h2)
        }
        fun ch(x: Double) = (fromLin(x.coerceIn(0.0, 1.0)) * 255).roundToInt().coerceIn(0, 255)
        return (0xFF shl 24) or (ch(v[0]) shl 16) or (ch(v[1]) shl 8) or ch(v[2])
    }
}
