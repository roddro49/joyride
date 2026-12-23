package inc.`fun`.joyride

import android.Manifest
import android.app.Activity
import android.content.*
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.*
import android.provider.Settings
import android.speech.RecognizerIntent
import android.text.InputType
import android.view.Gravity
import android.widget.*
import inc.`fun`.joyride.skydive.SkydiveWindows
import org.json.JSONObject

/**
 * First-run flow: approve Accessibility -> open official DeepSeek in Chrome ->
 * user confirms sign-in -> Start. The Chrome login is not programmatically
 * inspected and is not a third-party OAuth grant. No model API is contacted.
 */
class DeepSeekFreeActivity : Activity() {
    private enum class Page { ACCESS, SIGN_IN, HOME, ACTIONS }
    private val prefs by lazy { getSharedPreferences("deepseek_free_bridge_ui",MODE_PRIVATE) }
    private val main = Handler(Looper.getMainLooper())
    private lateinit var root: LinearLayout
    private var page = Page.ACCESS
    private var draftTask = ""
    private var draftResponse = ""
    private var parsedPlan: String? = null
    private var taskBox: EditText? = null
    private var responseBox: EditText? = null
    private var statusView: TextView? = null
    private var previewView: TextView? = null
    private val bg = 0xff091320.toInt()
    private val ink = Color.WHITE
    private val muted = 0xffaabbd0.toInt()
    private val accent = 0xff1677ef.toInt()
    private val card = 0xff18283c.toInt()
    private val renderTick = object : Runnable {
        override fun run() {
            if (page == Page.ACCESS && controlsEnabled()) {
                page = Page.SIGN_IN
                draw()
            } else statusView?.text = when(page) {
                Page.HOME, Page.ACTIONS -> serviceState()
                Page.ACCESS -> accessState()
                Page.SIGN_IN -> "Chrome-এর DeepSeek লগইন এই অ্যাপ থেকে যাচাই করা হয় না।"
            }
            main.postDelayed(this,700L)
        }
    }
    private fun px(dp:Int)=(dp*resources.displayMetrics.density).toInt()
    private fun controlsEnabled(): Boolean = MainActivity.isServiceEnabled(
        contentResolver,ComponentName(this,SkydiveWindows::class.java))
    private fun serviceState() = (if (SkydiveWindows.instance != null) "Accessibility: connected"
        else if (controlsEnabled()) "Accessibility: enabled; Android reconnecting"
        else "Accessibility: off") + "\n" + DeepSeekFreeExecutorService.status
    private fun accessState() = if (SkydiveWindows.instance != null) "Accessibility connected"
        else if (controlsEnabled()) "Permission enabled; waiting for Android"
        else "Phone controls need your permission"

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        window.statusBarColor=bg
        window.navigationBarColor=bg
        val screen=ScrollView(this).apply { setBackgroundColor(bg); isFillViewport=true }
        root=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            setPadding(px(22),px(32),px(22),px(22))
        }
        screen.addView(root)
        setContentView(screen)
        page=when {
            !controlsEnabled() -> Page.ACCESS
            !prefs.getBoolean("signed_in_confirmed",false) -> Page.SIGN_IN
            else -> Page.HOME
        }
        draw()
        if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            intent.getStringExtra(Intent.EXTRA_TEXT)?.let { incoming(it) }
        }
    }

    private fun heading(value:String): TextView=TextView(this).apply {
        text=value; textSize=26f; setTextColor(ink)
        setTypeface(typeface,android.graphics.Typeface.BOLD)
        root.addView(this,LinearLayout.LayoutParams(-1,-2).apply {bottomMargin=px(12)})
    }
    private fun note(value:String,size:Float=15f): TextView=TextView(this).apply {
        text=value; textSize=size; setTextColor(muted)
        setPadding(0,px(5),0,px(9))
        root.addView(this)
    }
    private fun button(value:String,primary:Boolean=false,clicked:()->Unit): Button = Button(this).apply {
        text=value
        isAllCaps=false
        textSize=17f
        setTextColor(ink)
        background=GradientDrawable().apply {
            cornerRadius=px(16).toFloat()
            setColor(if(primary) accent else card)
        }
        setOnClickListener {clicked()}
        root.addView(this,LinearLayout.LayoutParams(-1,px(58)).apply{
            topMargin=px(7); bottomMargin=px(6)
        })
    }
    private fun editor(hintText:String,rows:Int):EditText = EditText(this).apply {
        hint=hintText
        setHintTextColor(muted)
        setTextColor(ink)
        background=GradientDrawable().apply{
            cornerRadius=px(12).toFloat()
            setColor(card)
        }
        setPadding(px(14),px(10),px(14),px(10))
        inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        minLines=rows
        root.addView(this,LinearLayout.LayoutParams(-1,-2).apply{topMargin=px(8);bottomMargin=px(8)})
    }
    private fun draw() {
        taskBox?.let { draftTask=it.text.toString() }
        responseBox?.let { draftResponse=it.text.toString() }
        taskBox=null; responseBox=null; statusView=null; previewView=null
        root.removeAllViews()
        heading("DeepSeek Free JARVIS")
        note("DeepSeek-এর সাধারণ ফ্রি চ্যাট · Chrome লগইন · কোনো API Key নয়",13f)
        when(page) {
            Page.ACCESS -> showAccess()
            Page.SIGN_IN -> showSignIn()
            Page.HOME -> showHome()
            Page.ACTIONS -> showActions()
        }
    }

    private fun showAccess() {
        note("ধাপ ১ / ২ — ফোনের অনুমতি",18f)
        note("ফোনের অ্যাপ, ট্যাব, টাচ ও টাইপিং পরিচালনা করতে Android Accessibility অনুমতি প্রয়োজন। এটি শুধু আপনি Settings থেকে চালু করতে পারবেন।")
        statusView=note(accessState())
        button("১. Accessibility Settings খুলুন",true) {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        button("২. Microphone অনুমতি দিন (ভয়েস ইনপুট)") {
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO),82)
            } else Toast.makeText(this,"মাইক্রোফোন অনুমতি চালু আছে",Toast.LENGTH_SHORT).show()
        }
        button("Battery / Autostart Settings") {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                android.net.Uri.parse("package:"+packageName)))
        }
        button("Continue",true) {
            if(controlsEnabled()) {
                page=Page.SIGN_IN
                draw()
            } else Toast.makeText(this,"প্রথমে DeepSeek Free Controls চালু করুন",Toast.LENGTH_LONG).show()
        }
    }
    private fun showSignIn() {
        note("ধাপ ২ / ২ — Chrome-এ DeepSeek সাইন-ইন",18f)
        note("আপনার স্বাভাবিক DeepSeek অ্যাকাউন্ট ব্যবহার করুন। লগইন ও পাসওয়ার্ড শুধু Chrome এবং DeepSeek-এর মধ্যেই থাকবে।")
        button("Chrome দিয়ে DeepSeek খুলুন",true) {openDeepSeek()}
        note("Chrome-এ সাইন-ইন হয়ে গেলে এখানে ফিরে এসে নিচের বোতাম চাপুন। এই অ্যাপ Chrome-এর লগইন অবস্থা পড়তে পারে না।")
        button("আমি Chrome-এ সাইন-ইন করেছি",true) {
            prefs.edit().putBoolean("signed_in_confirmed",true).apply()
            page=Page.HOME;draw()
        }
        button("Accessibility Settings") {startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))}
        statusView=note("Chrome-এর লগইন এই অ্যাপ থেকে যাচাই করা হয় না।",13f)
    }

    private fun showHome() {
        note("আপনার ফোন অ্যাসিস্ট্যান্ট",18f)
        note("Start চাপলে Chrome-এ DeepSeek-এর ফ্রি চ্যাট খুলবে। চাইলে আগে কাজটি লিখে বা বাংলায় বলে দিন।")
        statusView=note(serviceState(),13f)
        note("কাজের স্পিড",14f)
        val speedControl=Spinner(this)
        speedControl.adapter=ArrayAdapter(this,android.R.layout.simple_spinner_dropdown_item,
            JarvisSpeed.entries.map { it.name })
        speedControl.setSelection(JarvisSpeed.from(prefs.getString("speed","FAST")).ordinal)
        speedControl.onItemSelectedListener=object:android.widget.AdapterView.OnItemSelectedListener{
            override fun onNothingSelected(parent:android.widget.AdapterView<*>?){}
            override fun onItemSelected(parent:android.widget.AdapterView<*>?,
                view:android.view.View?,position:Int,id:Long){
                prefs.edit().putString("speed",JarvisSpeed.entries[position].name).apply()
            }
        }
        root.addView(speedControl)
        taskBox=editor("আপনি কী করতে চান? (ঐচ্ছিক)",3).also{it.setText(draftTask)}
        button("🎙️ বাংলায় বলে কাজ লিখুন") {speak()}
        button("▶  START — DeepSeek খুলুন",true) {
            draftTask=taskBox?.text?.toString().orEmpty()
            if(draftTask.isNotBlank()) {
                copyPlanPrompt(draftTask)
                Toast.makeText(this,"কাজের নির্দেশ কপি হয়েছে; DeepSeek-এ Paste করে Send করুন",Toast.LENGTH_LONG).show()
            }
            openDeepSeek()
        }
        button("DeepSeek-এর উত্তর দিয়ে ফোন চালান") {
            draftTask=taskBox?.text?.toString().orEmpty()
            page=Page.ACTIONS;draw()
        }
        button("⚙️ Speed / Settings") {
            draftTask=taskBox?.text?.toString().orEmpty()
            page=Page.ACTIONS;draw()
        }
        note("এখনকার সংস্করণে AI-এর উত্তর থেকে ফোনে কাজ চালাতে আপনাকে উত্তর Share বা Copy করে অনুমোদন দিতে হবে। Start নিজে থেকে DeepSeek-এর উত্তর পড়তে পারে না।",13f)
    }

    private fun showActions() {
        note("ফোন নিয়ন্ত্রণ — আপনার অনুমোদনে",18f)
        note("DeepSeek-এর উত্তরে কাজের JSON থাকলে সেটি Share বা Copy করে এখানে আনুন, তারপর পরীক্ষা করে Run চাপুন।")
        responseBox=editor("""{"actions":[{"type":"home"}]}""",5).also{it.setText(draftResponse)}
        button("Clipboard থেকে DeepSeek উত্তর আনুন") {
            val clip=getSystemService(ClipboardManager::class.java)?.primaryClip
            val value=clip?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty()
            if(value.isNotBlank()){responseBox?.setText(value);draftResponse=value;validate(value)}
            else Toast.makeText(this,"আগে Chrome থেকে DeepSeek-এর উত্তর Copy করুন",Toast.LENGTH_LONG).show()
        }
        button("কাজের ধাপ পরীক্ষা করুন") {validate(responseBox?.text?.toString().orEmpty())}
        previewView=note("এখনো কোনো পরিকল্পনা প্রস্তুত নেই")
        note("কাজের গতি")
        val spin=Spinner(this)
        val speedValues=JarvisSpeed.entries.map{it.name}
        spin.adapter=ArrayAdapter(this,android.R.layout.simple_spinner_dropdown_item,speedValues)
        spin.setSelection(JarvisSpeed.from(prefs.getString("speed","FAST")).ordinal)
        root.addView(spin)
        button("▶ অনুমোদিত ধাপগুলো চালান",true) {
            val value=responseBox?.text?.toString().orEmpty()
            validate(value)
            val chosen=parsedPlan ?:return@button
            if(SkydiveWindows.instance == null) {
                Toast.makeText(this,"Accessibility সংযোগ হয়নি। Settings পরীক্ষা করুন",Toast.LENGTH_LONG).show()
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                return@button
            }
            val mode=spin.selectedItem.toString()
            prefs.edit().putString("speed",mode).apply()
            startForegroundService(Intent(this,DeepSeekFreeExecutorService::class.java)
                .putExtra("plan",chosen).putExtra("speed",mode))
        }
        button("■ কাজ বন্ধ করুন") {
            startService(Intent(this,DeepSeekFreeExecutorService::class.java).setAction("stop"))
        }
        button("← Start স্ক্রিনে ফিরুন") {
            draftResponse=responseBox?.text?.toString().orEmpty()
            page=Page.HOME;draw()
        }
        statusView=note(serviceState(),13f)
    }

    private fun validate(raw:String) {
        parsedPlan=null
        val first=raw.indexOf('{');val last=raw.lastIndexOf('}')
        val json=if(first>=0 && last>first) runCatching{JSONObject(raw.substring(first,last+1))}.getOrNull() else null
        val actions=json?.optJSONArray("actions")
        if(actions==null || actions.length() !in 1..10) {
            previewView?.text="সঠিক JSON-এ ১–১০টি ধাপ থাকতে হবে"
            return
        }
        val valid=setOf("home","back","recent_apps","open_app","tap_label","type_text","swipe","wait")
        for(i in 0 until actions.length()) {
            val item=actions.optJSONObject(i)
            val type=item?.optString("type").orEmpty()
            val ok=when(type) {
                "home","back","recent_apps" -> true
                "open_app" -> item?.optString("package")?.matches(
                    Regex("[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z0-9_]+)+"))==true
                "tap_label" -> (item?.optString("label")?.length ?: 0) in 1..80
                "type_text" -> (item?.optString("text")?.length ?: 0) in 1..1000
                "wait" -> (item?.optLong("ms")?:-1L) in 100L..1500L
                "swipe" -> listOf("from_x","from_y","to_x","to_y").all {
                    val n=item?.optDouble(it,-1.0)?:-1.0
                    n.isFinite() && n in 0.0..1000.0
                }
                else -> false
            }
            if(type !in valid || !ok) {
                previewView?.text="ধাপ "+(i+1)+" অসম্পূর্ণ বা ভুল। Run করা যাবে না।"
                return
            }
        }
        parsedPlan=JSONObject().put("actions",actions).toString()
        previewView?.text="অনুমোদনের আগে প্রতিটি ধাপ দেখুন:\n" +
            (0 until actions.length()).joinToString("\n") {
                (it+1).toString()+". "+actions.getJSONObject(it).toString()
            }
    }

    private fun copyPlanPrompt(goal:String) {
        val prompt = """
আমার Android ফোনে এই কাজ করাতে চাই:
$goal

আপনি শুধু একটি JSON অবজেক্ট দেবেন, ব্যাখ্যা বা Markdown নয়।
উদাহরণ: {"actions":[{"type":"open_app","package":"com.android.settings"},{"type":"wait","ms":500},{"type":"back"}]}
সর্বোচ্চ ১০টি ধাপ। type: home, back, recent_apps, open_app, tap_label,
type_text, swipe, wait। tap_label-এর জন্য label, type_text-এর জন্য text,
swipe-এর জন্য from_x,from_y,to_x,to_y (0..1000), wait-এর জন্য ms (100..1500)।
অজানা অ্যাপ প্যাকেজ, স্ক্রিন লেবেল বা কোঅর্ডিনেট অনুমান করবেন না।
টাকা পাঠানো, পাসওয়ার্ড/OTP লেখা, অনুমতি দেওয়া বা অপরিবর্তনীয় কাজ করবেন না।
অসম্ভব হলে {"actions":[]} দিন।
""".trimIndent()
        getSystemService(ClipboardManager::class.java)
            ?.setPrimaryClip(ClipData.newPlainText("DeepSeek task",prompt))
    }
    private fun openDeepSeek() {
        val uri=android.net.Uri.parse("https://chat.deepseek.com/")
        val web=Intent(Intent.ACTION_VIEW,uri)
        if(packageManager.getLaunchIntentForPackage("com.android.chrome")!=null)web.setPackage("com.android.chrome")
        try{startActivity(web)}catch(_:Exception){
            runCatching{startActivity(Intent(Intent.ACTION_VIEW,uri))}
        }
    }
    private fun speak() {
        try{
            startActivityForResult(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE,"bn-BD"),71)
        }catch(_:Exception){
            Toast.makeText(this,"বাংলা Speech Services পাওয়া যাচ্ছে না",Toast.LENGTH_LONG).show()
        }
    }
    private fun incoming(text:String) {
        draftResponse=text
        page=Page.ACTIONS
        draw()
        responseBox?.setText(text)
        validate(text)
    }
    override fun onNewIntent(newIntent:Intent) {
        super.onNewIntent(newIntent)
        setIntent(newIntent)
        if(newIntent.action==Intent.ACTION_SEND && newIntent.type=="text/plain")
            newIntent.getStringExtra(Intent.EXTRA_TEXT)?.let{incoming(it)}
    }
    override fun onActivityResult(requestCode:Int,resultCode:Int,data:Intent?) {
        super.onActivityResult(requestCode,resultCode,data)
        if(requestCode==71 && resultCode==RESULT_OK) {
            data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let {
                draftTask=it
                page=Page.HOME
                draw()
            }
        }
    }
    override fun onRequestPermissionsResult(code:Int, names:Array<String>, results:IntArray) {
        super.onRequestPermissionsResult(code,names,results)
        if(code==82) {
            Toast.makeText(this,if(results.firstOrNull()==PackageManager.PERMISSION_GRANTED)
                "মাইক্রোফোন অনুমতি দেওয়া হয়েছে" else "ভয়েস ইনপুটের অনুমতি দেওয়া হয়নি",Toast.LENGTH_SHORT).show()
        }
    }
    override fun onResume() {
        super.onResume()
        main.removeCallbacks(renderTick)
        main.post(renderTick)
    }
    override fun onPause() {
        main.removeCallbacks(renderTick)
        super.onPause()
    }
}
