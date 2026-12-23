package inc.`fun`.joyride

import android.accessibilityservice.AccessibilityService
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
                val action = if (name == "tap_node") {
                    if (!node.isClickable) return error("Node is not clickable")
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
                if (node.performAction(action)) success().put("note", "Action accepted; read screen to verify.")
                else error("Android rejected action; do not blindly retry")
            }
            "type_text" -> {
                val target = ax.target() ?: return error("No permitted focused window")
                val text = args.optString("text")
                if (text.length !in 1..2000) return error("Invalid text")
                val node = ax.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return error("No focused editor")
                if (!node.refresh() || !safe(node) || !node.isEnabled || !node.isEditable ||
                    node.windowId != target.id) return error("Editor unavailable")
                nodes.clear()
                if (node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
                })) success() else error("Editor rejected text")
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
            tool("list_apps","List available app names and package identifiers")
            tool("open_app","Open an app explicitly requested by the owner","""{"package":{"type":"string"}}""","""["package"]""")
            tool("read_screen","Read accessible labels and node IDs in the focused window")
            tool("tap_node","Tap a clickable node from the latest snapshot",
                """{"snapshot":{"type":"integer"},"id":{"type":"integer"}}""","""["snapshot","id"]""")
            tool("scroll_node","Scroll an accessible node",
                """{"snapshot":{"type":"integer"},"id":{"type":"integer"},"direction":{"type":"string","enum":["forward","backward"]}}""",
                """["snapshot","id","direction"]""")
            tool("type_text","Replace text in the currently focused editable field","""{"text":{"type":"string"}}""","""["text"]""")
            tool("back","Navigate back in the permitted focused window")
            tool("home","Navigate home from the permitted focused window")
        }
    }
}
