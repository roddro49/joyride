package inc.\`fun\`.joyride

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.graphics.Path
import android.os.*
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import inc.\`fun\`.joyride.skydive.SkydiveEditor
import inc.\`fun\`.joyride.skydive.SkydiveWindows
import org.json.JSONArray
import org.json.JSONObject

/** Executes a bounded, reviewed UI plan; never connects to a model/API. */
class DeepSeekFreeExecutorService : Service() {
    companion object {
        @Volatile var status = "প্রস্তুত"
            private set
    }
    private val main=Handler(Looper.getMainLooper())
    private var steps=JSONArray()
    private var speed=JarvisSpeed.FAST
    private var index=0
    private var running=false
    private val timeout=Runnable { end("কাজের সময়সীমা শেষ") }
    override fun onBind(intent:Intent?)=null

    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int {
        if(intent?.action=="stop") {end("আপনি থামিয়েছেন");return START_NOT_STICKY}
        if(running) return START_NOT_STICKY
        val source=intent?.getStringExtra("plan").orEmpty()
        val plan=runCatching {JSONObject(source).getJSONArray("actions")}.getOrNull()
        if(plan==null || plan.length() !in 1..10) {
            status="কাজের JSON ভুল";stopSelf();return START_NOT_STICKY
        }
        if(SkydiveWindows.instance==null) {
            status="Accessibility বন্ধ";stopSelf();return START_NOT_STICKY
        }
        try {
            val manager=getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel("deepseek-free","DeepSeek Free JARVIS",
                NotificationManager.IMPORTANCE_LOW))
            val stop=PendingIntent.getService(this,812,
                Intent(this,javaClass).setAction("stop"),PendingIntent.FLAG_IMMUTABLE)
            val note=Notification.Builder(this,"deepseek-free")
                .setSmallIcon(R.drawable.notification_cursor)
                .setContentTitle("DeepSeek Free JARVIS — ফোনের কাজ চলছে")
                .setContentText("Stop চাপলে কাজ বন্ধ হবে")
                .addAction(Notification.Action.Builder(null,"Stop",stop).build()).setOngoing(true).build()
            startForeground(812,note,ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE)
            steps=plan
            speed=JarvisSpeed.from(intent?.getStringExtra("speed"))
            index=0;running=true
            status="ধাপ ১ / "+steps.length()
            main.postDelayed(timeout,90_000L)
            main.post {next()}
        } catch (e:Exception) {end("চালু করা যায়নি: "+e.javaClass.simpleName)}
        return START_NOT_STICKY
    }

    private fun unlocked():Boolean {
        val pm=getSystemService(PowerManager::class.java)
        val km=getSystemService(KeyguardManager::class.java)
        return pm?.isInteractive==true && km?.isKeyguardLocked==false
    }
    private fun end(reason:String) {
        status=reason
        running=false
        main.removeCallbacksAndMessages(null)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }
    private fun accepted(ok:Boolean,delayMs:Long=0L) {
        if(!running)return
        if(!ok) {end("ধাপ "+(index+1)+" ব্যর্থ; বাকি কাজ বন্ধ");return}
        index++
        status="সম্পন্ন "+index+" / "+steps.length()
        val nextDelay=if(delayMs>0L) delayMs else when(speed) {
            JarvisSpeed.SLOW->800L
            JarvisSpeed.NORMAL->500L
            JarvisSpeed.FAST->280L
            JarvisSpeed.MAX->150L
        }
        main.postDelayed({next()},nextDelay)
    }
    private fun safe(node:AccessibilityNodeInfo):Boolean =
        !node.isPassword && !SkydiveEditor.sensitive(node.inputType)
    private fun clickLabel(ax:SkydiveWindows,label:String):Boolean {
        if(label.isBlank() || label.length>80)return false
        if(Regex("(?i)^(send|pay|buy|purchase|transfer|allow|grant|install|uninstall|delete|submit|confirm|approve|sign in|login|পাঠান|কিনুন|মুছুন|অনুমতি দিন|নিশ্চিত করুন)$")
                .matches(label.trim())) return false
        val target=ax.target()?:return false
        val root=ax.windows.firstOrNull{it.id==target.id && it.isFocused}?.root?:return false
        val queue=ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var remaining=300
        while(queue.isNotEmpty() && remaining-->0) {
            val node=queue.removeFirst()
            if(!safe(node)) continue
            if(node.isVisibleToUser && node.isEnabled &&
                (node.text?.toString()?.trim().equals(label.trim(),true) ||
                    node.contentDescription?.toString()?.trim().equals(label.trim(),true))) {
                var clickable=node
                var hops=0
                while(!clickable.isClickable && hops++<5) {
                    val parent=clickable.parent?:break
                    if(!parent.refresh() || !safe(parent) || !parent.isVisibleToUser ||
                        !parent.isEnabled || parent.windowId!=target.id)break
                    clickable=parent
                }
                if(clickable.isClickable && clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    return true
            }
            for(k in 0 until minOf(node.childCount,60))
                node.getChild(k)?.let(queue::addLast)
        }
        return false
    }
    private fun typeText(ax:SkydiveWindows,text:String):Boolean {
        if(text.isBlank() || text.length>1000)return false
        val target=ax.target()?:return false
        val node=ax.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?:return false
        if(!node.refresh() || node.windowId!=target.id ||
            !node.isEditable || !node.isEnabled || !safe(node))return false
        return node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT,Bundle().apply{
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,text)
        })
    }
    private fun swipe(ax:SkydiveWindows,args:JSONObject) {
        val values=listOf("from_x","from_y","to_x","to_y").map {
            args.optDouble(it,-1.0)
        }
        if(values.any {!it.isFinite() || it !in 0.0..1000.0}) {accepted(false);return}
        val bounds=ax.getSystemService(WindowManager::class.java)?.maximumWindowMetrics?.bounds
        if(bounds==null || bounds.width()<=0 || bounds.height()<=0) {accepted(false);return}
        fun x(v:Double)=bounds.left+(v/1000*(bounds.width()-1)).toFloat()
        fun y(v:Double)=bounds.top+(v/1000*(bounds.height()-1)).toFloat()
        val path=Path().apply{
            moveTo(x(values[0]),y(values[1]))
            lineTo(x(values[2]),y(values[3]))
        }
        val ms=args.optLong("duration_ms",260L).coerceIn(100L,700L)
        val desc=GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path,0L,ms)).build()
        var resolved=false
        val watchdog=Runnable {if(!resolved){resolved=true;accepted(false)}}
        main.postDelayed(watchdog,ms+1800L)
        val callback=object:AccessibilityService.GestureResultCallback(){
            override fun onCompleted(description:GestureDescription) {
                if(!resolved){resolved=true;main.removeCallbacks(watchdog);accepted(true)}
            }
            override fun onCancelled(description:GestureDescription) {
                if(!resolved){resolved=true;main.removeCallbacks(watchdog);accepted(false)}
            }
        }
        val ok=runCatching{ax.dispatchGesture(desc,callback,main)}.getOrDefault(false)
        if(!ok && !resolved){resolved=true;main.removeCallbacks(watchdog);accepted(false)}
    }
    private fun next() {
        if(!running)return
        if(index>=steps.length()){end("সব "+steps.length()+"টি ধাপের অনুরোধ সম্পন্ন");return}
        val cmd=steps.optJSONObject(index)?:return end("JSON ধাপ ভুল")
        val type=cmd.optString("type")
        status="ধাপ "+(index+1)+" / "+steps.length()+": "+type
        if(!unlocked()){end("ফোন লকড; কাজ বন্ধ");return}
        val ax=SkydiveWindows.instance?:return end("Accessibility বিচ্ছিন্ন")
        when(type){
            "wait" -> {
                val ms=cmd.optLong("ms",300L)
                if(ms !in 100L..1500L) accepted(false)
                else accepted(true,ms)
            }
            "home" -> accepted(ax.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME))
            "back" -> accepted(ax.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK))
            "recent_apps" -> accepted(ax.performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS))
            "open_app" -> {
                val pkg=cmd.optString("package")
                if(!pkg.matches(Regex("[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z0-9_]+)+")) ||
                    pkg==packageName){accepted(false);return}
                val launch=packageManager.getLaunchIntentForPackage(pkg)
                if(launch==null)accepted(false)
                else {
                    val ok=runCatching {
                        ax.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));true
                    }.getOrDefault(false)
                    accepted(ok,if(speed==JarvisSpeed.MAX)480L else 650L)
                }
            }
            "tap_label" -> accepted(clickLabel(ax,cmd.optString("label")))
            "type_text" -> accepted(typeText(ax,cmd.optString("text")))
            "swipe" -> swipe(ax,cmd)
            else -> accepted(false)
        }
    }
    override fun onDestroy() {
        if(running)end("Android কাজ বন্ধ করেছে")
        super.onDestroy()
    }
}
