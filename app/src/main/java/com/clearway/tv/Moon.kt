package com.clearway.tv

import java.time.LocalDate
import java.time.ZoneId

data class MoonPhase(val index: Int, val name: String, val iconRes: Int)

object Moon {
    private const val SYNODIC_DAYS = 29.530588853
    private const val REF_NEW_MOON_MS = 947182440000L

    private val NAMES = listOf(
        "New moon", "Waxing crescent", "First quarter", "Waxing gibbous",
        "Full moon", "Waning gibbous", "Last quarter", "Waning crescent",
    )
    private val ICONS = listOf(
        R.drawable.ic_moon_0, R.drawable.ic_moon_1, R.drawable.ic_moon_2, R.drawable.ic_moon_3,
        R.drawable.ic_moon_4, R.drawable.ic_moon_5, R.drawable.ic_moon_6, R.drawable.ic_moon_7,
    )

    fun phaseAt(epochMs: Long): MoonPhase {
        val age = ((epochMs - REF_NEW_MOON_MS) / 86_400_000.0).mod(SYNODIC_DAYS)
        val i = ((age / SYNODIC_DAYS * 8) + 0.5).toInt() % 8
        return MoonPhase(i, NAMES[i], ICONS[i])
    }

    fun tonight(date: LocalDate = LocalDate.now()): MoonPhase =
        phaseAt(date.atTime(21, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli())
}
