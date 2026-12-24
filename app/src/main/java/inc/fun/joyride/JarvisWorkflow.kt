package inc.`fun`.joyride

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Path
import android.os.*
import android.provider.Settings
import android.speech.RecognizerIntent
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.*
import inc.`fun`.joyride.skydive.SkydiveForeground
import inc.`fun`.joyride.skydive.SkydiveWindows
import org.json.JSONArray
import org.json.JSONObject

/** Local workflows continue independently of Skydive's remote session quota. */
private const val WORKFLOW_STORE = "jarvis_workflow_memory_v1"
private const val WORKFLOW_CHANNEL = "jarvis_workflows"
private const val WORKFLOW_NOTIFICATION = 1734
private fun Context.workflowPrefs() = getSharedPreferences(WORKFLOW_STORE,Context.MODE_PRIVATE)

private fun Context.workflowDb():JSONObject = runCatching {
    JSONObject(workflowPrefs().getString("profiles","{}") ?: "{}")
}.getOrDefault(JSONObject())

private fun JSONObject.workflowAt(key:String):JSONObject?=optJSONObject(key)
private fun validProfile(v:JSONObject?):Boolean {
    if(v==null)return false
    val steps=v.optJSONArray("steps")?:return false
    return v.optString("name").isNotBlank() && steps.length() in 1..16 &&
        v.optString("pkg").matches(Regex("[A-Za-z][\\w]*(\\.[\\w]+)+")) &&
        v.optInt("hours",-1) in 0..24 &&
        v.optString("speed") in setOf("SLOW","NORMAL","FAST","MAX")
}

class JarvisWorkflowActivity: Activity() {
    private lateinit var name:EditText
    private lateinit var instructions:EditText
    private lateinit var packages:Spinner
    private lateinit var duration:Spinner
    private lateinit var cadence:Spinner
    private lateinit var speed:Spinner
    private lateinit var saved:Spinner
    private lateinit var feedback:TextView
    private var apps=emptyList<Pair<String,String>>()
    private var names=emptyList<String>()
    private val main=Handler(Looper.getMainLooper())
    private val update=object:Runnable {
        override fun run(){
            val p=workflowPrefs()
            val running=p.getBoolean("active",false)
            val unlimited=p.getLong("deadline_wall",0L)==0L
            feedback.text = p.getString("status","কোনো কাজ চলছে না") +
                "\nসেশন: "+if(running) (if(unlimited)"আনলিমিটেড" else "নির্দিষ্ট সময়") else "বন্ধ"
            feedback.append("\nসম্পন্ন ধাপ: "+p.getInt("steps_done",0) +
                "\nচক্র: "+p.getInt("cycles",0) +
                "\nAccessibility: "+if(SkydiveWindows.instance!=null)"চালু" else "বন্ধ")
            main.postDelayed(this,900L)
        }
    }
    override fun onCreate(state:Bundle?){
        super.onCreate(state)
        val content=LinearLayout(this).apply{
            orientation=LinearLayout.VERTICAL
            val pad=(18*resources.displayMetrics.density).toInt()
            setPadding(pad,pad,pad,pad)
        }
        setContentView(ScrollView(this).apply{addView(content)})
        fun caption(t:String,size:Float=16f)=TextView(this).apply{
            text=t; textSize=size; content.addView(this)
        }
        fun control(t:String,handler:()->Unit)=Button(this).apply{
            text=t; isAllCaps=false;setOnClickListener{handler()}; content.addView(this)
        }
        caption("JARVIS · Workflows & Memory",24f)
        caption("নাম দিয়ে একাধিক কাজ সেভ করে দীর্ঘ সময় চালান। স্থানীয় অটোমেশনে আমাদের নির্ধারিত সময়সীমা নেই; Skydive/ChatGPT-এর সার্ভার সীমা আলাদা।",14f)
        name=EditText(this).also{it.hint="শর্টকাট নাম: ইনস্টাগ্রাম";it.isSingleLine=true;content.addView(it)}
        caption("কোন অ্যাপে শুরু করবেন?")
        apps=packageManager.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),0)
            .distinctBy{it.activityInfo.packageName}
            .filter{it.activityInfo.packageName!=packageName}
            .map{it.loadLabel(packageManager).toString() to it.activityInfo.packageName}
            .sortedBy{it.first.lowercase()}
        packages=Spinner(this).also{
            it.adapter=ArrayAdapter(this,android.R.layout.simple_spinner_dropdown_item,
                apps.map{p->p.first+" · "+p.second})
            content.addView(it)
        }
        caption("এক নির্দেশে কাজগুলো (প্রতি লাইনে একটি)")
        instructions=EditText(this).apply{
            minLines=6
            hint="খুলো\nট্যাপ Reels\nঅপেক্ষা 2\nসোয়াইপ উপরে\nহোম"
            content.addView(this)
        }
        caption("কাজের সময় — ডিফল্ট আনলিমিটেড (শুধু স্থানীয় অটোমেশন)")
        duration=Spinner(this).also{
            it.adapter=ArrayAdapter(this,android.R.layout.simple_spinner_dropdown_item,
                listOf("∞ আনলিমিটেড — Stop না দেওয়া পর্যন্ত", "একবার",
                    "১ ঘণ্টা", "২ ঘণ্টা", "৩ ঘণ্টা", "৪ ঘণ্টা", "৫ ঘণ্টা",
                    "৬ ঘণ্টা", "১২ ঘণ্টা", "২৪ ঘণ্টা"))
            content.addView(it)
        }
        caption("পুনরাবৃত্তির বিরতি")
        cadence=Spinner(this).also{
            it.adapter=ArrayAdapter(this,android.R.layout.simple_spinner_dropdown_item,
                listOf("১০ সেকেন্ড","৩০ সেকেন্ড","১ মিনিট","৫ মিনিট","১০ মিনিট"))
            it.setSelection(2);content.addView(it)
        }
        caption("স্পিড")
        speed=Spinner(this).also{
            it.adapter=ArrayAdapter(this,android.R.layout.simple_spinner_dropdown_item,
                listOf("MAX","FAST","NORMAL","SLOW"))
            content.addView(it)
        }
        control("মেমোরিতে সেভ করুন"){saveProfile()}
        caption("সেভ করা শর্টকাট")
        saved=Spinner(this).also{content.addView(it)}
        refreshNames()
        control("সেভ করা শর্টকাট লোড করুন") {
            profile(names.getOrNull(saved.selectedItemPosition))?.let(::load)
        }
        control("▶ সেভ করা কাজ চালু করুন") {
            val key=names.getOrNull(saved.selectedItemPosition)
            if(key!=null)startProfile(key) else toast("আগে একটি কাজ সেভ করুন")
        }
        control("▶ বর্তমান কাজ সেভ করে চালু করুন"){
            val key=saveProfile()
            if(key!=null)startProfile(key)
        }
        control("🎤 শুধু নাম বলে চালু করুন"){
            try{
                startActivityForResult(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                        RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE,"bn-BD"),81)
            }catch(_:Exception){toast("ভয়েস ইনপুট পাওয়া যাচ্ছে না")}
        }
        control("⏸ সাময়িক বিরতি"){
            workflowPrefs().edit().putBoolean("paused",true)
                .putString("status","বিরতিতে — Resume দিলে চলবে").commit()
            startService(Intent(this,JarvisWorkflowService::class.java).setAction("pause"))
        }
        control("▶ বিরতি থেকে আবার চালু করুন"){
            if(workflowPrefs().getBoolean("active",false)) {
                workflowPrefs().edit().putBoolean("paused",false)
                    .putString("status","আগের কাজ আবার শুরু হচ্ছে").commit()
                runCatching {
                    startForegroundService(Intent(this,JarvisWorkflowService::class.java)
                        .setAction("resume"))
                }.onFailure {toast("Android সেবা চালু করেনি; ব্যাটারি সেটিংস পরীক্ষা করুন")}
            }else toast("আগে একটি সেভ করা কাজ চালু করুন")
        }
        control("■ এজেন্ট বন্ধ করুন"){
            workflowPrefs().edit().putBoolean("active",false)
                .putString("status","আপনি বন্ধ করেছেন").commit()
            startService(Intent(this,JarvisWorkflowService::class.java).setAction("stop"))
        }
        control("⚡ Battery / Background Permission খুলুন") {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                android.net.Uri.parse("package:"+packageName)))
        }
        control("Accessibility অনুমতি"){startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))}
        feedback=caption("প্রস্তুত",14f)
        caption("আনলিমিটেড মানে Stop না দেওয়া পর্যন্ত স্থানীয় নিয়ম চলার চেষ্টা করবে। Android স্ক্রিন লক, ব্যাটারি অপ্টিমাইজেশন, Force Stop বা Accessibility বিচ্ছিন্ন হলে কাজ সাময়িক বন্ধ থাকতে পারে। ChatGPT/Skydive-এর কোটা এর মাধ্যমে বাড়ে না।",13f)
    }
    private fun toast(s:String)=Toast.makeText(this,s,Toast.LENGTH_LONG).show()
    private fun profile(key:String?)=key?.let{workflowDb().workflowAt(it)}
    private fun refreshNames(){
        names=workflowDb().keys().asSequence().sorted().toList()
        saved.adapter=ArrayAdapter(this,android.R.layout.simple_spinner_dropdown_item,names)
    }
    private fun load(v:JSONObject){
        name.setText(v.optString("name"))
        instructions.setText(v.optString("script"))
        val app=v.optString("pkg")
        val idx=apps.indexOfFirst{it.second==app}
        if(idx>=0)packages.setSelection(idx)
        val hours=v.optInt("hours",0)
        duration.setSelection(when {
            !v.optBoolean("repeat",false)->1
            hours==0->0
            hours in 1..6->hours+1
            hours==12->8
            hours==24->9
            else->0
        })
        cadence.setSelection(when(v.optLong("interval",60000L)){
            10000L->0;30000L->1;60000L->2;300000L->3;else->4
        })
        speed.setSelection(listOf("MAX","FAST","NORMAL","SLOW")
            .indexOf(v.optString("speed","MAX")).coerceAtLeast(0))
    }
    private fun saveProfile():String?{
        val key=name.text.toString().trim()
        if(key.length !in 1..60){name.error="১–৬০ অক্ষরে নাম দিন";return null}
        val pkg=apps.getOrNull(packages.selectedItemPosition)?.second
        if(pkg==null){toast("অ্যাপ নির্বাচন করুন");return null}
        val script=instructions.text.toString().trim()
        if(script.isBlank() || script.length>2500){instructions.error="কাজগুলো লিখুন";return null}
        val steps=compileWorkflow(script,pkg)
        if(steps==null){instructions.error="অজানা নির্দেশ। খুলো/ট্যাপ/অপেক্ষা/সোয়াইপ/হোম/ব্যাক/লিখুন ব্যবহার করুন";return null}
        val pos=duration.selectedItemPosition
        val repeat=pos!=1
        val hours=when(pos) {
            0,1->0
            in 2..7->pos-1
            8->12
            9->24
            else->0
        }
        val periods=longArrayOf(10000L,30000L,60000L,300000L,600000L)
        val interval=periods[cadence.selectedItemPosition.coerceIn(0,4)]
        val data=JSONObject().put("name",key).put("pkg",pkg).put("script",script)
            .put("steps",steps).put("hours",hours).put("repeat",repeat)
            .put("interval",interval).put("speed",speed.selectedItem.toString())
        val db=workflowDb()
        if(db.length()>40 && !db.has(key)){toast("সর্বোচ্চ ৪০টি শর্টকাট সেভ করা যাবে");return null}
        db.put(key,data)
        if(!workflowPrefs().edit().putString("profiles",db.toString()).commit()){
            toast("মেমোরিতে সেভ হয়নি");return null
        }
        refreshNames()
        saved.setSelection(names.indexOf(key).coerceAtLeast(0))
        toast("সেভ হয়েছে: "+key)
        return key
    }
    private fun startProfile(key:String){
        val v=profile(key)
        if(!validProfile(v)){toast("সেভ করা কাজটি সঠিক নয়");return}
        if(SkydiveWindows.instance==null){toast("Accessibility চালু করুন");return}
        if(SkydiveForeground.active!=null){toast("লাইভ Joyride সেশন বন্ধ করে লোকাল কাজ শুরু করুন");return}
        if(Build.VERSION.SDK_INT>=33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED){
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS),83)
            toast("নোটিফিকেশন অনুমতি দিয়ে আবার Start চাপুন");return
        }
        val now=System.currentTimeMillis()
        val elapsed=SystemClock.elapsedRealtime()
        val limit=if(v!!.optInt("hours",0)>0)v.optInt("hours")*3600000L else 0L
        val ok=workflowPrefs().edit().putBoolean("active",true)
            .putString("active_profile",v.toString())
            .putString("active_key",key)
            .putLong("deadline_wall",if(limit>0)now+limit else 0L)
            .putLong("deadline_elapsed",if(limit>0)elapsed+limit else 0L)
            .putInt("index",0).putInt("cycles",0).putInt("steps_done",0)
            .putBoolean("paused",false)
            .putString("status","চালু হচ্ছে: "+key).commit()
        if(!ok){toast("কাজের অবস্থা সেভ হয়নি");return}
        runCatching{
            startForegroundService(Intent(this,JarvisWorkflowService::class.java).setAction("start"))
        }.onFailure{toast("Android সেবা চালু হতে পারেনি")}
    }
    override fun onActivityResult(code:Int,resultCode:Int,data:Intent?){
        super.onActivityResult(code,resultCode,data)
        if(code!=81 || resultCode!=RESULT_OK)return
        val phrase=data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            ?.firstOrNull()?.trim().orEmpty()
        if(phrase in listOf("বন্ধ","বন্ধ করো","স্টপ","stop")){
            workflowPrefs().edit().putBoolean("active",false).commit()
            startService(Intent(this,JarvisWorkflowService::class.java).setAction("stop"));return
        }
        val key=names.firstOrNull {it.equals(phrase,true)}
        if(key!=null)startProfile(key) else toast("এই নামে কোনো সেভ করা কাজ নেই: "+phrase)
    }
    override fun onResume(){
        super.onResume()
        main.post(update)
        // Android can stop background services while keeping the owner's saved
        // workflow active. Reopening JARVIS restores the last committed step.
        if(workflowPrefs().getBoolean("active",false) &&
            JarvisWorkflowService.active==null) {
            runCatching {
                startForegroundService(Intent(this,JarvisWorkflowService::class.java)
                    .setAction("restore"))
            }.onFailure {toast("আগের কাজ চালু করতে Android বাধা দিয়েছে")}
        }
    }
    override fun onPause(){main.removeCallbacks(update);super.onPause()}
}

/** Compiles simple Bengali/English steps into a saved deterministic plan. */
private fun compileWorkflow(text:String,app:String):JSONArray?{
    val lines=text.lines().map{it.trim()}.filter{it.isNotBlank()}
    if(lines.size !in 1..16)return null
    val out=JSONArray()
    for(line in lines){
        val lower=line.lowercase()
        val entry=when {
            lower in listOf("খুলো","অ্যাপ খুলো","open","open app") ->
                JSONObject().put("type","open").put("package",app)
            lower in listOf("হোম","home","হোমে যাও") ->
                JSONObject().put("type","home")
            lower in listOf("ব্যাক","back","পিছনে","পিছনে যাও") ->
                JSONObject().put("type","back")
            lower.startsWith("ট্যাপ ")||lower.startsWith("tap ")||lower.startsWith("ক্লিক ")->
                JSONObject().put("type","tap").put("label",line.substringAfter(' ').trim())
            lower.startsWith("লিখুন ")||lower.startsWith("type ") ->
                JSONObject().put("type","type").put("value",line.substringAfter(' ').trim())
            lower.startsWith("অপেক্ষা ")||lower.startsWith("wait ") ->{
                val raw=line.substringAfter(' ').trim().substringBefore(' ')
                val sec=raw.toLongOrNull()?:return null
                if(sec !in 1L..120L)return null
                JSONObject().put("type","wait").put("ms",sec*1000L)
            }
            lower.startsWith("সোয়াইপ ")||lower.startsWith("সোয়াইপ ")||
                lower.startsWith("swipe ") -> {
                val dir=line.substringAfter(' ').trim().lowercase()
                val direction=when(dir){
                    "উপরে","up"->"up"
                    "নিচে","down"->"down"
                    "ডানে","right"->"right"
                    "বামে","left"->"left"
                    else->return null
                }
                JSONObject().put("type","swipe").put("direction",direction)
            }
            else->return null
        }
        if(entry.optString("type") in setOf("tap","type") &&
            (entry.optString(if(entry.optString("type")=="tap")"label" else "value").isBlank() ||
                entry.toString().length>1000))return null
        out.put(entry)
    }
    return out
}

class JarvisWorkflowService:Service(){
    companion object {
        @Volatile var active:JarvisWorkflowService?=null
            private set
    }
    private val main=Handler(Looper.getMainLooper())
    private var workflow:JSONObject?=null
    private var actions=JSONArray()
    private var index=0
    private var retries=0
    private var armed=false
    private var executingGesture=false
    private val plan=object:Runnable {override fun run(){step()}}
    override fun onBind(intent:Intent?)=null
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int {
        if(intent?.action=="stop"){stopAgent("বন্ধ করা হয়েছে");return START_NOT_STICKY}
        if(intent?.action=="pause"){
            workflowPrefs().edit().putBoolean("paused",true).commit()
            if(!armed){stopSelf();return START_NOT_STICKY}
            report("বিরতিতে — Resume দিলে চলবে")
            return START_STICKY
        }
        if(intent?.action=="resume"){
            workflowPrefs().edit().putBoolean("paused",false).commit()
            if(armed){schedule(100L);return START_STICKY}
        }
        if(armed)return START_STICKY
        val prefs=workflowPrefs()
        val data=runCatching{JSONObject(prefs.getString("active_profile","{}"))}.getOrNull()
        if(!prefs.getBoolean("active",false)||!validProfile(data)){
            stopSelf();return START_NOT_STICKY
        }
        // START_STICKY restores the last checkpoint when Android recreates this
        // service. User Stop is still final; no unattended account re-login occurs.
        data!!
        val end=prefs.getLong("deadline_wall",0L)
        if(end>0 && System.currentTimeMillis()>=end){
            stopAgent("সময় শেষ");return START_NOT_STICKY
        }
        workflow=data
        actions=data.getJSONArray("steps")
        index=prefs.getInt("index",0).coerceIn(0,actions.length())
        retries=0
        try{
            val mgr=getSystemService(NotificationManager::class.java)
            mgr.createNotificationChannel(NotificationChannel(WORKFLOW_CHANNEL,
                "JARVIS Local Automations",NotificationManager.IMPORTANCE_LOW))
            val n=notification("শুরু হয়েছে")
            if(Build.VERSION.SDK_INT>=34)
                startForeground(WORKFLOW_NOTIFICATION,n,ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            else startForeground(WORKFLOW_NOTIFICATION,n)
            armed=true
            active=this
            main.post(plan)
        }catch(_:Exception){stopAgent("Android সার্ভিস চালু হয়নি");return START_NOT_STICKY}
        return START_STICKY
    }
    private fun notification(message:String):Notification{
        val stop=PendingIntent.getService(this,23,Intent(this,javaClass).setAction("stop"),
            PendingIntent.FLAG_IMMUTABLE)
        val open=PendingIntent.getActivity(this,24,Intent(this,JarvisWorkflowActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this,WORKFLOW_CHANNEL)
            .setSmallIcon(R.drawable.notification_cursor)
            .setContentTitle("JARVIS Agent · "+workflow?.optString("name","Workflows"))
            .setContentText(message).setContentIntent(open).setOngoing(true)
            .addAction(Notification.Action.Builder(null,"Stop",stop).build()).build()
    }
    private fun report(s:String) {
        workflowPrefs().edit().putString("status",s).apply()
        runCatching{getSystemService(NotificationManager::class.java)
            ?.notify(WORKFLOW_NOTIFICATION,notification(s))}
    }
    private fun stopped():Boolean =!armed || !workflowPrefs().getBoolean("active",false)
    private fun schedule(ms:Long){
        if(stopped())return
        main.removeCallbacks(plan)
        main.postDelayed(plan,ms.coerceAtLeast(60L))
    }
    private fun stopAgent(msg:String){
        armed=false;executingGesture=false
        if(active===this)active=null
        main.removeCallbacksAndMessages(null)
        workflowPrefs().edit().putBoolean("active",false).putString("status",msg).commit()
        runCatching{stopForeground(STOP_FOREGROUND_REMOVE)}
        stopSelf()
    }
    private fun delayMs():Long = when(workflow?.optString("speed","MAX")){
        "SLOW"->1100L
        "NORMAL"->600L
        "FAST"->270L
        else->120L
    }
    private fun doneStep(){
        retries=0
        index++
        val p=workflowPrefs()
        p.edit().putInt("index",index)
            .putInt("steps_done",p.getInt("steps_done",0)+1).commit()
        schedule(delayMs())
    }
    private fun fail(reason:String){
        retries++
        // Wait rather than repeatedly hammering an app whose UI is loading.
        // Invalid or removed apps are not recoverable by waiting.
        val transient=reason.contains("লেখা পাওয়া যায়নি") ||
            reason.contains("লেখার ঘর নেই") || reason.contains("সোয়াইপ")
        if(retries<=3){
            report("আবার চেষ্টা "+retries+"/3: "+reason.take(55))
            schedule(650L*retries)
        }else if(transient && workflow?.optBoolean("repeat",false)==true){
            report("ধাপ "+(index+1)+" অপেক্ষায়: "+reason.take(75)+
                " — ৩০ সেকেন্ড পর আবার পরীক্ষা")
            // Do not reset retries. While the UI remains incompatible this
            // workflow stays visibly waiting instead of spinning at MAX speed.
            schedule(30_000L)
        }else stopAgent("ধাপ "+(index+1)+" অসম্পূর্ণ: "+reason.take(100))
    }
    private fun step(){
        if(stopped()){stopAgent("বন্ধ");return}
        val p=workflowPrefs()
        if(p.getBoolean("paused",false)){
            report("বিরতিতে — Resume দিলে চলবে")
            schedule(1500L)
            return
        }
        val wall=p.getLong("deadline_wall",0L)
        val monotonic=p.getLong("deadline_elapsed",0L)
        if((wall>0 && System.currentTimeMillis()>=wall) ||
            (monotonic>0 && SystemClock.elapsedRealtime()>=monotonic)){
            stopAgent("নির্ধারিত সময় শেষ");return
        }
        if(SkydiveForeground.active!=null){report("ChatGPT লাইভ চালু, লোকাল কাজ বিরতিতে");schedule(2200);return}
        val km=getSystemService(KeyguardManager::class.java)
        val pm=getSystemService(PowerManager::class.java)
        if(pm?.isInteractive!=true || km?.isKeyguardLocked!=false){
            report("স্ক্রিন আনলক হলে আবার চলবে");schedule(2600);return
        }
        val ax=SkydiveWindows.instance
        if(ax==null){report("Accessibility পুনঃসংযোগের অপেক্ষা");schedule(1800);return}
        if(index>=actions.length()){
            val cycles=p.getInt("cycles",0)+1
            p.edit().putInt("cycles",cycles).putInt("index",0).commit()
            if(workflow?.optBoolean("repeat",false)!=true){
                stopAgent("কাজ সম্পন্ন · "+cycles+" চক্র");return
            }
            index=0
            report("চক্র "+cycles+" সম্পন্ন · পরবর্তী কাজের বিরতি")
            schedule(workflow?.optLong("interval",60000L)?:60000L)
            return
        }
        val step=actions.optJSONObject(index)?:return stopAgent("ভুল ধাপ")
        val kind=step.optString("type")
        report("ধাপ "+(index+1)+"/"+actions.length()+" · "+kind)
        when(kind){
            "open" -> {
                val pkg=step.optString("package")
                if(pkg==packageName)return fail("নিজের অ্যাপের ওপর কাজ বন্ধ")
                val launch=packageManager.getLaunchIntentForPackage(pkg)
                    ?:return fail("অ্যাপ দেখা যাচ্ছে না")
                val result=runCatching{
                    ax.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    true
                }.getOrDefault(false)
                if(result){index++;retries=0;p.edit().putInt("index",index).commit();schedule(800L)}
                else fail("অ্যাপ খোলা যায়নি")
            }
            "home" -> {
                if(ax.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME))doneStep()
                else fail("Home কাজ করেনি")
            }
            "back" -> {
                if(ax.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK))doneStep()
                else fail("Back কাজ করেনি")
            }
            "wait" -> {
                index++
                retries=0
                p.edit().putInt("index",index).commit()
                schedule(step.optLong("ms",1000L).coerceIn(1000L,120000L))
            }
            "tap"->{
                if(tap(ax,step.optString("label")))doneStep() else fail("লেখা পাওয়া যায়নি")
            }
            "type"->{
                if(type(ax,step.optString("value")))doneStep() else fail("লেখার ঘর নেই")
            }
            "swipe"->swipe(ax,step.optString("direction"))
            else ->stopAgent("অজানা ধাপ")
        }
    }
    private fun tap(ax:SkydiveWindows,label:String):Boolean{
        if(label.isBlank() || label.length>90)return false
        if(label.lowercase() in setOf("pay","buy","send","confirm","delete",
                "transfer","install","allow","approve","পাঠান","কিনুন","অনুমতি দিন"))return false
        val target=ax.target()?:return false
        val root=ax.windows.firstOrNull{it.id==target.id}?.root?:return false
        val queue=ArrayDeque<AccessibilityNodeInfo>();queue.add(root)
        var count=0
        while(queue.isNotEmpty() && count++<360){
            val n=queue.removeFirst()
            if(n.isPassword)continue
            if(n.isVisibleToUser && n.isEnabled && (n.text?.toString()?.trim().equals(label,true) ||
                    n.contentDescription?.toString()?.trim().equals(label,true))){
                var node=n
                for(hop in 0..5){
                    if(node.isClickable && node.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                        return true
                    node=node.parent?:break
                    if(!node.isEnabled || !node.isVisibleToUser)break
                }
            }
            for(i in 0 until minOf(n.childCount,45))n.getChild(i)?.let(queue::addLast)
        }
        return false
    }
    private fun type(ax:SkydiveWindows,value:String):Boolean{
        if(value.isBlank() || value.length>800)return false
        val target=ax.target()?:return false
        val field=ax.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?:return false
        if(field.windowId!=target.id || !field.isEnabled || !field.isEditable ||field.isPassword)return false
        return field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT,Bundle().apply{
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,value)
        })
    }
    private fun swipe(ax:SkydiveWindows,direction:String){
        if(executingGesture)return
        val bounds=ax.getSystemService(WindowManager::class.java)?.maximumWindowMetrics?.bounds
            ?:return fail("স্ক্রিন পাওয়া যায়নি")
        val width=bounds.width();val height=bounds.height()
        if(width<=0 || height<=0)return fail("স্ক্রিন সাইজ নেই")
        val pairs=when(direction){
            "up"->doubleArrayOf(.5,.78,.5,.30)
            "down"->doubleArrayOf(.5,.30,.5,.78)
            "left"->doubleArrayOf(.80,.52,.25,.52)
            "right"->doubleArrayOf(.25,.52,.80,.52)
            else->return fail("ভুল সোয়াইপ")
        }
        val path=Path().apply{
            moveTo(bounds.left+(width*pairs[0]).toFloat(),
                bounds.top+(height*pairs[1]).toFloat())
            lineTo(bounds.left+(width*pairs[2]).toFloat(),
                bounds.top+(height*pairs[3]).toFloat())
        }
        val duration=when(workflow?.optString("speed","MAX")){
            "SLOW"->500L;"NORMAL"->350L;"FAST"->210L;else->130L
        }
        val gesture=GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path,0,duration)).build()
        executingGesture=true
        var resolved=false
        val timeout=Runnable{
            if(!resolved && armed){resolved=true;executingGesture=false;fail("সোয়াইপ টাইমআউট")}
        }
        main.postDelayed(timeout,duration+1400L)
        val callback=object:AccessibilityService.GestureResultCallback(){
            override fun onCompleted(gestureDescription:GestureDescription){
                if(!resolved && armed){resolved=true;executingGesture=false
                    main.removeCallbacks(timeout);doneStep()}
            }
            override fun onCancelled(gestureDescription:GestureDescription){
                if(!resolved && armed){resolved=true;executingGesture=false
                    main.removeCallbacks(timeout);fail("সোয়াইপ বন্ধ হয়েছে")}
            }
        }
        if(!runCatching{ax.dispatchGesture(gesture,callback,main)}.getOrDefault(false)){
            resolved=true;executingGesture=false;main.removeCallbacks(timeout);fail("সোয়াইপ শুরু হয়নি")
        }
    }
    override fun onDestroy(){
        if(active===this)active=null
        main.removeCallbacksAndMessages(null)
        super.onDestroy()
    }
}
