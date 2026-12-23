package inc.`fun`.joyride

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.app.KeyguardManager
import android.content.Intent
import android.content.Context
import android.os.Bundle
import android.os.BatteryManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.PowerManager
import android.view.accessibility.AccessibilityNodeInfo
import inc.`fun`.joyride.skydive.SkydiveWindows
import inc.`fun`.joyride.skydive.SkydiveEditor
import org.json.JSONArray
import org.json.JSONObject

/** Main-thread-only, foreground user-authorized actions. No shell or permission bypass. */
internal class JarvisPhoneTools(private val context: Context) {
    private data class Node(val node: AccessibilityNodeInfo, val label: String)
    private val nodes = mutableListOf<Node>()
    private var snapshot = 0L
    private var window = -1
    private var app = ""
    private var gesturePending = false
    internal fun invalidate() {
        nodes.clear()
        snapshot++
        window = -1
        app = ""
    }
    private fun error(message: String) = JSONObject().put("ok", false).put("error", message)
    private fun success() = JSONObject().put("ok", true)
    private fun safe(node: AccessibilityNodeInfo) = !node.isPassword && !SkydiveEditor.sensitive(node.inputType)
    private fun label(node: AccessibilityNodeInfo) =
        listOfNotNull(node.text?.toString(), node.contentDescription?.toString(), node.viewIdResourceName)
            .joinToString(" | ").take(150)
    private fun unlocked() = context.getSystemService(PowerManager::class.java)?.isInteractive == true &&
        context.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == false

    fun execute(name: String, args: JSONObject): JSONObject {
        val ax = SkydiveWindows.instance ?: return error("Accessibility is disconnected")
        if (!unlocked()) return error("Phone is locked")
        return when (name) {
            "device_status" -> {
                val battery = context.getSystemService(BatteryManager::class.java)
                val cm = context.getSystemService(ConnectivityManager::class.java)
                val network = cm?.getNetworkCapabilities(cm.activeNetwork)
                success().put("battery_percent", battery?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY))
                    .put("charging", battery?.isCharging)
                    .put("internet_validated", network?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true)
            }
            "integration_status" -> success()
                .put("shizuku", JarvisIntegrations.shizukuStatus())
                .put("termux_installed", JarvisIntegrations.installed(context, "com.termux"))
            "recent_apps", "notifications", "quick_settings" -> {
                invalidate()
                val action = when (name) {
                    "recent_apps" -> AccessibilityService.GLOBAL_ACTION_RECENTS
                    "notifications" -> AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS
                    else -> AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS
                }
                if (ax.performGlobalAction(action)) success()
                    .put("note", "Panel requested; read screen after it appears")
                else error("Android rejected system navigation")
            }
            "swipe_screen" -> {
                if (gesturePending) return error("Gesture already pending")
                val current = ax.target() ?: return error("No permitted focused window")
                if (!args.has("from_x") || !args.has("from_y") ||
                    !args.has("to_x") || !args.has("to_y")) return error("Missing coordinates")
                val x0 = args.optDouble("from_x",-1.0)
                val y0 = args.optDouble("from_y",-1.0)
                val x1 = args.optDouble("to_x",-1.0)
                val y1 = args.optDouble("to_y",-1.0)
                if (listOf(x0,y0,x1,y1).any { !it.isFinite() || it !in 0.0..1000.0 })
                    return error("Expected normalized coordinates from 0 to 1000")
                val ms = args.optLong("duration_ms",240L)
                if (ms !in 70L..800L) return error("Invalid duration")
                val bounds = ax.getSystemService(WindowManager::class.java)?.maximumWindowMetrics?.bounds
                    ?: return error("No screen")
                if (bounds.width() <= 0 || bounds.height() <= 0) return error("No screen")
                fun scaleX(v: Double) = bounds.left + (v / 1000.0 * (bounds.width()-1)).toFloat()
                fun scaleY(v: Double) = bounds.top + (v / 1000.0 * (bounds.height()-1)).toFloat()
                val path = Path().apply {
                    moveTo(scaleX(x0),scaleY(y0))
                    lineTo(scaleX(x1),scaleY(y1))
                }
                val gesture = GestureDescription.Builder()
                    .addStroke(GestureDescription.StrokeDescription(path,0L,ms)).build()
                gesturePending = true
                val granted = runCatching {
                    ax.dispatchGesture(gesture, object: AccessibilityService.GestureResultCallback() {
                        override fun onCompleted(description: GestureDescription) {
                            gesturePending = false
                            invalidate()
                        }
                        override fun onCancelled(description: GestureDescription) {
                            gesturePending = false
                            invalidate()
                        }
                    }, android.os.Handler(android.os.Looper.getMainLooper()))
                }.getOrDefault(false)
                if (!granted) {
                    gesturePending = false
                    error("Gesture rejected")
                } else {
                    invalidate()
                    success().put("note","Swipe submitted; read screen to check result")
                }
            }
            "list_apps" -> {
                val apps = context.packageManager.queryIntentActivities(
                    Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                val items = JSONArray()
                apps.distinctBy { it.activityInfo.packageName }.take(150).forEach {
                    if (it.activityInfo.packageName != context.packageName) items.put(JSONObject()
                        .put("name", it.loadLabel(context.packageManager).toString())
                        .put("package", it.activityInfo.packageName))
                }
                success().put("apps", items)
            }
            "open_app" -> {
                val pkg = args.optString("package")
                if (pkg.isBlank() || pkg == context.packageName) return error("Invalid app")
                val intent = context.packageManager.getLaunchIntentForPackage(pkg) ?: return error("App not available")
                ax.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                nodes.clear()
                success().put("note", "Launch requested. Read the screen to verify.")
            }
            "read_screen" -> {
                val target = ax.target() ?: return error("No permitted focused window")
                val root = ax.windows.firstOrNull { it.id == target.id && it.isFocused }?.root
                    ?: return error("Window does not expose accessible content")
                nodes.clear()
                window = target.id
                app = target.app
                snapshot++
                val queue = ArrayDeque<AccessibilityNodeInfo>()
                queue.add(root)
                val items = JSONArray()
                var visited = 0
                while (queue.isNotEmpty() && visited++ < 300 && nodes.size < 100) {
                    val node = queue.removeFirst()
                    if (!safe(node)) continue
                    val value = label(node)
                    if (node.isVisibleToUser && (value.isNotBlank() || node.isClickable || node.isScrollable)) {
                        val index = nodes.size
                        nodes.add(Node(node, value))
                        items.put(JSONObject().put("id", index).put("label", value)
                            .put("clickable", node.isClickable).put("scrollable", node.isScrollable))
                    }
                    for (i in 0 until minOf(node.childCount, 100)) node.getChild(i)?.let(queue::addLast)
                }
                success().put("package", app).put("snapshot", snapshot).put("nodes", items)
            }
            "tap_node", "scroll_node" -> {
                val target = ax.target() ?: return error("No permitted focused window")
                if (args.optLong("snapshot",-1) != snapshot || target.id != window || target.app != app)
                    return error("Screen changed; read it again")
                val entry = nodes.getOrNull(args.optInt("id",-1)) ?: return error("Invalid node")
                val node = entry.node
                if (!node.refresh() || !safe(node) || !node.isEnabled || !node.isVisibleToUser ||
                    node.windowId != target.id || label(node) != entry.label) return error("Node changed; read again")
                var actionNode = node
                val action = if (name == "tap_node") {
                    // Tab captions often belong to a child TextView while the
                    // actual click listener is on its surrounding tab container.
                    var hops = 0
                    while (!actionNode.isClickable && hops++ < 5) {
                        val parent = actionNode.parent ?: break
                        if (!parent.refresh() || !safe(parent) || !parent.isEnabled ||
                            !parent.isVisibleToUser || parent.windowId != target.id)
                            return error("Clickable parent changed; read screen again")
                        actionNode = parent
                    }
                    if (!actionNode.isClickable) return error("No clickable tab or parent")
                    AccessibilityNodeInfo.ACTION_CLICK
                } else {
                    if (!node.isScrollable) return error("Node is not scrollable")
                    when(args.optString("direction")) {
                        "forward" -> AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                        "backward" -> AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                        else -> return error("Invalid scroll direction")
                    }
                }
                nodes.clear()
                if (actionNode.performAction(action)) success().put("note", "Action accepted; read screen to verify.")
                else error("Android rejected action; do not blindly retry")
            }
            "type_text" -> {
                val target = ax.target() ?: return error("No permitted focused window")
                val text = args.optString("text")
                if (text.length !in 1..2000) return error("Invalid text")
                val node = ax.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return error("No focused editor")
                if (!node.refresh() || !safe(node) || !node.isEnabled || !node.isEditable ||
                    node.windowId != target.id) return error("Editor unavailable")
                val mode = args.optString("mode","replace")
                if (mode !in listOf("replace","insert","append")) return error("Invalid typing mode")
                val old = node.text?.toString().orEmpty()
                if (old.length > 4000) return error("Editor content too large")
                val start = node.textSelectionStart
                val end = node.textSelectionEnd
                val output = when (mode) {
                    "replace" -> text
                    "append" -> old + text
                    else -> {
                        if (start !in 0..old.length || end !in 0..old.length)
                            return error("Caret position unavailable")
                        old.replaceRange(minOf(start,end), maxOf(start,end), text)
                    }
                }
                nodes.clear()
                if (node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, output)
                })) success().put("note","Text accepted; verify editor")
                else error("Editor rejected text")
            }
            "next_field" -> {
                val target = ax.target() ?: return error("No permitted focused window")
                val node = ax.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return error("No focused editor")
                if (!node.refresh() || !safe(node) || node.windowId != target.id)
                    return error("Focused editor unavailable")
                val ime = ax.inputMethod ?: return error("Keyboard not attached")
                val info = ime.currentInputEditorInfo ?: return error("Editor info unavailable")
                if (info.packageName != node.packageName?.toString() || SkydiveEditor.sensitive(info.inputType))
                    return error("Editor binding changed")
                val action = info.imeOptions and EditorInfo.IME_MASK_ACTION
                if (action != EditorInfo.IME_ACTION_NEXT &&
                    info.imeOptions and EditorInfo.IME_FLAG_NAVIGATE_NEXT == 0)
                    return error("Editor has no Next action")
                val connection = ime.currentInputConnection ?: return error("Keyboard connection unavailable")
                connection.performEditorAction(EditorInfo.IME_ACTION_NEXT)
                invalidate()
                success().put("note","Next field requested; read screen to verify")
            }
            "back", "home" -> {
                if (ax.target() == null) return error("No permitted focused window")
                nodes.clear()
                val action = if (name == "back") AccessibilityService.GLOBAL_ACTION_BACK else AccessibilityService.GLOBAL_ACTION_HOME
                if (ax.performGlobalAction(action)) success() else error("Navigation rejected")
            }
            else -> error("Unknown tool")
        }
    }

    companion object {
        fun schemas() = JSONArray().apply {
            fun tool(name: String, description: String, props: String = "{}", required: String = "[]") {
                put(JSONObject().put("type","function").put("name",name).put("description",description)
                    .put("parameters",JSONObject().put("type","object").put("properties",JSONObject(props))
                        .put("required",JSONArray(required)).put("additionalProperties",false)))
            }
            tool("game_taps","Tap, hold or swipe at up to 5 points simultaneously, including running with joystick and firing. Optional to_x/to_y indicate a swipe or joystick movement for that finger. Repeat a bounded sequence up to 12 times. Coordinates are 0–1000 normalized fractions of the current screen; use only user-defined or observed button positions.",
                """{"points":{"type":"array","minItems":1,"maxItems":5,"items":{"type":"object","properties":{"x":{"type":"number"},"y":{"type":"number"},"to_x":{"type":"number"},"to_y":{"type":"number"}},"required":["x","y"],"additionalProperties":false}},"repeat":{"type":"integer","minimum":1,"maximum":12},"duration_ms":{"type":"integer","minimum":25,"maximum":250},"pause_ms":{"type":"integer","minimum":25,"maximum":500}}""",
                """["points"]""")
            tool("run_shortcut","Execute an already saved owner-authored shortcut by its exact name; one command may run up to five steps",
                """{"name":{"type":"string"}}""","""["name"]""")
            tool("device_status","Read battery percentage, charging state and internet connectivity")
            tool("integration_status","Check Shizuku connection and whether Termux is installed; diagnostics only")
            tool("recent_apps","Open the Android recent-apps switcher without leaving the ongoing session")
            tool("notifications","Open notifications panel")
            tool("quick_settings","Open quick settings panel")
            tool("swipe_screen","Swipe on the unlocked permitted screen, e.g. switch an app tab. Coordinates normalized 0–1000; read the screen after.",
                """{"from_x":{"type":"number"},"from_y":{"type":"number"},"to_x":{"type":"number"},"to_y":{"type":"number"},"duration_ms":{"type":"integer","minimum":70,"maximum":800}}""",
                """["from_x","from_y","to_x","to_y"]""")
            tool("next_field","Move to the next input field through a verified keyboard Next action")
            tool("list_apps","List available app names and package identifiers")
            tool("open_app","Open an app explicitly requested by the owner","""{"package":{"type":"string"}}""","""["package"]""")
            tool("read_screen","Read accessible labels and node IDs in the focused window")
            tool("tap_node","Tap a clickable node from the latest snapshot",
                """{"snapshot":{"type":"integer"},"id":{"type":"integer"}}""","""["snapshot","id"]""")
            tool("scroll_node","Scroll an accessible node",
                """{"snapshot":{"type":"integer"},"id":{"type":"integer"},"direction":{"type":"string","enum":["forward","backward"]}}""",
                """["snapshot","id","direction"]""")
            tool("type_text","Type in a focused editor. Default replaces text; mode insert types at caret and append adds to end.",
                """{"text":{"type":"string"},"mode":{"type":"string","enum":["replace","insert","append"]}}""","""["text"]""")
            tool("back","Navigate back in the permitted focused window")
            tool("home","Navigate home from the permitted focused window")
        }
    }
}
