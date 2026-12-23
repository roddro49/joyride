package inc.`fun`.joyride

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.view.accessibility.AccessibilityNodeInfo
import inc.`fun`.joyride.skydive.SkydiveWindows
import inc.`fun`.joyride.skydive.SkydiveEditor

/** User-authored five-step routines. All execution happens on Android's main thread. */
internal class JarvisShortcuts(private val context: Context) {
    private val prefs = context.getSharedPreferences("jarvis_shortcuts", Context.MODE_PRIVATE)
    private val main = Handler(Looper.getMainLooper())
    fun list(): List<String> = prefs.all.keys.sorted().take(20)
    fun steps(name: String): String? = prefs.getString(name.trim().lowercase(), null)
    fun save(name: String, script: String): String {
        val key = name.trim().lowercase()
        if (key.length !in 1..36 || !key.matches(Regex("[\\p{L}\\p{N} _-]+"))) return "Name must use 1–36 letters/numbers."
        val commands = script.split(';').map { it.trim() }.filter { it.isNotEmpty() }
        if (commands.size !in 1..5) return "Enter 1–5 steps, separated by semicolons."
        if (commands.any { !valid(it) }) return "Use home, back, open:package, tap:exact label, scroll:forward/backward, wait:milliseconds."
        if (key !in prefs.all && prefs.all.size >= 20) return "Maximum 20 shortcuts."
        prefs.edit().putString(key, commands.joinToString(";")).apply()
        return "Saved: $key (${commands.size} steps)"
    }
    private fun valid(command: String): Boolean = when {
        command == "home" || command == "back" -> true
        command.startsWith("open:") -> command.substringAfter(":").matches(Regex("[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z0-9_]+)+"))
        command.startsWith("tap:") -> command.substringAfter(":").trim().length in 1..80
        command == "scroll:forward" || command == "scroll:backward" -> true
        command.startsWith("wait:") -> command.substringAfter(":").toLongOrNull()?.let { it in 100..1500 } == true
        else -> false
    }
    private fun accessible(): SkydiveWindows? {
        val pm = context.getSystemService(PowerManager::class.java)
        val km = context.getSystemService(KeyguardManager::class.java)
        if (pm?.isInteractive != true || km?.isKeyguardLocked != false) return null
        return SkydiveWindows.instance
    }
    private fun focused(ax: SkydiveWindows): AccessibilityNodeInfo? {
        val target = ax.target() ?: return null
        return ax.windows.firstOrNull { it.id == target.id && it.isFocused }?.root
    }
    private fun safe(node: AccessibilityNodeInfo): Boolean =
        !node.isPassword && !SkydiveEditor.sensitive(node.inputType)

    private fun action(ax: SkydiveWindows, cmd: String): Boolean {
        if (cmd == "home" || cmd == "back") return ax.performGlobalAction(
            if (cmd == "home") AccessibilityService.GLOBAL_ACTION_HOME else AccessibilityService.GLOBAL_ACTION_BACK)
        if (cmd.startsWith("open:")) {
            val pkg = cmd.substringAfter(":")
            if (pkg == context.packageName) return false
            val intent = context.packageManager.getLaunchIntentForPackage(pkg) ?: return false
            ax.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return true
        }
        if (cmd.startsWith("wait:")) return true
        val root = focused(ax) ?: return false
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var remaining = 250
        while (queue.isNotEmpty() && remaining-- > 0) {
            val node = queue.removeFirst()
            if (!safe(node)) continue
            if (node.isVisibleToUser && node.isEnabled) {
                if (cmd.startsWith("tap:") && node.isClickable) {
                    val label = cmd.substringAfter(":").trim()
                    if (listOfNotNull(node.text?.toString(), node.contentDescription?.toString())
                            .any { it.trim().equals(label, ignoreCase = true) }) {
                        return node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    }
                } else if (cmd.startsWith("scroll:") && node.isScrollable) {
                    return node.performAction(
                        if (cmd == "scroll:forward") AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                        else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
                }
            }
            for (i in 0 until minOf(node.childCount, 80)) node.getChild(i)?.let(queue::addLast)
        }
        return false
    }
    fun run(name: String, active: () -> Boolean, done: (String) -> Unit): Boolean {
        val commands = steps(name)?.split(';') ?: return false
        var step = 0
        fun finish(message: String) = done(message)
        fun advance() {
            if (!active()) { finish("Shortcut stopped"); return }
            val ax = accessible()
            if (ax == null) { finish("Accessibility unavailable or phone locked at step ${step + 1}"); return }
            if (step >= commands.size) { finish("Completed ${commands.size} steps: $name"); return }
            val cmd = commands[step]
            if (!action(ax, cmd)) { finish("Stopped at step ${step + 1}: $cmd"); return }
            step++
            val delay = if (cmd.startsWith("wait:")) cmd.substringAfter(":").toLong() else 420L
            main.postDelayed({ advance() }, delay)
        }
        main.post { advance() }
        return true
    }
}
