package inc.`fun`.joyride.skydive

/** Main-thread-only gate for asynchronous Android callbacks and their timeout. */
internal class SingleCompletion(private val done: (Boolean) -> Unit) {
    private var finished = false

    fun finish(ok: Boolean): Boolean {
        if (finished) return false
        finished = true
        done(ok)
        return true
    }
}
