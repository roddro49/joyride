package inc.`fun`.joyride

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.content.Intent
import android.graphics.Path
import android.os.*
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import inc.`fun`.joyride.skydive.SkydiveEditor
import inc.`fun`.joyride.skydive.SkydiveWindows
import org.json.JSONArray
import org.json.JSONObject

/** Main-thread state machine for short, verified, user-originated actions. */
internal class DeepSeekActionRunner(
    private val context:Context, private var speed:JarvisSpeed,
    private val finished:(Boolean,String,String)->Unit
) {
    private val main=Handler(Looper.getMainLooper())
    private var list=JSONArray()
    private var index=0
    private var stopped=false
    private var gestureInFlight=false
    private var previousWindow=-1
    fun cancel(){ stopped=true;main.removeCallbacksAndMessages(null) }
    fun execute(steps:JSONArray) {
        if(steps.length() !in 1..5) {
            finished(false,"Invalid action count","");return
        }
        list=steps;index=0;stopped=false
        main.post{next()}
    }
    private fun waitForNext(ms:Long) {
        if(stopped)return
        index++
        main.postDelayed({next()},ms.coerceIn(80L,1800L))
    }
    private fun fail(reason:String) {
        if(stopped)return
        stopped=true
        main.removeCallbacksAndMessages(null)
        finished(false,"Step "+(index+1)+": "+reason,readScreen())
    }
    private fun succeed() {
        if(stopped)return
        stopped=true
        finished(true,"Completed "+list.length()+" steps",readScreen())
    }
    private fun readScreen():String {
        val ax=SkydiveWindows.instance?:return "Accessibility disconnected"
        val target=ax.target()?:return "No visible permitted screen"
        val root=ax.windows.firstOrNull{it.id==target.id}?.root?:return "No accessible nodes"
        val q=ArrayDeque<AccessibilityNodeInfo>()
        val text=ArrayList<String>()
        q.add(root)
        var left=150
        while(q.isNotEmpty() && left-->0 && text.size<60) {
            val n=q.removeFirst()
            if(n.isPassword || SkydiveEditor.sensitive(n.inputType))continue
            if(n.isVisibleToUser) {
                val value=n.text?.toString()?.trim()
                if(!value.isNullOrBlank() && value.length<130 && value !in text)text.add(value)
            }
            for(i in 0 until minOf(n.childCount,55))n.getChild(i)?.let(q::addLast)
        }
        return ("Package: "+target.app+"; visible text: "+text.joinToString(" | ")).take(1450)
    }
    private fun safe(n:AccessibilityNodeInfo) =
        !n.isPassword && !SkydiveEditor.sensitive(n.inputType)

    private fun tapLabel(ax:SkydiveWindows,label:String):Boolean {
        if(label.isBlank() || label.length>70)return false
        val forbidden=Regex("(?i)^(send|buy|purchase|pay|transfer|delete|uninstall|allow|approve|confirm|grant|install|sign in|login|পাঠান|কিনুন|মুছুন|অনুমতি দিন)$")
        if(forbidden.matches(label.trim()))return false
        val target=ax.target()?:return false
        val root=ax.windows.firstOrNull{it.id==target.id}?.root?:return false
        val q=ArrayDeque<AccessibilityNodeInfo>()
        q.add(root)
        var remain=300
        while(q.isNotEmpty() && remain-->0) {
            val n=q.removeFirst()
            if(!safe(n))continue
            if(n.isVisibleToUser && n.isEnabled &&
                (label.equals(n.text?.toString()?.trim(),true) ||
                    label.equals(n.contentDescription?.toString()?.trim(),true))) {
                var click=n
                var depth=0
                while(!click.isClickable && depth++<5) {
                    val parent=click.parent?:break
                    if(!parent.isEnabled || !parent.isVisibleToUser || !safe(parent))break
                    click=parent
                }
                if(click.isClickable && click.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    return true
            }
            for(i in 0 until minOf(n.childCount,60))n.getChild(i)?.let(q::addLast)
        }
        return false
    }
    private fun typeText(ax:SkydiveWindows,text:String):Boolean {
        if(text.isBlank() || text.length>1400)return false
        val target=ax.target()?:return false
        val n=ax.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?:return false
        if(!n.refresh() || n.windowId!=target.id || !n.isEditable ||
            !n.isEnabled || !safe(n))return false
        return n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT,Bundle().apply{
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,text)
        })
    }
    private fun next() {
        if(stopped)return
        if(index>=list.length()){succeed();return}
        val command=list.optJSONObject(index)?:return fail("Invalid JSON")
        val type=command.optString("type")
        val ax=SkydiveWindows.instance?:return fail("Accessibility disconnected")
        val target=ax.target()
        if(target==null)return fail("Phone locked or no permitted window")
        fun proceed(ok:Boolean, delay:Long=speed.shortcutGapMs) {
            if(!ok)fail("Android rejected "+type)
            else waitForNext(delay)
        }
        when(type){
            "wait" -> {
                val ms=command.optLong("ms",350L)
                if(ms !in 100L..1500L)fail("Invalid wait") else waitForNext(ms)
            }
            "home" -> proceed(ax.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME))
            "back" -> proceed(ax.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK))
            "recent_apps" -> proceed(ax.performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS))
            "open_app" -> {
                val pkg=command.optString("package")
                if(pkg==context.packageName || !pkg.matches(Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+")))
                    return fail("Invalid app")
                val launch=context.packageManager.getLaunchIntentForPackage(pkg)
                    ?:return fail("App not installed or hidden")
                proceed(runCatching {
                    ax.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    true
                }.getOrDefault(false),450L)
            }
            "tap_label" -> proceed(tapLabel(ax,command.optString("label")))
            "type_text" -> proceed(typeText(ax,command.optString("text")))
            "swipe" -> {
                val values=listOf("from_x","from_y","to_x","to_y").map {
                    command.optDouble(it,-1.0)
                }
                if(values.any{!it.isFinite() || it !in 0.0..1000.0})return fail("Coordinates invalid")
                val bounds=ax.getSystemService(WindowManager::class.java)?.maximumWindowMetrics?.bounds
                    ?:return fail("No screen bounds")
                if(bounds.width()<=0 || bounds.height()<=0)return fail("Screen bounds invalid")
                fun x(v:Double)=bounds.left+(v/1000.0*(bounds.width()-1)).toFloat()
                fun y(v:Double)=bounds.top+(v/1000.0*(bounds.height()-1)).toFloat()
                val path=Path().apply {
                    moveTo(x(values[0]),y(values[1]))
                    lineTo(x(values[2]),y(values[3]))
                }
                val duration=command.optLong("duration_ms",speed.touchMs*4).coerceIn(80L,800L)
                val gesture=GestureDescription.Builder()
                    .addStroke(GestureDescription.StrokeDescription(path,0L,duration)).build()
                gestureInFlight=true
                var finishedGesture=false
                val guard=Runnable {
                    if(!finishedGesture && !stopped){
                        finishedGesture=true;gestureInFlight=false;fail("Gesture timeout")
                    }
                }
                main.postDelayed(guard,duration+1600)
                val callback=object:AccessibilityService.GestureResultCallback(){
                    override fun onCompleted(description:GestureDescription){
                        if(!finishedGesture && !stopped){
                            finishedGesture=true;gestureInFlight=false
                            main.removeCallbacks(guard);waitForNext(speed.gapMs)
                        }
                    }
                    override fun onCancelled(description:GestureDescription){
                        if(!finishedGesture && !stopped){
                            finishedGesture=true;gestureInFlight=false
                            main.removeCallbacks(guard);fail("Gesture cancelled")
                        }
                    }
                }
                if(!runCatching{ax.dispatchGesture(gesture,callback,main)}.getOrDefault(false)) {
                    finishedGesture=true;gestureInFlight=false
                    main.removeCallbacks(guard);fail("Cannot swipe")
                }
            }
            else -> fail("Unknown action "+type)
        }
    }
}
