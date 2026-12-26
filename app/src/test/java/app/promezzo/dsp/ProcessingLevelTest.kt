package app.promezzo.dsp

import app.promezzo.playback.DspSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProcessingLevelTest {

    @Test
    fun levels_mapToPresetsInOrder() {
        assertEquals(listOf("OFF", "Low", "High"), ProcessingLevel.all.map { ProcessingLevel.label(it) })
        assertEquals(1, ProcessingLevel.of(true, Preset.LOW))
        assertEquals(2, ProcessingLevel.of(true, Preset.HIGH))
        assertEquals(0, ProcessingLevel.of(false, Preset.HIGH))
    }

    @Test
    fun next_cyclesThroughAllLevels() {
        assertEquals(listOf(1, 2, 0), ProcessingLevel.all.map { ProcessingLevel.next(it) })
    }

    @Test
    fun fromStoredName_mapsFormerPresets() {
        for (preset in Preset.entries) assertEquals(preset, Preset.fromStoredName(preset.name))
        for (name in listOf("HOME", "MID", "WALK", null)) assertEquals(Preset.LOW, Preset.fromStoredName(name))
        assertEquals(Preset.HIGH, Preset.fromStoredName("TRAIN"))
    }

    @Test
    fun withLevel_offKeepsPreset_andReturnsToIt() {
        val off = DspSettings(preset = Preset.HIGH, enabled = true).withLevel(0)
        assertFalse(off.enabled)
        assertEquals(Preset.HIGH, off.preset)
        assertEquals(0, off.level)
        assertEquals(Preset.LOW, off.withLevel(1).preset)
        assertTrue(off.withLevel(1).enabled)
    }
}
