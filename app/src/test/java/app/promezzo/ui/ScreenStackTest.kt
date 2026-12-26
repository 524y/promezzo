package app.promezzo.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScreenStackTest {

    private fun ScreenStack.screens() = entries.map { it.screen }

    @Test
    fun pop_returnsToThePreviousScreen() {
        val stack = ScreenStack().push(Screen.Composer("bach")).push(Screen.Work("w")).push(Screen.Album("a", 3))
        assertEquals(Screen.Album("a", 3), stack.top?.screen)
        assertEquals(Screen.Work("w"), stack.pop().top?.screen)
        assertNull(stack.pop().pop().pop().top)
        assertNull(ScreenStack().pop().top)
    }

    @Test
    fun push_keepsOnlyOneOfTheSameScreen() {
        val stack = ScreenStack().push(Screen.Album("a")).push(Screen.Queue).push(Screen.Album("a", 3))
        assertEquals(listOf(Screen.Queue, Screen.Album("a", 3)), stack.screens())
        assertEquals(listOf(Screen.Album("a", 3), Screen.Queue), stack.push(Screen.Queue).screens())
    }

    @Test
    fun push_givesNewIdEvenForTheSameScreen() {
        // ID が同じだと前のスクロール位置が残り、同じアルバムの別の曲に移動しない
        val first = ScreenStack().push(Screen.Album("a", 1))
        val second = first.push(Screen.Album("a", 1))
        assertEquals(1, second.entries.size)
        assertNotEquals(first.top?.id, second.top?.id)
    }

    @Test
    fun retain_removesScreensWithoutContents() {
        val stack = ScreenStack().push(Screen.Composer("bach")).push(Screen.Album("gone")).push(Screen.Queue)
        assertEquals(listOf(Screen.Composer("bach"), Screen.Queue), stack.retain { it != Screen.Album("gone") }.screens())
    }

    @Test
    fun strings_restoreTheSameStack() {
        val stack = ScreenStack()
            .push(Screen.Composer("bach"))
            .push(Screen.Work("bach|12|Music/A/#0"))
            .push(Screen.Performance("bach|12|Music/A/#0", "12|Music/A/#0"))
            .push(Screen.Album("12|Music/A/"))
            .push(Screen.Album("13|Music/B/", 42))
            .push(Screen.Search)
            .push(Screen.Queue)
        assertEquals(stack, ScreenStack.fromStrings(stack.toStrings()))
        assertEquals(ScreenStack(), ScreenStack.fromStrings(ScreenStack().toStrings()))
    }
}
