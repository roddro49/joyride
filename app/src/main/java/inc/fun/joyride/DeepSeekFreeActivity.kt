package inc.`fun`.joyride

import android.Manifest
import android.app.Activity
import android.content.*
import android.content.pm.PackageManager
import android.os.*
import android.provider.Settings
import android.speech.RecognizerIntent
import android.text.InputType
import android.widget.*
import org.json.JSONObject

/** Free official DeepSeek chat + manual approved Android action bridge. */
class DeepSeekFreeActivity : Activity() {
    private lateinit var task: EditText
    private lateinit var result: EditText
    private lateinit var status: TextView
    private lateinit var preview: TextView
    private lateinit var speed: Spinner
    private var plan: String? = null
    private val main = Handler(Looper.getMainLooper())
    private val render = object : Runnable {
        override fun run() {
            val connected = inc.`fun`.joyride.skydive.SkydiveWindows.instance != null
            status.text = (if(connected) "Accessibility: connected" else "Accessibility: check Settings") +
                "\n" + DeepSeekFreeExecutorService.status
            main.postDelayed(this,500L)
        }
    }
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val column = LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            val px=(16*resources.displayMetrics.density).toInt()
            setPadding(px,px,px,px)
        }
        setContentView(ScrollView(this).apply { addView(column) })
        fun label(value:String,size:Float=15f) = TextView(this).apply {
            text=value; textSize=size; column.addView(this)
        }
        fun button(value:String,clicked:()->Unit) = Button(this).apply {
            text=value; setOnClickListener { clicked() }; column.addView(this)
        }
        label("DeepSeek Free JARVIS",26f)
        button("JARVIS • দীর্ঘমেয়াদি এজেন্ট") { startActivity(Intent(this,PersistentAgentActivity::class.java)) }
        label("ফ্রি DeepSeek চ্যাটে Chrome দিয়ে লগইন। কোনো API Key বা ক্রেডিট প্রয়োজন নেই। তবে AI-এর JSON উত্তর Copy করে এখানে চালু করতে হবে।")
        label("১. আপনার কাজ")
        task=EditText(this).apply {
            hint="যেমন: Settings খুলে Wi-Fi পেজে যাও, তারপর ফিরে আসো"
            inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines=3;column.addView(this)
        }
        button("🎤 বাংলায় নির্দেশ বলুন") {
            try {
                startActivityForResult(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE,"bn-BD"),71)
            } catch (_:Exception) { Toast.makeText(this,"Speech Services উপলব্ধ নয়",Toast.LENGTH_LONG).show() }
        }
        button("১. প্রশ্ন কপি করে DeepSeek খুলুন") {
            val goal=task.text.toString().trim()
            if(goal.isEmpty()) {task.error="কাজ লিখুন";return@button}
            val prompt = """
তুমি Android ফোনের UI assistant-এর পরিকল্পনাকারী। আমার নির্দেশ: 
$goal
উপলব্ধ অ্যাপের প্যাকেজ:
""" + installedApps() + """
তুমি শুধু একটি JSON দেবে, কোনো Markdown বা ব্যাখ্যা নয়:
{"actions":[{"type":"open_app","package":"com.android.settings"},{"type":"wait","ms":500},{"type":"back"}]}
সর্বোচ্চ ১০টি ধাপ। অনুমোদিত type: home, back, recent_apps, open_app, tap_label,
type_text, swipe, wait।
tap_label-এর জন্য "label" (স্ক্রিনের হুবহু লেখা), type_text-এর জন্য "text",
swipe-এর জন্য from_x,from_y,to_x,to_y (0..1000), wait-এর জন্য ms (100..1500)।
অজানা package, button label বা coordinates অনুমান করবে না। পাসওয়ার্ড, OTP, 
আর্থিক লেনদেন, মেসেজ পাঠানো, অনুমতি দেওয়ার অ্যাকশন দেবে না।
অসম্ভব হলে {"actions":[]} দেবে।
"""
            getSystemService(ClipboardManager::class.java)
                ?.setPrimaryClip(ClipData.newPlainText("DeepSeek task",prompt.trim()))
            Toast.makeText(this,"প্রশ্ন কপি হয়েছে। DeepSeek-এ Paste করে Send করুন",Toast.LENGTH_LONG).show()
            openDeepSeek()
        }
        button("শুধু Chrome-এ DeepSeek খুলুন") {openDeepSeek()}
        label("২. DeepSeek-এর JSON উত্তর Copy করুন, এখানে ফিরে আসুন।")
        result=EditText(this).apply {
            hint="""{"actions":[{"type":"home"}]}"""
            minLines=5;inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            column.addView(this)
        }
        button("DeepSeek-এর কপি করা উত্তর আনুন") {
            val clip=getSystemService(ClipboardManager::class.java)?.primaryClip
            val text=clip?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty()
            if(text.isBlank()) Toast.makeText(this,"আগে DeepSeek-এর উত্তর Copy করুন",Toast.LENGTH_LONG).show()
            else {result.setText(text);validate(text)}
        }
        button("JSON পরীক্ষা করুন") {validate(result.text.toString())}
        preview=label("কোনো ধাপ প্রস্তুত নেই")
        label("৩. কাজ চালানোর স্পিড")
        speed=Spinner(this).apply {
            adapter=ArrayAdapter(this@DeepSeekFreeActivity,android.R.layout.simple_spinner_dropdown_item,
                JarvisSpeed.entries.map { it.name })
            setSelection(JarvisSpeed.FAST.ordinal)
            column.addView(this)
        }
        button("▶ অনুমোদিত ধাপগুলো ফোনে চালান") {
            validate(result.text.toString())
            val chosen=plan ?: return@button
            if(inc.`fun`.joyride.skydive.SkydiveWindows.instance == null) {
                Toast.makeText(this,"Accessibility চালু করুন",Toast.LENGTH_LONG).show()
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                return@button
            }
            startForegroundService(Intent(this,DeepSeekFreeExecutorService::class.java)
                .putExtra("plan",chosen).putExtra("speed",speed.selectedItem.toString()))
        }
        button("■ কাজ থামান") {
            startService(Intent(this,DeepSeekFreeExecutorService::class.java).setAction("stop"))
        }
        button("Accessibility Settings") {startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))}
        button("App battery settings") {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                android.net.Uri.parse("package:" + packageName)))
        }
        status=label("প্রস্তুত")
        label("সীমাবদ্ধতা: এই প্রথম সংস্করণ AI-এর উত্তর স্বয়ংক্রিয়ভাবে পড়ে না; Copy → Preview → Run করতে হবে।")
        if(intent?.action==Intent.ACTION_SEND && intent?.type=="text/plain")
            intent.getStringExtra(Intent.EXTRA_TEXT)?.let {result.setText(it);validate(it)}
    }
    private fun installedApps():String {
        val packages=packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER),0)
        return packages.distinctBy {it.activityInfo.packageName}.take(60)
            .joinToString("\n") {
                it.loadLabel(packageManager).toString().take(35)+":"+it.activityInfo.packageName
            }.take(4500)
    }
    private fun validate(raw:String) {
        plan=null
        val first=raw.indexOf('{')
        val last=raw.lastIndexOf('}')
        val obj=if(first>=0 && last>first) runCatching {
            JSONObject(raw.substring(first,last+1))
        }.getOrNull() else null
        val steps=obj?.optJSONArray("actions")
        if(steps==null || steps.length() !in 1..10) {
            preview.text="সঠিক JSON দিন (১–১০টি ধাপ)";return
        }
        val types=setOf("home","back","recent_apps","open_app","tap_label","type_text","swipe","wait")
        if((0 until steps.length()).any {steps.optJSONObject(it)?.optString("type") !in types}) {
            preview.text="অজানা অ্যাকশন রয়েছে";return
        }
        plan=JSONObject().put("actions",steps).toString()
        preview.text="অনুমতি দেওয়ার আগে দেখুন:\n" +
            (0 until steps.length()).joinToString("\n") {
                (it+1).toString()+". "+steps.getJSONObject(it).toString()
            }
    }
    private fun openDeepSeek() {
        val uri=android.net.Uri.parse("https://chat.deepseek.com/")
        val intent=Intent(Intent.ACTION_VIEW,uri)
        if(packageManager.getLaunchIntentForPackage("com.android.chrome")!=null)
            intent.setPackage("com.android.chrome")
        try {startActivity(intent)}
        catch (_:Exception) {startActivity(Intent(Intent.ACTION_VIEW,uri))}
    }
    override fun onActivityResult(code:Int,resultCode:Int,data:Intent?) {
        super.onActivityResult(code,resultCode,data)
        if(code==71 && resultCode==RESULT_OK)
            data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let {
                task.setText(it)
            }
    }
    override fun onResume(){super.onResume();main.post(render)}
    override fun onPause(){main.removeCallbacks(render);super.onPause()}
}
