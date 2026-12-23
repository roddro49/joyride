package inc.`fun`.joyride

import org.junit.Assert.*
import org.junit.Test

class VoiceRetryTest {
    @Test fun boundedExponentialRetry() {
        val retry = VoiceRetry()
        assertEquals(listOf(1000L,2000L,4000L,8000L,16000L), (1..5).map { retry.nextDelay() })
        assertNull(retry.nextDelay())
        assertNull(retry.nextDelay())
    }
    @Test fun successfulConnectionResetsBudget() {
        val retry = VoiceRetry()
        retry.nextDelay()
        retry.nextDelay()
        retry.reset()
        assertEquals(1000L, retry.nextDelay())
    }
}
