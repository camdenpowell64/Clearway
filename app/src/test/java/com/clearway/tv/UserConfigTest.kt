package com.clearway.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UserConfigTest {
    @Test fun jsonRoundTripPreservesAllFields() {
        val original = UserConfigData(
            version = 1,
            setupCompleted = true,
            showAllApps = false,
            ownerName = "Alex",
            birthdayMonthDay = "04-15",
            birthYear = 1995,
            weather = WeatherConfig(lat = 47.6062, lon = -122.3321, label = "Seattle, WA", useCelsius = true, nwsAlertsEnabled = false),
            clock = ClockConfig(use24Hour = true, showAmPm = false),
            calendars = listOf(
                CalendarFeedConfig("c1", "Work", "https://example.com/work.ics", filterFree = true, secondaryColor = false),
                CalendarFeedConfig("c2", "Personal", "https://example.com/personal.ics", filterFree = false, secondaryColor = true),
            ),
            tiles = listOf(
                DockTileConfig("t1", "Console", "hdmi", hdmiPort = 1, hdmiInputId = "hw/1", iconKey = "controller", iconScale = 1.1f, iconOffsetY = -1.5f),
                DockTileConfig("t2", "YouTube", "app", appPackage = "com.google.android.youtube.tv", iconKey = "app_icon", appIconGlass = false),
            ),
            appOrder = listOf("com.google.android.youtube.tv", "com.netflix.ninja"),
            hiddenApps = listOf("com.android.tv.settings"),
        )
        val json = UserConfigCodec.toJson(original).toString()
        val parsed = UserConfigCodec.fromJson(json)
        assertNotNull(parsed)
        assertEquals(original, parsed)
    }

    @Test fun validationDropsNonHttpsCalendarsAndBadCoords() {
        val raw = """
            {
              "ownerName": "  Sam  ",
              "birthdayMonthDay": "13-99",
              "weather": { "lat": 200.0, "lon": 10.0 },
              "calendars": [
                { "id": "a", "name": "Bad", "url": "http://insecure.example/cal.ics" },
                { "id": "b", "name": "Good", "url": "https://secure.example/cal.ics" }
              ],
              "tiles": [
                { "id": "x", "label": "MissingPkg", "kind": "app" },
                { "id": "y", "label": "HDMI 1", "kind": "hdmi", "hdmiPort": 1, "iconScale": 9.0 }
              ]
            }
        """.trimIndent()
        val parsed = UserConfigCodec.fromJson(raw)!!
        assertEquals("Sam", parsed.ownerName)
        assertNull(parsed.birthdayMonthDay)
        assertNull(parsed.weather.lat)
        assertNull(parsed.weather.lon)
        assertEquals(1, parsed.calendars.size)
        assertEquals("Good", parsed.calendars[0].name)
        assertEquals(1, parsed.tiles.size)
        assertEquals(1.8f, parsed.tiles[0].iconScale, 0.001f)
    }

    @Test fun dockWidthFitsInsideDesignSpaceForAllTileCounts() {
        assertEquals(655f, dockWidthFor(3, 2).value, 0.01f)
        for (u in 2..3) {
            for (n in 1..MAX_DOCK_TILES) {
                val w = dockWidthFor(n, u).value
                assertTrue("dock width $w for $n tiles ($u util) exceeds safe 900dp", w <= 900f)
                assertTrue("dock width $w too small", w >= 350f)
            }
        }
    }

    @Test fun sanitizeIconNameBlocksTraversal() {
        assertEquals("my_logo.png", TileIcons.sanitizeName("../../My Logo!.webp"))
        assertEquals("icon.png", TileIcons.sanitizeName("..."))
    }
}
