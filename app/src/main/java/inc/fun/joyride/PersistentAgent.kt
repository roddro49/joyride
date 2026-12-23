package inc.`fun`.joyride

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.*
import android.provider.Settings
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.*
import inc.`fun`.joyride.skydive.SkydiveWindows
import org.json.JSONObject
import java.util.Locale

/**
 * API-key-free local, read-only rule agent. Only the user-selected foreground app
 * is inspected. Screen contents are never stored or transmitted.
 */
private const val STORE = "chatgpt_local_agent_v1"
private const val CHANNEL = "persistent_agent"
private const val NOTIFICATION = 1842
private fun Context.memory() = getSharedPreferences(STORE, Context.MODE_PRIVATE)

private data class WatchRule(
    val name: String, val packageName: String, val signal: String,
    val hours: Int, val voice: Boolean
) {
    fun json() = JSONObject().put("name", name).put("package", packageName)
        .put("signal", signal).put("hours", hours).put("voice", voice)
    companion object {
        fun parse(raw: String?): WatchRule? = runCatching {
            val j = JSONObject(raw ?: "")
            WatchRule(j.getString("name"), j.getString("package"),
                j.getString("signal"), j.getInt("hours"), j.getBoolean("voice"))
                .takeIf { it.name.isNotBlank() && it.name.length <= 80 &&
                    it.packageName.matches(Regex("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+")) &&
                    it.signal.isNotBlank() && it.signal.length <= 120 && it.hours in 1..6 }
        }.getOrNull()
    }
}

class PersistentAgentActivity : Activity() {
    private lateinit var name: EditText
    private lateinit var signal: EditText
    private lateinit var apps: Spinner
    private lateinit var hours: Spinner
    private lateinit var voice: CheckBox
    private lateinit var saved: Spinner
    private lateinit var status: TextView
    private var packages = listOf<Pair<String,String>>()
    private var keys = listOf<String>()
    private val main = Handler(Looper.getMainLooper())
    private val refresh = object : Runnable {
        override fun run() {
            status.text = memory().getString("status", "প্রস্তুত") +
                "\nসংকেত সংখ্যা: " + memory().getInt("hits", 0) +
                "\nAccessibility: " + (if (SkydiveWindows.instance != null) "ON" else "OFF")
            main.postDelayed(this, 1000L)
        }
    }
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val p = (16 * resources.displayMetrics.density).toInt()
            setPadding(p,p,p,p)
        }
        setContentView(ScrollView(this).apply { addView(col) })
        fun label(t: String, size: Float = 16f) = TextView(this).apply {
            text = t; textSize = size; col.addView(this)
        }
        fun field(h: String) = EditText(this).apply {
            hint = h; isSingleLine = true; col.addView(this)
        }
        fun button(t: String, action: () -> Unit) = Button(this).apply {
            text = t; setOnClickListener { action() }; col.addView(this)
        }
        label("JARVIS • Persistent Agent", 24f)
        label("স্থানীয় নিয়ম: নির্দিষ্ট অ্যাপের দৃশ্যমান লেখা মিললে জানাবে। অর্ডার বা অন্য আর্থিক কাজ করবে না।")
        name = field("শর্টকাট নাম, যেমন বাজার দেখো")
        label("নিরীক্ষণের অ্যাপ")
        packages = packageManager.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .distinctBy { it.activityInfo.packageName }
            .filter { it.activityInfo.packageName != packageName }
            .map { it.loadLabel(packageManager).toString() to it.activityInfo.packageName }
            .sortedBy { it.first.lowercase() }
        apps = Spinner(this).apply {
            adapter = ArrayAdapter(this@PersistentAgentActivity,
                android.R.layout.simple_spinner_dropdown_item, packages.map { it.first + " (" + it.second + ")" })
            col.addView(this)
        }
        signal = field("দৃশ্যমান সংকেতের হুবহু লেখা")
        label("সর্বোচ্চ সেশনের দৈর্ঘ্য")
        hours = Spinner(this).apply {
            adapter = ArrayAdapter(this@PersistentAgentActivity,
                android.R.layout.simple_spinner_dropdown_item, (1..6).map { "$it ঘণ্টা" })
            setSelection(5); col.addView(this)
        }
        voice = CheckBox(this).apply { text = "সংকেত মিললে স্পিকারে বলুন"; isChecked = true; col.addView(this) }
        button("নিয়ম মেমোরিতে সেভ করুন") {
            val rule = currentRule()
            if (rule != null) {
                val db = rules()
                db.put(rule.name, rule.json())
                if (memory().edit().putString("rules",db.toString()).commit()) {
                    reload(); toast("নিয়ম সেভ হয়েছে")
                } else toast("নিয়ম সেভ হয়নি")
            }
        }
        label("সেভ করা শর্টকাট")
        saved = Spinner(this).also { col.addView(it) }
        reload()
        button("সেভ করা নিয়ম লোড করুন") { selected()?.let(::load) }
        button("▶ বর্তমান নিয়ম চালু করুন") { currentRule()?.let(::start) }
        button("▶ সেভ করা শর্টকাট চালু করুন") { selected()?.let(::start) }
        button("🎤 শর্টকাটের নাম বা বন্ধ বলুন") {
            try {
                startActivityForResult(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE,"bn-BD"), 85)
            } catch (_: Exception) { toast("ফোনের Speech Recognition পাওয়া যায়নি") }
        }
        button("■ থামান") { stopAgent() }
        button("Accessibility Settings") { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        status = label("প্রস্তুত")
        label("ফোন আনলক ও নির্বাচিত অ্যাপ সামনে থাকলে নিরীক্ষণ চলবে। সংকেতের পুরো লেখা মিলতে হবে। স্ক্রিন লক বা অ্যাপ বদলালে অপেক্ষা করবে।")
    }
    private fun rules(): JSONObject = runCatching {
        JSONObject(memory().getString("rules","{}") ?: "{}")
    }.getOrDefault(JSONObject())
    private fun reload() {
        keys = rules().keys().asSequence().sorted().toList()
        saved.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, keys)
    }
    private fun selected(): WatchRule? = WatchRule.parse(rules().optJSONObject(saved.selectedItem?.toString() ?: "")?.toString())
    private fun load(rule: WatchRule) {
        name.setText(rule.name); signal.setText(rule.signal)
        hours.setSelection(rule.hours - 1); voice.isChecked = rule.voice
        val idx = packages.indexOfFirst { it.second == rule.packageName }
        if (idx >= 0) apps.setSelection(idx) else toast("সেভ করা অ্যাপটি পাওয়া যাচ্ছে না")
    }
    private fun currentRule(): WatchRule? {
        val pkg = packages.getOrNull(apps.selectedItemPosition)?.second
        if (pkg == null) { toast("অ্যাপ নির্বাচন করুন"); return null }
        val rule = WatchRule(name.text.toString().trim(),pkg,signal.text.toString().trim(),
            hours.selectedItemPosition + 1,voice.isChecked)
        return WatchRule.parse(rule.json().toString()).also { if(it == null) toast("নাম ও সংকেতের লেখা দিন") }
    }
    private fun start(rule: WatchRule) {
        if (inc.`fun`.joyride.skydive.SkydiveForeground.active != null) { toast("স্থানীয় মনিটর শুরু করার আগে লাইভ সেশন শেষ করুন"); return }
        if (SkydiveWindows.instance == null) { toast("Accessibility চালু করুন"); return }
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 86)
            toast("নোটিফিকেশন অনুমতি দিয়ে আবার চালু করুন"); return
        }
        val launch = packageManager.getLaunchIntentForPackage(rule.packageName)
        if (launch == null) { toast("অ্যাপটি চালু করা যায়নি"); return }
        val ok = memory().edit().putString("active",rule.json().toString())
            .putLong("deadline",System.currentTimeMillis()+rule.hours*3_600_000L)
            .putLong("elapsedDeadline",SystemClock.elapsedRealtime()+rule.hours*3_600_000L)
            .putBoolean("armed",true).putBoolean("matched",false).putInt("hits",0)
            .putString("status","চালু হচ্ছে").commit()
        if (!ok) { toast("মেমোরি সেভ হয়নি"); return }
        try {
            startForegroundService(Intent(this,PersistentAgentService::class.java).setAction("start"))
            startActivity(launch)
        } catch (_: Exception) { stopAgent(); toast("চালু করা যায়নি") }
    }
    private fun stopAgent() {
        memory().edit().putBoolean("armed",false).putString("status","বন্ধ").commit()
        stopService(Intent(this,PersistentAgentService::class.java))
    }
    private fun toast(t: String) = Toast.makeText(this,t,Toast.LENGTH_SHORT).show()
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode,resultCode,data)
        if (requestCode != 85 || resultCode != RESULT_OK) return
        val spoken = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.trim() ?: return
        if (spoken.equals("stop",true) || spoken in listOf("বন্ধ","থামো","থামান","বন্ধ করো")) { stopAgent(); return }
        val all = rules()
        val key = all.keys().asSequence().firstOrNull { it.equals(spoken, ignoreCase = true) }
        val rule = WatchRule.parse(key?.let { all.optJSONObject(it)?.toString() })
        if (rule == null) toast("সেভ করা শর্টকাটের সঙ্গে নাম মেলেনি") else start(rule)
    }
    override fun onResume() { super.onResume(); main.post(refresh) }
    override fun onPause() { main.removeCallbacks(refresh); super.onPause() }
}

class PersistentAgentService : Service() {
    companion object {
        fun isArmed(context: Context): Boolean {
            val p = context.memory()
            return p.getBoolean("armed", false) &&
                p.getLong("deadline", 0L) > System.currentTimeMillis() &&
                p.getLong("elapsedDeadline", 0L) > SystemClock.elapsedRealtime()
        }
    }
    private val main = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var rule: WatchRule? = null
    private var lastStatus = ""
    private val loop = object : Runnable {
        override fun run() {
            val prefs = memory()
            val r = rule
            if (!prefs.getBoolean("armed",false) || r == null ||
                System.currentTimeMillis() >= prefs.getLong("deadline",0L) ||
                SystemClock.elapsedRealtime() >= prefs.getLong("elapsedDeadline",0L)) {
                finish("সেশন শেষ"); return
            }
            if (inc.`fun`.joyride.skydive.SkydiveForeground.active != null) {
                finish("ChatGPT লাইভ সেশন শুরু হয়েছে"); return
            }
            val ax = SkydiveWindows.instance
            val interactive = getSystemService(PowerManager::class.java)?.isInteractive == true
            val locked = getSystemService(KeyguardManager::class.java)?.isKeyguardLocked != false
            if (ax == null || !interactive || locked) {
                update("অপেক্ষা: স্ক্রিন বা Accessibility উপলব্ধ নয়")
            } else {
                val result = runCatching {
                    val root = ax.rootInActiveWindow ?: return@runCatching null
                    if (root.packageName?.toString() != r.packageName) null
                    else match(root,r.signal)
                }.getOrNull()
                if (result == null) update("অপেক্ষা: নির্বাচিত অ্যাপ সামনে নেই")
                else {
                    val before = prefs.getBoolean("matched",false)
                    if (result != before) {
                        val edit = prefs.edit().putBoolean("matched",result)
                        if (result) edit.putInt("hits",prefs.getInt("hits",0)+1)
                        if (edit.commit() && result) alert(r)
                    }
                    update(if(result) "সংকেত মিলেছে: " + r.name else "নিরীক্ষণ চলছে: " + r.name)
                }
            }
            main.postDelayed(this, if (ax != null && interactive && !locked) 750L else 2500L)
        }
    }
    override fun onBind(intent: Intent?) = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "stop") { finish("বন্ধ"); return START_NOT_STICKY }
        val p = memory()
        rule = WatchRule.parse(p.getString("active",null))
        if (!p.getBoolean("armed",false) || rule == null ||
            p.getLong("deadline",0L) <= System.currentTimeMillis() ||
            p.getLong("elapsedDeadline",0L) <= SystemClock.elapsedRealtime()) {
            finish("সেশন শেষ"); return START_NOT_STICKY
        }
        try {
            val nm = getSystemService(NotificationManager::class.java)!!
            nm.createNotificationChannel(NotificationChannel(CHANNEL,"JARVIS Agent",NotificationManager.IMPORTANCE_LOW))
            nm.createNotificationChannel(NotificationChannel("agent_signals","JARVIS Signals",NotificationManager.IMPORTANCE_HIGH))
            val n = notification("নিরীক্ষণ শুরু")
            if (Build.VERSION.SDK_INT >= 34) startForeground(NOTIFICATION,n,ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            else startForeground(NOTIFICATION,n)
            if (rule?.voice == true && tts == null) {
                tts = TextToSpeech(this) { code ->
                    main.post {
                        ttsReady = code == TextToSpeech.SUCCESS &&
                            (tts?.setLanguage(Locale.forLanguageTag("bn-BD")) ?: -2) >= 0
                    }
                }
            }
            main.removeCallbacks(loop); main.post(loop)
        } catch (_: Exception) { finish("সার্ভিস চালু হয়নি"); return START_NOT_STICKY }
        return START_STICKY
    }
    private fun notification(t: String): Notification {
        val stop = PendingIntent.getService(this,1,Intent(this,javaClass).setAction("stop"),PendingIntent.FLAG_IMMUTABLE)
        val show = PendingIntent.getActivity(this,2,Intent(this,PersistentAgentActivity::class.java),PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this,CHANNEL).setSmallIcon(R.drawable.notification_cursor)
            .setContentTitle("JARVIS • Agent").setContentText(t).setContentIntent(show)
            .setOngoing(true).addAction(Notification.Action.Builder(null,"Stop",stop).build()).build()
    }
    private fun update(s: String) {
        if (lastStatus == s) return
        lastStatus = s
        memory().edit().putString("status",s).apply()
        runCatching { getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION,notification(s)) }
    }
    private fun alert(r: WatchRule) {
        val msg = "আপনার সেভ করা সংকেত মিলেছে: " + r.name
        val n = Notification.Builder(this,"agent_signals").setSmallIcon(R.drawable.notification_cursor)
            .setContentTitle("JARVIS সংকেত").setContentText(msg).setAutoCancel(true).build()
        runCatching { getSystemService(NotificationManager::class.java)?.notify(1843,n) }
        if (r.voice && ttsReady) tts?.speak(msg,TextToSpeech.QUEUE_FLUSH,null,"signal")
    }
    private fun match(root: AccessibilityNodeInfo, needle: String): Boolean {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0
        while (queue.isNotEmpty() && visited++ < 400) {
            val n = queue.removeFirst()
            if (n.isPassword || n.isEditable) continue
            if (n.isVisibleToUser && (n.text?.toString()?.trim()?.equals(needle,true) == true ||
                n.contentDescription?.toString()?.trim()?.equals(needle,true) == true)) return true
            for (i in 0 until minOf(n.childCount,40)) n.getChild(i)?.let(queue::addLast)
        }
        return false
    }
    private fun finish(message: String) {
        memory().edit().putBoolean("armed",false).putString("status",message).commit()
        main.removeCallbacks(loop); stopForeground(STOP_FOREGROUND_REMOVE); stopSelf()
    }
    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        tts?.stop(); tts?.shutdown(); tts = null
        super.onDestroy()
    }
}
