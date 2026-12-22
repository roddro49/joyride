package inc.`fun`.joyride

/** A lost binding is recoverable, but revocation retires consent for this session. */
internal class ControlRecovery {
    enum class State { DISABLED, CONNECTED, RECONNECTING, REVOKED }
    var state = State.DISABLED
        private set

    fun start(authorized: Boolean) {
        state = if (authorized) State.RECONNECTING else State.DISABLED
    }

    fun update(enabled: Boolean, connected: Boolean): State {
        state = when {
            state == State.DISABLED || state == State.REVOKED -> state
            !enabled -> State.REVOKED
            connected -> State.CONNECTED
            else -> State.RECONNECTING
        }
        return state
    }
}
