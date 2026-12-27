package dev.alder

import org.junit.Assert.assertEquals
import org.junit.Test

class VolumeUiTest {
    @Test
    fun mapsVolumeLevelsToFourTiers() {
        assertEquals(VolumeUi.VolumeTier.MUTED, VolumeUi.tier(0, false))
        assertEquals(VolumeUi.VolumeTier.MUTED, VolumeUi.tier(80, true))
        assertEquals(VolumeUi.VolumeTier.LOW, VolumeUi.tier(1, false))
        assertEquals(VolumeUi.VolumeTier.LOW, VolumeUi.tier(33, false))
        assertEquals(VolumeUi.VolumeTier.MEDIUM, VolumeUi.tier(34, false))
        assertEquals(VolumeUi.VolumeTier.MEDIUM, VolumeUi.tier(66, false))
        assertEquals(VolumeUi.VolumeTier.HIGH, VolumeUi.tier(67, false))
        assertEquals(VolumeUi.VolumeTier.HIGH, VolumeUi.tier(100, false))
    }

    @Test
    fun computesPercentAndFormatsLabels() {
        assertEquals(0, VolumeUi.percentFromStream(0, 15))
        assertEquals(0, VolumeUi.percentFromStream(5, 0))
        assertEquals(53, VolumeUi.percentFromStream(8, 15))
        assertEquals(100, VolumeUi.percentFromStream(20, 15))
        assertEquals("Muted", VolumeUi.formatLabel(0, false))
        assertEquals("Muted", VolumeUi.formatLabel(50, true))
        assertEquals("75%", VolumeUi.formatLabel(75, false))
        assertEquals("100%", VolumeUi.formatLabel(150, false))
    }
}
