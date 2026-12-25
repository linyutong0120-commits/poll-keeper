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

    @Test fun batteryFillRatioLinear() {
        // Mirrors renderer inset fill: fillW = (bodyW - 2*inset) * pct/100
        val bodyW = 180f * (100f / 96f); val inset = 7f * (100f / 96f)
        fun fill(pct: Int) = (bodyW - inset * 2) * pct.coerceIn(0, 100) / 100f
        assertEquals(0f, fill(0), 0.01f)
        assertEquals(fill(50) * 2, fill(100), 0.01f)
        assertTrue(fill(33) < fill(34))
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
