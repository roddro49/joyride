package inc.`fun`.joyride

import inc.`fun`.joyride.skydive.SingleCompletion
import org.junit.Assert.*
import org.junit.Test

class GestureCompletionTest {
    @Test fun lateSuccessAfterTimeoutIsIgnored() {
        val replies = mutableListOf<Boolean>()
        val result = SingleCompletion { replies.add(it) }
        assertTrue(result.finish(false))
        assertFalse(result.finish(true))
        assertEquals(listOf(false), replies)
    }

    @Test fun timeoutAfterSuccessCannotReplyAgain() {
        val replies = mutableListOf<Boolean>()
        val result = SingleCompletion { replies.add(it) }
        assertTrue(result.finish(true))
        assertFalse(result.finish(false))
        assertEquals(listOf(true), replies)
    }

    @Test fun cancellationAndLateCancellationOnlyReplyOnce() {
        val replies = mutableListOf<Boolean>()
        val result = SingleCompletion { replies.add(it) }
        assertTrue(result.finish(false))
        assertFalse(result.finish(false))
        assertEquals(listOf(false), replies)
    }
}
