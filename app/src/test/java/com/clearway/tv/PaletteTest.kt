package com.clearway.tv

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class PaletteTest {
    private fun assertRgb(expected: Long, actual: Color, tol: Int = 0) {
        val e = expected.toInt()
        val a = actual.toArgb()
        for (shift in intArrayOf(16, 8, 0)) {
            val d = abs(((e shr shift) and 255) - ((a shr shift) and 255))
            assertTrue("expected %06X got %06X".format(e and 0xFFFFFF, a and 0xFFFFFF), d <= tol)
        }
    }

    @Test fun defaultColorwayIsNeutralSlate() {
        assertEquals("slate", COLORWAYS.first().id)
    }

    @Test fun forestReproducesReferenceValues() {
        val p = paletteFor(COLORWAYS.first { it.id == "forest" })
        assertRgb(0xFF14382A, p.base)
        assertRgb(0xFF1B4A37, p.day.bgTop); assertRgb(0xFF0C261C, p.day.bgBottom); assertRgb(0xFF52B788, p.day.accent)
        assertRgb(0xFF0B2417, p.darker.bgTop); assertRgb(0xFF040E09, p.darker.bgBottom); assertRgb(0xFF46916E, p.darker.accent)
        assertRgb(0xFF081A10, p.darkest.bgTop); assertRgb(0xFF030B06, p.darkest.bgBottom); assertRgb(0xFF387056, p.darkest.accent)
        assertEquals(NIGHT_DARKER_T1.toArgb(), p.darker.t1.toArgb())
        assertEquals(NIGHT_DARKEST_T2.alpha, p.darkest.t2.alpha, 0.001f)
    }

    @Test fun forestSeedColorMatchesPreset() {
        assertRgb(0xFF1B4A37, paletteFor(Color(0xFF52B788)).day.bgTop)
    }

    @Test fun lightnessStructureHoldsForAllPresets() {
        val ref = paletteFor(COLORWAYS.first())
        fun l(c: Color) = Oklch.fromArgb(c.toArgb()).first
        assertTrue(COLORWAYS.size >= 10)
        for (cw in COLORWAYS) {
            val p = paletteFor(cw)
            for ((a, b) in listOf(
                p.day.bgTop to ref.day.bgTop, p.day.bgBottom to ref.day.bgBottom, p.day.accent to ref.day.accent,
                p.darker.bgTop to ref.darker.bgTop, p.darker.bgBottom to ref.darker.bgBottom, p.darker.accent to ref.darker.accent,
                p.darkest.bgTop to ref.darkest.bgTop, p.darkest.bgBottom to ref.darkest.bgBottom, p.darkest.accent to ref.darkest.accent,
            )) assertTrue("${cw.name}: L ${l(a)} vs ${l(b)}", abs(l(a) - l(b)) < 0.012)
        }
    }

    @Test fun armedRedStaysDistinctForRoseAndEmber() {
        assertEquals(ARMED.toArgb(), paletteFor(COLORWAYS.first { it.id == "forest" }).armed.toArgb())
        for (n in listOf("Rose", "Ember")) {
            val cw = COLORWAYS.first { it.name == n }
            assertTrue(Oklch.fromArgb(paletteFor(cw).armed.toArgb()).first < Oklch.fromArgb(ARMED.toArgb()).first - 0.05)
        }
    }

    @Test fun accentLightnessRaiseAffectsAccentOnly() {
        assertRgb(0xEBBC9A, paletteFor(56.9f, 0.6f, 0.12f).day.accent, tol = 2)
        assertRgb(paletteFor(56.9f, 0.6f).day.accent.toArgb().toLong() and 0xFFFFFF, paletteFor(56.9f, 0.6f, 0f).day.accent)
        assertRgb(paletteFor(56.9f, 0.6f).day.bgTop.toArgb().toLong() and 0xFFFFFF, paletteFor(56.9f, 0.6f, 0.2f).day.bgTop)
    }
}
