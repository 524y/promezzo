package app.promezzo.analysis

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PriorityGateTest {

    @Test
    fun lowRunsFreelyWithoutHigh() = runBlocking {
        val gate = PriorityGate()
        assertFalse(gate.awaitLowAllowed())
    }

    @Test
    fun lowPausesWhileHighActiveAndResumesAfter() = runBlocking {
        val gate = PriorityGate()
        val log = mutableListOf<String>()
        val release = CompletableDeferred<Unit>()
        // 後回しの解析：区切りごとに awaitLowAllowed を呼びながら進む
        val low = launch {
            for (i in 1..3) {
                gate.awaitLowAllowed()
                log += "low $i"
                yield()
            }
        }
        yield()
        assertEquals(listOf("low 1"), log)
        val high = launch(start = CoroutineStart.UNDISPATCHED) { gate.high { log += "high start"; release.await(); log += "high end" } }
        repeat(5) { yield() }
        // 優先の解析の間、後回しの解析は進まない
        assertEquals(listOf("low 1", "high start"), log)
        assertTrue(gate.isHighActive)
        release.complete(Unit)
        high.join()
        low.join()
        assertEquals(listOf("low 1", "high start", "high end", "low 2", "low 3"), log)
        assertFalse(gate.isHighActive)
    }

    @Test
    fun lowWaitsUntilAllHighFinish() = runBlocking {
        val gate = PriorityGate()
        val first = CompletableDeferred<Unit>()
        val second = CompletableDeferred<Unit>()
        val h1 = launch(start = CoroutineStart.UNDISPATCHED) { gate.high { first.await() } }
        val h2 = launch(start = CoroutineStart.UNDISPATCHED) { gate.high { second.await() } }
        yield()
        var lowRan = false
        val low = launch { gate.awaitLowAllowed(); lowRan = true }
        first.complete(Unit)
        h1.join()
        repeat(5) { yield() }
        assertFalse(lowRan)
        second.complete(Unit)
        h2.join()
        low.join()
        assertTrue(lowRan)
    }

    @Test
    fun highReleasesOnException() = runBlocking {
        val gate = PriorityGate()
        runCatching { gate.high { throw IllegalStateException() } }
        assertFalse(gate.isHighActive)
    }
}
