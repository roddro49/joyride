package inc.`fun`.joyride

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.content.Intent
import android.graphics.Path
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import inc.`fun`.joyride.skydive.SkydiveWindows
import org.json.JSONArray
import org.json.JSONObject

/** Short, auditable local UI action batch; one result is returned per batch. */
internal class JarvisPhoneRunner(
    private val context:Context, private val speed:JarvisSpeed,
    private val finished:(Boolean,String,String)->Unit
) {
    private val main=Handler(Looper.getMainLooper())
    private var steps=JSONArray()
    private var index=0
    private var cancelled=false
    fun cancel(){cancelled=true;main.removeCallbacksAndMessages(null)}
    fun start(actions:JSONArray){
        if(actions.length() !in 1..5) {
            finished(false,"Invalid steps","");return
        }
        steps=actions;index=0;cancelled=false;main.post{next()}
    }
    private fun delay():Long=when(speed){
        JarvisSpeed.MAX->100L
        JarvisSpeed.FAST->240L
        JarvisSpeed.NORMAL->470L
        JarvisSpeed.SLOW->780L
    }
    private fun done(ms:Long=delay()){
        if(cancelled)return
        index++
        main.postDelayed({next()},ms.coerceIn(70L,1800L))
    }
    private fun fail(reason:String) {
        if(cancelled)return
        cancel()
        finished(false,reason,observation())
    }
    private fun success(){
        if(cancelled)return
        cancel()
        finished(true,"Completed "+steps.length()+" actions",observation())
    }
    private fun observation():String{
        val ax=SkydiveWindows.instance?:return "Accessibility disconnected"
        val target=ax.target()?:return "No available unlocked screen"
        val root=ax.windows.firstOrNull{it.id==target.id}?.root?:return "No accessible screen"
        val q=ArrayDeque<AccessibilityNodeInfo>()
        val values=LinkedHashSet<String>()
        q.add(root);var n=0
        while(q.isNotEmpty() && n++<240 && values.size<55){
            val v=q.removeFirst()
            if(v.isPassword || v.isEditable)continue
            if(v.isVisibleToUser) {
                v.text?.toString()?.trim()?.let {
                    if(it.isNotBlank() && it.length<=110)values.add(it)
                }
                v.contentDescription?.toString()?.trim()?.let {
                    if(it.isNotBlank() && it.length<=110)values.add(it)
                }
            }
            for(i in 0 until minOf(v.childCount,40))v.getChild(i)?.let(q::addLast)
        }
        return ("App: "+target.app+"; visible: "+values.joinToString(" | ")).take(1450)
    }
    private fun tap(ax:SkydiveWindows,label:String):Boolean {
        if(label.isBlank() || label.length>85)return false
        val forbidden=setOf("pay","buy","purchase","send","transfer","delete","erase",
            "install","uninstall","approve","confirm","allow","grant","sign in",
            "পাঠান","কিনুন","মুছুন","অনুমতি দিন","নিশ্চিত করুন")
        if(label.trim().lowercase() in forbidden)return false
        val target=ax.target()?:return false
        val root=ax.windows.firstOrNull{it.id==target.id}?.root?:return false
        val queue=ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root);var count=0
        while(queue.isNotEmpty() && count++<360){
            val node=queue.removeFirst()
            if(node.isPassword)continue
            if(node.isVisibleToUser && node.isEnabled &&
                (label.equals(node.text?.toString()?.trim(),true) ||
                 label.equals(node.contentDescription?.toString()?.trim(),true))){
                var clickable:AccessibilityNodeInfo?=node
                repeat(5){
                    if(clickable?.isClickable==true && clickable!!.isEnabled &&
                        clickable!!.performAction(AccessibilityNodeInfo.ACTION_CLICK))return true
                    clickable=clickable?.parent
                }
            }
            for(i in 0 until minOf(node.childCount,55))node.getChild(i)?.let(queue::addLast)
        }
        return false
    }
    private fun type(ax:SkydiveWindows,value:String):Boolean{
        if(value.isBlank() || value.length>900)return false
        val target=ax.target()?:return false
        val editor=ax.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?:return false
        if(editor.windowId!=target.id || !editor.isEnabled ||
            !editor.isEditable || editor.isPassword)return false
        return editor.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT,Bundle().apply{
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,value)
        })
    }
    private fun next(){
        if(cancelled)return
        if(index>=steps.length()){success();return}
        val step=steps.optJSONObject(index)?:return fail("Malformed step")
        val ax=SkydiveWindows.instance?:return fail("Accessibility not available")
        if(ax.target()==null)return fail("Phone locked or no target")
        val type=step.optString("type")
        fun proceed(ok:Boolean,ms:Long=delay()){
            if(!ok)fail("Action "+(index+1)+" rejected: "+type)
            else done(ms)
        }
        when(type){
            "home"->proceed(ax.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME))
            "back"->proceed(ax.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK))
            "recent_apps"->proceed(ax.performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS))
            "wait"->{
                val ms=step.optLong("ms",-1L)
                if(ms !in 100L..1500L)fail("Invalid wait") else done(ms)
            }
            "open_app"->{
                val pkg=step.optString("package")
                if(pkg==context.packageName ||
                    !pkg.matches(Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+")))
                    return fail("Invalid app package")
                val launch=context.packageManager.getLaunchIntentForPackage(pkg)
                    ?:return fail("App not installed")
                proceed(runCatching{
                    ax.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));true
                }.getOrDefault(false),650L)
            }
            "tap_label"->proceed(tap(ax,step.optString("label")))
            "type_text"->proceed(type(ax,step.optString("text")))
            "swipe"->{
                val parts=listOf("from_x","from_y","to_x","to_y")
                    .map{step.optDouble(it,-1.0)}
                if(parts.any{!it.isFinite() || it !in 0.0..1000.0})
                    return fail("Invalid swipe coordinates")
                val b=ax.getSystemService(WindowManager::class.java)
                    ?.maximumWindowMetrics?.bounds?:return fail("Screen unavailable")
                if(b.width()<1 || b.height()<1)return fail("Screen invalid")
                fun x(v:Double)=b.left+(v/1000*(b.width()-1)).toFloat()
                fun y(v:Double)=b.top+(v/1000*(b.height()-1)).toFloat()
                val path=Path().apply{
                    moveTo(x(parts[0]),y(parts[1]))
                    lineTo(x(parts[2]),y(parts[3]))
                }
                val ms=step.optLong("duration_ms",220L).coerceIn(100L,700L)
                val gesture=GestureDescription.Builder().addStroke(
                    GestureDescription.StrokeDescription(path,0L,ms)).build()
                var resolved=false
                val guard=Runnable{
                    if(!resolved && !cancelled){resolved=true;fail("Swipe timeout")}
                }
                main.postDelayed(guard,ms+1600L)
                val callback=object:AccessibilityService.GestureResultCallback(){
                    override fun onCompleted(description:GestureDescription){
                        if(!resolved && !cancelled){
                            resolved=true;main.removeCallbacks(guard);done()
                        }
                    }
                    override fun onCancelled(description:GestureDescription){
                        if(!resolved && !cancelled){
                            resolved=true;main.removeCallbacks(guard);fail("Swipe cancelled")
                        }
                    }
                }
                if(!runCatching{ax.dispatchGesture(gesture,callback,main)}
                        .getOrDefault(false)) {
                    resolved=true;main.removeCallbacks(guard);fail("Swipe unavailable")
                }
            }
            else->fail("Unsupported action: "+type)
        }
    }
}
