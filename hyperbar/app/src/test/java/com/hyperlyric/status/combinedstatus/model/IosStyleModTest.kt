package com.hyperlyric.status.combinedstatus.model

import org.junit.Assert.*
import org.junit.Test

// Mod tests: iOS style layout metrics, dual-SIM arrangement, battery fill ratio, colors.
class IosStyleModTest {
    @Test fun iosStyleSelectableAndClockNotHidden() {
        val c = CombinedStatusConfig(enabled = true, style = CombinedStyle.IOS26)
        assertEquals("ios26", c.style.id)
        assertFalse(c.showTime) // capsule clock logic must not hide left clock
        assertFalse(c.batteryInside)
    }

    @Test fun totalWidthGrowsWithDualSimAndNetwork() {
        val both = Ios26Metrics.totalWidth(SimMode.BOTH, 100, showNetwork = true)
        val none = Ios26Metrics.totalWidth(SimMode.NONE, 100, showNetwork = true)
        val noNet = Ios26Metrics.totalWidth(SimMode.BOTH, 100, showNetwork = false)
        assertTrue(both > none)
        assertTrue(both > noNet)
        assertTrue(both in 400f..700f)
    }

    @Test fun nativeBatterySolidPillColors() {
        // ios3: HyperOS native solid pill — charging green, low red, saver
        // yellow, otherwise foreground tint; digits contrast the pill.
        val d = StyleSettings.defaultsFor(CombinedStyle.IOS26)
        val white = 0xFFFFFFFF.toInt(); val black = 0xFF000000.toInt()
        assertEquals(d.chargingColor, StatusSnapshot(57, charging = true).batteryTint(d, white))
        assertEquals(d.lowColor, StatusSnapshot(10).batteryTint(d, white))
        assertEquals(d.saverColor, StatusSnapshot(57, saver = true).batteryTint(d, white))
        assertEquals(white, StatusSnapshot(57).batteryTint(d, white))
        assertEquals(black, StatusSnapshot(57).batteryTint(d, black))
    }

    @Test fun iosDefaultColors() {
        val d = StyleSettings.defaultsFor(CombinedStyle.IOS26)
        assertEquals(0xFF34C759.toInt(), d.chargingColor)
        assertEquals(0xFFFF3B30.toInt(), d.lowColor)
        assertEquals(13, d.heightDp)
    }

    @Test fun aspectScalesWithGap() {
        val tight = CombinedStatusConfig(style = CombinedStyle.IOS26)
            .edit(CombinedStyle.IOS26) { it.copy(iconGap = 50) }
        val wide = CombinedStatusConfig(style = CombinedStyle.IOS26)
            .edit(CombinedStyle.IOS26) { it.copy(iconGap = 150) }
        assertTrue(wide.aspect > tight.aspect)
    }
}
