package inc.`fun`.joyride

/** Persisted, owner-adjustable responsiveness profiles. Lower isn't always more accurate. */
internal enum class JarvisSpeed(val silenceMs: Int, val prefixMs: Int,
    val touchMs: Long, val gapMs: Long, val shortcutGapMs: Long) {
    SLOW(900, 400, 95, 180, 700),
    NORMAL(650, 300, 65, 100, 480),
    FAST(400, 220, 45, 50, 280),
    MAX(250, 160, 25, 25, 120);

    companion object {
        fun from(value: String?): JarvisSpeed =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: NORMAL
    }
}
