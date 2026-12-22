package inc.`fun`.joyride

import inc.`fun`.joyride.ControlRecovery.State.*
import org.junit.Assert.assertEquals
import org.junit.Test

class ControlRecoveryTest {
    @Test fun transientDisconnectRecoversWithoutNewConsent() {
        val recovery = ControlRecovery()
        recovery.start(true)
        assertEquals(CONNECTED,recovery.update(true,true))
        assertEquals(RECONNECTING,recovery.update(true,false))
        assertEquals(CONNECTED,recovery.update(true,true))
    }

    @Test fun revokedPermissionDoesNotAutomaticallyResume() {
        val recovery = ControlRecovery()
        recovery.start(true)
        assertEquals(CONNECTED,recovery.update(true,true))
        assertEquals(REVOKED,recovery.update(false,false))
        assertEquals(REVOKED,recovery.update(true,true))
        recovery.start(true)
        assertEquals(CONNECTED,recovery.update(true,true))
    }

    @Test fun voiceOnlySessionDoesNotAcquireControl() {
        val recovery = ControlRecovery()
        recovery.start(false)
        assertEquals(DISABLED,recovery.update(true,true))
    }
}
