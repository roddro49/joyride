package inc.`fun`.joyride

/** A bounded retry budget for transient failures in an owner-started voice session. */
internal class VoiceRetry {
    private var attempts = 0
    fun nextDelay(): Long? {
        if (attempts >= 5) return null
        return (1_000L shl attempts++)
    }
    fun reset() { attempts = 0 }
}
