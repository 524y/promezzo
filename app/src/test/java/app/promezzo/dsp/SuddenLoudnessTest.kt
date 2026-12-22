package app.promezzo.dsp

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.pow

class SuddenLoudnessTest {

    private fun energy(lufs: Double) = 10.0.pow((lufs + 0.691) / 10).toFloat()

    /** 「長さ（ブロック）と音量（LUFS）」の並びからエネルギーの列を作る */
    private fun blocks(vararg parts: Pair<Int, Double>) =
        parts.flatMap { (n, lufs) -> List(n) { energy(lufs) } }.toFloatArray()

    @Test
    fun loudAfterQuiet_isFoundAtItsStart() {
        // 続く強音と、0.3 秒だけの強音
        assertEquals(listOf(100), SuddenLoudness.find(blocks(100 to -36.0, 100 to -14.0)))
        assertEquals(listOf(100), SuddenLoudness.find(blocks(100 to -36.0, 3 to -14.0, 100 to -36.0)))
    }

    @Test
    fun crescendo_isNotFound() {
        // 10 秒かけて -36 → -14 LUFS
        val energies = FloatArray(300) { energy(-36.0 + 22.0 * ((it - 100) / 100.0).coerceIn(0.0, 1.0)) }
        assertEquals(emptyList<Int>(), SuddenLoudness.find(energies))
    }

    @Test
    fun smallJump_andQuietJump_areNotFound() {
        assertEquals(emptyList<Int>(), SuddenLoudness.find(blocks(100 to -24.0, 100 to -16.0)))
        assertEquals(emptyList<Int>(), SuddenLoudness.find(blocks(100 to -50.0, 100 to -33.0)))
    }

    @Test
    fun repeatedAccents_areFoundOnceUntilQuietAgain() {
        val energies = blocks(
            100 to -36.0, 3 to -14.0, 10 to -36.0, 3 to -14.0, // 1 秒後の 2 回目は含めない
            50 to -36.0, 3 to -14.0, 50 to -36.0, // 5 秒の弱音の後は含める
        )
        assertEquals(listOf(100, 166), SuddenLoudness.find(energies))
    }

    @Test
    fun firstSoundOfTheTrack_isNotFound_butLoudAfterPauseIs() {
        assertEquals(emptyList<Int>(), SuddenLoudness.find(blocks(50 to -100.0, 100 to -14.0)))
        assertEquals(listOf(150), SuddenLoudness.find(blocks(100 to -30.0, 50 to -100.0, 100 to -14.0)))
    }

    @Test
    fun shortOrSilentInput_hasNone() {
        assertEquals(emptyList<Int>(), SuddenLoudness.find(FloatArray(0)))
        assertEquals(emptyList<Int>(), SuddenLoudness.find(FloatArray(200)))
    }
}
