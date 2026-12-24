package app.promezzo.dsp

import org.junit.Assert.assertEquals
import org.junit.Test

class ZoomWindowTest {

    @Test
    fun playhead_isFixedExceptNearTheEnds() {
        assertEquals(ZoomWindow(280_000, 340_000), ZoomWindow.aroundPlayhead(300_000, 600_000))
        assertEquals(ZoomWindow(0, 60_000), ZoomWindow.aroundPlayhead(5_000, 600_000))
        assertEquals(ZoomWindow(540_000, 600_000), ZoomWindow.aroundPlayhead(590_000, 600_000))
    }

    @Test
    fun tappedPosition_isCentered() {
        assertEquals(ZoomWindow(270_000, 330_000), ZoomWindow.centeredAt(300_000, 600_000))
        assertEquals(ZoomWindow(0, 60_000), ZoomWindow.centeredAt(0, 600_000))
    }

    @Test
    fun shortTrack_showsTheWholeTrack() {
        assertEquals(ZoomWindow(0, 45_000), ZoomWindow.aroundPlayhead(30_000, 45_000))
        assertEquals(ZoomWindow(0, 0), ZoomWindow.aroundPlayhead(0, 0))
    }
}
