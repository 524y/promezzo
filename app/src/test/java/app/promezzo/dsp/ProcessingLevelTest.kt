package app.promezzo.dsp

import app.promezzo.playback.DspSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProcessingLevelTest {

    @Test
    fun levels_mapToPresetsInOrder() {
        assertEquals(0..4, ProcessingLevel.all)
        assertEquals(listOf("オフ", "自宅", "カフェ", "歩行", "電車"), ProcessingLevel.all.map { ProcessingLevel.label(it) })
        assertEquals(1, ProcessingLevel.of(true, Preset.HOME))
        assertEquals(3, ProcessingLevel.of(true, Preset.WALK))
        assertEquals(0, ProcessingLevel.of(false, Preset.TRAIN))
    }

    @Test
    fun midPreset_liesBetweenHomeAndWalk() {
        val mid = Preset.MID.params
        assertTrue(mid.targetLufs > Preset.HOME.params.targetLufs && mid.targetLufs < Preset.WALK.params.targetLufs)
        assertTrue(mid.maxBoostDb > Preset.HOME.params.maxBoostDb && mid.maxBoostDb < Preset.WALK.params.maxBoostDb)
    }

    @Test
    fun withLevel_offKeepsPreset_andReturnsToIt() {
        val walk = DspSettings(preset = Preset.WALK, enabled = true)
        val off = walk.withLevel(0)
        assertFalse(off.enabled)
        assertEquals(Preset.WALK, off.preset)
        assertEquals(0, off.level)
        assertEquals(Preset.TRAIN, off.withLevel(4).preset)
        assertTrue(off.withLevel(4).enabled)
    }

    @Test
    fun next_cyclesThroughOff() {
        assertEquals(listOf(1, 2, 3, 4, 0), (0..4).map { ProcessingLevel.next(it) })
    }
}
