package app.promezzo.analysis

import org.junit.Assert.assertEquals
import org.junit.Test

class WorkMembersTest {

    private fun ofQueue(byWork: Map<String, List<String>>, vararg queue: Pair<String?, String>) =
        WorkMembers.ofQueue(byWork, queue.map { it.first }, queue.map { it.second }) { it }

    @Test
    fun includesTracksNotInQueue() {
        val byWork = mapOf("a#0" to listOf("1", "2", "3"), "a#1" to listOf("4", "5"))
        assertEquals(mapOf("a#0" to listOf("1", "2", "3")), ofQueue(byWork, "a#0" to "2"))
    }

    @Test
    fun includesTrackAddedToSameWork() {
        val byWork = mapOf("a#0" to listOf("1", "2", "9"))
        assertEquals(byWork, ofQueue(byWork, "a#0" to "1", "a#0" to "2"))
    }

    /** アルバムの先頭に作品が増えて、キューの ID が別の作品を指すようになった。 */
    @Test
    fun idNowPointsToOtherWork_isExcluded() {
        val byWork = mapOf("a#0" to listOf("8", "9"), "a#1" to listOf("1", "2"), "a#2" to listOf("3", "4"))
        assertEquals(emptyMap<String, List<String>>(), ofQueue(byWork, "a#0" to "1", "a#0" to "2", "a#1" to "3"))
    }

    @Test
    fun tracksWithoutWorkAndUnknownWorks_areExcluded() {
        val byWork = mapOf("a#0" to listOf("1"))
        assertEquals(byWork, ofQueue(byWork, null to "5", "b#0" to "6", "a#0" to "1"))
    }
}
