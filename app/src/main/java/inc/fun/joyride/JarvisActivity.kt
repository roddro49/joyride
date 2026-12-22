package inc.`fun`.joyride

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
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
    private lateinit var controls: CheckBox
    private lateinit var start: Button
    private lateinit var send: Button
    private val main = Handler(Looper.getMainLooper())
    private val render = object : Runnable {
        override fun run() {
            val service = JarvisVoiceService.active
            status.text = JarvisVoiceService.status + "\n" +
                if (SkydiveWindows.instance != null) "Accessibility: connected" else "Accessibility: disconnected"
            transcript.text = JarvisVoiceService.transcript
            start.isEnabled = service == null
            send.isEnabled = service?.ready == true
            controls.isEnabled = service == null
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
        label("Talk or type in Bangla. Audio and requested screen context go to OpenAI. API usage is billed separately. Use a restricted project key; it is kept in memory for this session only.")
        key = EditText(this).apply {
            hint = "OpenAI API key"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            isSaveEnabled = false
            column.addView(this)
        }
        controls = CheckBox(this).apply {
            text = "Allow phone controls for this session"
            isChecked = false
            column.addView(this)
        }
        button("Accessibility settings") { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        start = button("Start live conversation") { begin() }
        button("Stop live conversation") { JarvisVoiceService.active?.stopSession("Stopped") }
        status = label("Ready")
        command = EditText(this).apply { hint = "Type a message"; column.addView(this) }
        send = button("Send text") {
            val value = command.text.toString().trim()
            if (JarvisVoiceService.active?.sendText(value) == true) command.text.clear()
        }
        transcript = label("")
    }

    private fun begin() {
        if (SkydiveForeground.active != null) {
            Toast.makeText(this, "Stop the original Joyride session first", Toast.LENGTH_LONG).show()
            return
        }
        if (key.text.isBlank()) { key.error = "Enter your API key"; return }
        if (controls.isChecked && SkydiveWindows.instance == null) {
            Toast.makeText(this, "Enable Joyride Controls first", Toast.LENGTH_LONG).show()
            return
        }
        val missing = listOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS)
            .filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) {
            requestPermissions(missing.toTypedArray(), 51)
            return
        }
        val intent = Intent(this, JarvisVoiceService::class.java)
            .putExtra("key", key.text.toString().trim()).putExtra("controls", controls.isChecked)
        key.text.clear()
        startForegroundService(intent)
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<String>, grants: IntArray) {
        super.onRequestPermissionsResult(code, permissions, grants)
        if (code == 51 && grants.isNotEmpty() && grants.all { it == PackageManager.PERMISSION_GRANTED }) begin()
    }
    override fun onResume() { super.onResume(); main.removeCallbacks(render); main.post(render) }
    override fun onPause() { main.removeCallbacks(render); super.onPause() }
}
