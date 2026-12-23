package inc.`fun`.joyride

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.ComponentName
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.text.InputType
import android.view.WindowManager
import android.widget.*
import inc.`fun`.joyride.skydive.SkydiveWindows
import inc.`fun`.joyride.skydive.SkydiveForeground

/** Independent API mode. No ChatGPT account credentials or API key are saved. */
class JarvisActivity : Activity() {
    private lateinit var key: EditText
    private lateinit var command: EditText
    private lateinit var status: TextView
    private lateinit var transcript: TextView
    private lateinit var integrationStatus: TextView
    private lateinit var controls: CheckBox
    private lateinit var shortcutName: EditText
    private lateinit var shortcutSteps: EditText
    private lateinit var shortcutInfo: TextView
    private lateinit var speedMode: Spinner
    private lateinit var start: Button
    private lateinit var send: Button
    private val main = Handler(Looper.getMainLooper())
    private var lastIntegrationRefresh = 0L
    private val prefs by lazy { getSharedPreferences("jarvis_settings", MODE_PRIVATE) }
    private var waitingUntil = 0L
    private val rebind = Runnable { continueStart() }
    private fun enabledInSettings() = MainActivity.isServiceEnabled(contentResolver,
        ComponentName(this, SkydiveWindows::class.java))
    private val render = object : Runnable {
        override fun run() {
            val service = JarvisVoiceService.active
            val access = when {
                SkydiveWindows.instance != null -> "Accessibility: connected"
                waitingUntil != 0L -> "Accessibility: waiting for Android to reconnect"
                enabledInSettings() -> "Accessibility: enabled, not connected"
                else -> "Accessibility: disabled"
            }
            status.text = JarvisVoiceService.status + "\n" + (service?.controlsStatus ?: access)
            transcript.text = JarvisVoiceService.transcript
            val now = SystemClock.uptimeMillis()
            if (now - lastIntegrationRefresh >= 2_000L || lastIntegrationRefresh == 0L) {
                lastIntegrationRefresh = now
                integrationStatus.text = JarvisIntegrations.shizukuStatus() + "\n" +
                    if (JarvisIntegrations.installed(this@JarvisActivity, "com.termux"))
                        "Termux: installed" else "Termux: not installed"
            }
            start.isEnabled = service == null && waitingUntil == 0L
            send.isEnabled = service?.ready == true
            controls.isEnabled = service == null && waitingUntil == 0L
            main.postDelayed(this, 400)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val p = (20 * resources.displayMetrics.density).toInt()
            setPadding(p,p,p,p)
        }
        setContentView(ScrollView(this).apply { addView(column) })
        fun label(s: String) = TextView(this).apply { text = s; textSize = 16f; column.addView(this) }
        fun button(s: String, action: () -> Unit) = Button(this).apply {
            text = s; setOnClickListener { action() }; column.addView(this)
        }
        label("JARVIS Live — experimental API mode")
        label("Speed profile (applies to new and active sessions)")
        speedMode = Spinner(this).apply {
            val names = JarvisSpeed.entries.map { it.name }
            adapter = ArrayAdapter(this@JarvisActivity, android.R.layout.simple_spinner_dropdown_item, names)
            setSelection(JarvisSpeed.from(prefs.getString("speed", "NORMAL")).ordinal)
            onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
                override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
                override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: android.view.View?, position: Int, id: Long) {
                    val chosen = JarvisSpeed.entries[position]
                    prefs.edit().putString("speed", chosen.name).apply()
                    JarvisVoiceService.active?.changeSpeed(chosen)
                }
            }
            column.addView(this)
        }
        label("Talk or type in Bangla. Audio and requested screen context go to OpenAI. API usage is billed separately. Use a restricted project key; it is kept in memory for this session only.")
        key = EditText(this).apply {
            hint = "OpenAI API key"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            isSaveEnabled = false
            column.addView(this)
        }
        controls = CheckBox(this).apply {
            text = "Enable phone controls when I press Start (remember choice)"
            isChecked = prefs.getBoolean("phone_controls", false)
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean("phone_controls", checked).apply()
            }
            column.addView(this)
        }
        button("Accessibility settings") { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        button("Battery optimization settings") {
            runCatching { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
                .onFailure { Toast.makeText(this, "Open battery settings from Android Settings", Toast.LENGTH_LONG).show() }
        }
        button("JARVIS app settings") {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                android.net.Uri.parse("package:" + packageName)))
        }
        integrationStatus = label("Checking optional integrations…")
        button("Open Shizuku") { openIntegration("moe.shizuku.privileged.api") }
        button("Authorize Shizuku diagnostics") {
            Toast.makeText(this, JarvisIntegrations.requestShizukuPermission(), Toast.LENGTH_LONG).show()
        }
        button("Open Termux") { openIntegration("com.termux") }
        label("Fast shortcuts — say one name to run up to five steps.")
        shortcutName = EditText(this).apply {
            hint = "Shortcut name, e.g. কাজ"
            column.addView(this)
        }
        shortcutSteps = EditText(this).apply {
            hint = "home; open:com.android.settings; wait:500; tap:Wi-Fi"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 2
            column.addView(this)
        }
        shortcutInfo = label("Commands: home, back, open:package, tap:exact label, scroll:forward/backward, wait:100–1500")
        button("Save shortcut") {
            val result = JarvisShortcuts(this).save(shortcutName.text.toString(), shortcutSteps.text.toString())
            shortcutInfo.text = result + "\\n" + JarvisShortcuts(this).list().joinToString(", ")
        }
        button("Run shortcut now") {
            val name = shortcutName.text.toString().trim()
            val voice = JarvisVoiceService.active
            if (voice == null || !voice.runShortcut(name))
                shortcutInfo.text = "Start JARVIS Live with phone controls enabled first."
        }
        button("Show saved shortcuts") {
            shortcutInfo.text = JarvisShortcuts(this).list().joinToString(", ").ifBlank { "No shortcuts saved." }
        }
        label("Game controller: 0–1000 coordinates. Three fingers can move, aim and fire together.")
        val gamePoints = EditText(this).apply {
            hint = "x,y,toX,toY ; x,y,toX,toY ; x,y"
            column.addView(this)
        }
        button("Game touch burst (use only with JARVIS Live running)") {
            val raw = gamePoints.text.toString().split(';').map { it.trim() }.filter { it.isNotEmpty() }
            val pts = raw.mapNotNull { part ->
                val v = part.split(',').mapNotNull { it.trim().toFloatOrNull() }
                if (v.size == 2) JarvisGameTouch.Point(v[0], v[1])
                else if (v.size == 4) JarvisGameTouch.Point(v[0], v[1], v[2], v[3])
                else null
            }
            val service = JarvisVoiceService.active
            if (pts.size != raw.size || service == null || !service.runGameDemo(pts))
                Toast.makeText(this, "Start JARVIS Live and enter 1–5 valid points.", Toast.LENGTH_LONG).show()
        }
        start = button("Start live conversation") { begin() }
        button("Stop live conversation") { cancelWait(); JarvisVoiceService.active?.stopSession("Stopped") }
        status = label("Ready")
        command = EditText(this).apply { hint = "Type a message"; column.addView(this) }
        send = button("Send text") {
            val value = command.text.toString().trim()
            if (JarvisVoiceService.active?.sendText(value) == true) command.text.clear()
        }
        transcript = label("")
    }

    private fun openIntegration(pkg: String) {
        val launch = packageManager.getLaunchIntentForPackage(pkg)
        if (launch != null) startActivity(launch)
        else Toast.makeText(this, "App not installed", Toast.LENGTH_SHORT).show()
    }

    private fun begin() {
        if (SkydiveForeground.active != null) {
            Toast.makeText(this, "Stop the original Joyride session first", Toast.LENGTH_LONG).show()
            return
        }
        if (key.text.isBlank()) { key.error = "Enter your API key"; return }
        waitingUntil = SystemClock.uptimeMillis() + 12_000L
        continueStart()
    }

    private fun cancelWait() {
        waitingUntil = 0L
        main.removeCallbacks(rebind)
    }

    private fun continueStart() {
        if (waitingUntil == 0L) return
        if (controls.isChecked && SkydiveWindows.instance == null) {
            if (enabledInSettings() && SystemClock.uptimeMillis() < waitingUntil) {
                main.removeCallbacks(rebind)
                main.postDelayed(rebind, 500L)
                return
            }
            // Voice may start while an already-authorized service reconnects.
            // A disabled permission remains disabled; never turn it back on ourselves.
            if (!enabledInSettings()) {
                Toast.makeText(this, "Phone controls are disabled. Voice will start without them.", Toast.LENGTH_LONG).show()
            }
        }
        cancelWait()
        val missing = listOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS)
            .filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) {
            requestPermissions(missing.toTypedArray(), 51)
            return
        }
        val intent = Intent(this, JarvisVoiceService::class.java)
            .putExtra("key", key.text.toString().trim())
            .putExtra("controls", controls.isChecked && enabledInSettings())
        key.text.clear()
        startForegroundService(intent)
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<String>, grants: IntArray) {
        super.onRequestPermissionsResult(code, permissions, grants)
        if (code == 51 && grants.isNotEmpty() && grants.all { it == PackageManager.PERMISSION_GRANTED }) begin()
    }
    override fun onResume() { super.onResume(); main.removeCallbacks(render); main.post(render) }
    override fun onPause() { cancelWait(); main.removeCallbacks(render); super.onPause() }
}
