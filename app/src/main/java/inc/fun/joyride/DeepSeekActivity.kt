package inc.\`fun\`.joyride

import android.Manifest
import android.app.Activity
import android.content.*
import android.content.pm.PackageManager
import android.os.*
import android.provider.Settings
import android.text.InputType
import android.widget.*
import inc.\`fun\`.joyride.skydive.SkydiveWindows

/** Standalone DeepSeek-branded launcher. This is not the OpenAI Joyride Start mode. */
class DeepSeekActivity : Activity() {
    private lateinit var inputKey: EditText
    private lateinit var inputText: EditText
    private lateinit var statusView: TextView
    private lateinit var conversationView: TextView
    private lateinit var checkboxControls: CheckBox
    private lateinit var checkboxHandsFree: CheckBox
    private lateinit var chooseSpeed: Spinner
    private lateinit var chooseModel: Spinner
    private lateinit var startButton: Button
    private lateinit var listenButton: Button
    private lateinit var sendButton: Button
    private lateinit var nameField: EditText
    private lateinit var stepsField: EditText
    private lateinit var macroInfo: TextView
    private val main = Handler(Looper.getMainLooper())
    private val prefs by lazy { getSharedPreferences("deepseek_settings", MODE_PRIVATE) }
    private val macros by lazy { JarvisShortcuts(this) }
    private val update = object: Runnable {
        override fun run() {
            val agent = DeepSeekAgentService.active
            val accessibility = when {
                SkydiveWindows.instance != null -> "Accessibility: connected ✅"
                MainActivity.isServiceEnabled(contentResolver,ComponentName(this@DeepSeekActivity,SkydiveWindows::class.java))
                    -> "Accessibility: enabled; Android service not connected"
                else -> "Accessibility: disabled"
            }
            statusView.text = DeepSeekAgentService.status + "\n" + accessibility
            conversationView.text = DeepSeekAgentService.transcript
            startButton.isEnabled = agent == null
            listenButton.isEnabled = agent != null
            sendButton.isEnabled = agent != null
            checkboxControls.isEnabled = agent == null
            chooseModel.isEnabled = agent == null
            main.postDelayed(this,500)
        }
    }
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val p = (16*resources.displayMetrics.density).toInt()
            setPadding(p,p,p,p)
        }
        setContentView(ScrollView(this).apply { addView(root) })
        fun label(text: String,size: Float = 15f): TextView =
            TextView(this).apply { this.text=text; textSize=size; root.addView(this) }
        fun button(text: String,action: () -> Unit): Button =
            Button(this).apply { this.text=text; setOnClickListener { action() }; root.addView(this) }

        label("DeepSeek JARVIS",26f)
        label("বাংলা ভয়েস + DeepSeek AI + ফোন নিয়ন্ত্রণ। আলাদা DeepSeek API Key লাগবে; এটি ChatGPT বা DeepSeek অ্যাপের লগইন নয়।")
        inputKey = EditText(this).apply {
            hint = "DeepSeek API Key"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            isSaveEnabled = false
            root.addView(this)
        }
        label("DeepSeek Model")
        val models = listOf("deepseek-flash","deepseek-v4-pro")
        chooseModel = Spinner(this).apply {
            adapter = ArrayAdapter(this@DeepSeekActivity,android.R.layout.simple_spinner_dropdown_item,models)
            setSelection(if (prefs.getString("model","deepseek-flash") == "deepseek-v4-pro") 1 else 0)
            root.addView(this)
        }
        label("Response speed — Slow / Normal / Fast / Max")
        chooseSpeed = Spinner(this).apply {
            adapter = ArrayAdapter(this@DeepSeekActivity,android.R.layout.simple_spinner_dropdown_item,JarvisSpeed.entries.map { it.name })
            setSelection(JarvisSpeed.from(prefs.getString("speed","FAST")).ordinal)
            onItemSelectedListener = object: android.widget.AdapterView.OnItemSelectedListener {
                override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
                override fun onItemSelected(parent: android.widget.AdapterView<*>?,v: android.view.View?,pos:Int,id:Long) {
                    val mode=JarvisSpeed.entries[pos]
                    prefs.edit().putString("speed",mode.name).apply()
                    DeepSeekAgentService.active?.setSpeed(mode)
                }
            }
            root.addView(this)
        }
        checkboxControls = CheckBox(this).apply {
            text="Enable phone Accessibility tools, tabs, typing, multi-touch"
            isChecked=prefs.getBoolean("controls",true)
            setOnCheckedChangeListener { _,v-> prefs.edit().putBoolean("controls",v).apply() }
            root.addView(this)
        }
        checkboxHandsFree = CheckBox(this).apply {
            text="Auto-listen again after each answer (experimental)"
            isChecked=prefs.getBoolean("hands_free",false)
            setOnCheckedChangeListener { _,v->
                prefs.edit().putBoolean("hands_free",v).apply()
                DeepSeekAgentService.active?.setAutoListen(v)
            }
            root.addView(this)
        }
        button("Accessibility Settings") { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        button("DeepSeek App Settings") {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                android.net.Uri.parse("package:" + packageName)))
        }
        button("Battery Optimization Settings") {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
        startButton=button("Start DeepSeek JARVIS") { begin() }
        listenButton=button("🎙️ Listen to my command") {
            DeepSeekAgentService.active?.listen()
        }
        button("Stop DeepSeek JARVIS") { DeepSeekAgentService.active?.stopAgent("আপনি বন্ধ করেছেন") }
        statusView=label("Ready")
        inputText=EditText(this).apply { hint="এখানে বাংলায় লিখুন"; root.addView(this) }
        sendButton=button("Send to DeepSeek") {
            val text=inputText.text.toString()
            if(DeepSeekAgentService.active?.submit(text)==true) inputText.text.clear()
            else Toast.makeText(this,"Start করুন বা আগের উত্তর শেষ হতে দিন",Toast.LENGTH_SHORT).show()
        }
        label("One-word shortcuts (up to 5 steps)")
        nameField=EditText(this).apply {hint="নাম, যেমন: প্রস্তুত";root.addView(this)}
        stepsField=EditText(this).apply {
            hint="home; open:com.android.settings; wait:400; back"
            inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines=2;root.addView(this)
        }
        button("Save shortcut") {
            macroInfo.text=macros.save(nameField.text.toString(),stepsField.text.toString())
        }
        macroInfo=label("Saved shortcuts: " + macros.list().joinToString(", "))
        button("Show saved shortcuts") {
            macroInfo.text=macros.list().joinToString(", ").ifBlank { "No shortcuts saved" }
        }
        label("DeepSeek API উত্তর বাংলায়। বাংলা ভয়েসের জন্য Android Speech Services ও Bengali TTS voice দরকার। এই সংস্করণে সীমিত, পরীক্ষামূলক অটো-লিসেনিং।")
        conversationView=label("")
    }
    private fun begin() {
        if (inputKey.text.isBlank()) { inputKey.error="DeepSeek API Key দিন";return }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO),33);return
        }
        if (android.os.Build.VERSION.SDK_INT>=33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED &&
            !prefs.getBoolean("notification_asked",false)) {
            prefs.edit().putBoolean("notification_asked",true).apply()
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS),34)
            return
        }
        val service=Intent(this,DeepSeekAgentService::class.java)
            .putExtra("key",inputKey.text.toString().trim())
            .putExtra("model",chooseModel.selectedItem.toString())
            .putExtra("speed",chooseSpeed.selectedItem.toString())
            .putExtra("controls",checkboxControls.isChecked)
            .putExtra("auto_listen",checkboxHandsFree.isChecked)
        prefs.edit().putString("model",chooseModel.selectedItem.toString()).apply()
        inputKey.text.clear()
        startForegroundService(service)
    }
    override fun onRequestPermissionsResult(code:Int,perms:Array<String>,grants:IntArray) {
        super.onRequestPermissionsResult(code,perms,grants)
        if (code==33 && checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED) begin()
        else if (code==34) begin()
    }
    override fun onResume() { super.onResume(); main.post(update) }
    override fun onPause() { main.removeCallbacks(update); super.onPause() }
}
