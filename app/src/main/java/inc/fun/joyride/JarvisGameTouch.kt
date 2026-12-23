package inc.`fun`.joyride

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import inc.`fun`.joyride.skydive.SkydiveWindows
import org.json.JSONObject

/**
 * One gesture can inject up to five simultaneous Android pointers.
 * A short bounded burst can be repeated without repeated AI round-trips.
 * Gesture dispatch is asynchronous; nothing is replayed after failure.
 */
internal class JarvisGameTouch(private val ax: SkydiveWindows) {
    private val main = Handler(Looper.getMainLooper())
    private var active = false
    private var epoch = 0
    data class Point(val x: Float, val y: Float, val toX: Float = x, val toY: Float = y)
    data class Request(val points: List<Point>, val repeat: Int, val duration: Long, val pause: Long)

    fun cancel() {
        epoch++
        active = false
        main.removeCallbacksAndMessages(null)
    }
    fun running() = active

    fun execute(req: Request, available: () -> Boolean, finished: (JSONObject) -> Unit): Boolean {
        if (active || req.points.isEmpty() || req.points.size > 5 || req.repeat !in 1..12 ||
            req.duration !in 25L..250L || req.pause !in 25L..500L ||
            req.points.any {
                !it.x.isFinite() || !it.y.isFinite() || !it.toX.isFinite() || !it.toY.isFinite() ||
                    it.x !in 0f..1000f || it.y !in 0f..1000f ||
                    it.toX !in 0f..1000f || it.toY !in 0f..1000f
            }) return false
        if (!available()) return false
        active = true
        val token = ++epoch
        var completed = 0
        val display = ax.getSystemService(WindowManager::class.java)?.maximumWindowMetrics?.bounds
        if (display == null || display.width() <= 0 || display.height() <= 0) { active = false; return false }
        fun finish(ok: Boolean, reason: String) {
            if (token != epoch) return
            active = false
            epoch++
            main.removeCallbacksAndMessages(null)
            finished(JSONObject().put("ok",ok).put("completed",completed)
                .put("total",req.repeat).put("fingers",req.points.size).put("status",reason))
        }
        fun next() {
            if (token != epoch) return
            if (!available() || SkydiveWindows.instance !== ax) {
                finish(false, "Accessibility disconnected, screen changed or phone locked")
                return
            }
            val b = GestureDescription.Builder()
            for (point in req.points) {
                val x = display.left + point.x / 1000f * (display.width() - 1)
                val y = display.top + point.y / 1000f * (display.height() - 1)
                val endX = display.left + point.toX / 1000f * (display.width() - 1)
                val endY = display.top + point.toY / 1000f * (display.height() - 1)
                val path = Path().apply {
                    moveTo(x,y)
                    if (x != endX || y != endY) lineTo(endX,endY)
                }
                b.addStroke(GestureDescription.StrokeDescription(path,0,req.duration))
            }
            var delivered = false
            val timeout = Runnable {
                if (delivered || token != epoch) return@Runnable
                delivered = true
                finish(false, "Android touch callback timed out")
            }
            main.postDelayed(timeout, req.duration + 1600L)
            val cb = object : AccessibilityService.GestureResultCallback() {
                override fun onCompleted(description: GestureDescription) {
                    if (delivered || token != epoch) return
                    delivered = true
                    main.removeCallbacks(timeout)
                    completed++
                    if (completed >= req.repeat) finish(true,"Completed")
                    else main.postDelayed({ next() },req.pause)
                }
                override fun onCancelled(description: GestureDescription) {
                    if (delivered || token != epoch) return
                    delivered = true
                    main.removeCallbacks(timeout)
                    finish(false,"Android cancelled touch")
                }
            }
            val accepted = runCatching { ax.dispatchGesture(b.build(),cb,main) }.getOrDefault(false)
            if (!accepted && !delivered) {
                delivered = true
                main.removeCallbacks(timeout)
                finish(false,"Android rejected touch")
            }
        }
        main.post { next() }
        return true
    }
}
