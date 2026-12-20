package app.promezzo.analysis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PartialResultsTest {

    @Test
    fun keepsLongerResultWhenAnalysisRestarts() {
        val p = PartialResults()
        assertTrue(p.update("bolero", FloatArray(5250)))
        // 解析が中断され、先頭からやり直した短い途中結果では置き換えない
        assertFalse(p.update("bolero", FloatArray(1950)))
        assertEquals(5250, p.get("bolero")!!.size)
        assertFalse(p.update("bolero", FloatArray(5250)))
        // やり直した解析が前回を超えたら更新する
        assertTrue(p.update("bolero", FloatArray(5550)))
        assertEquals(5550, p.get("bolero")!!.size)
    }

    @Test
    fun tracksAreIndependent() {
        val p = PartialResults()
        p.update("a", FloatArray(300))
        assertTrue(p.update("b", FloatArray(100)))
        assertEquals(300, p.get("a")!!.size)
        assertEquals(100, p.get("b")!!.size)
    }

    @Test
    fun removeClearsResult() {
        val p = PartialResults()
        p.update("a", FloatArray(300))
        p.remove("a")
        assertNull(p.get("a"))
        assertTrue(p.update("a", FloatArray(100)))
    }
}
