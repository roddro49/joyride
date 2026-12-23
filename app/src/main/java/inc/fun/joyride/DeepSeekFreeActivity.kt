package inc.`fun`.joyride

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.*
import android.content.pm.PackageManager
import android.os.*
import android.provider.Settings
import android.speech.RecognizerIntent
import android.view.View
import android.widget.*
import inc.`fun`.joyride.art.HomeView
import inc.`fun`.joyride.art.SetupView
import inc.`fun`.joyride.skydive.SkydiveWindows

/**
 * Mirrors Joyride's original permission > Chrome sign-in > large Start flow.
 * The Chrome sign-in is user-confirmed only; Android cannot verify its cookies.
 */
class DeepSeekFreeActivity : Activity() {
    private enum class Page { ACCESS, SIGN_IN, HOME }
    private val prefs by lazy {getSharedPreferences("deepseek_free_bridge_ui",MODE_PRIVATE)}
    private val main=Handler(Looper.getMainLooper())
    private lateinit var holder:FrameLayout
    private var page=Page.ACCESS
    private var pendingLaunch=false
    private var speed=JarvisSpeed.FAST
    private val heartbeat=object:Runnable {
        override fun run() {
            if(page==Page.ACCESS && controlsEnabled()){
                page=Page.SIGN_IN;draw()
            }else if(page==Page.HOME)refreshHome()
            main.postDelayed(this,600L)
        }
    }
    private fun controlsEnabled()=MainActivity.isServiceEnabled(
        contentResolver,ComponentName(this,SkydiveWindows::class.java))
    private fun live()=DeepSeekFreeVoiceService.active!=null

    override fun onCreate(savedState:Bundle?) {
        super.onCreate(savedState)
        speed=JarvisSpeed.from(prefs.getString("speed","FAST"))
        holder=FrameLayout(this)
        setContentView(holder)
        page=when {
            !controlsEnabled()->Page.ACCESS
            !prefs.getBoolean("signed_in_confirmed",false)->Page.SIGN_IN
            else->Page.HOME
        }
        draw()
        if(intent?.action==Intent.ACTION_SEND && intent.type=="text/plain"){
            intent.getStringExtra(Intent.EXTRA_TEXT)?.let{incoming(it)}
        }
    }
    private fun draw(){
        holder.removeAllViews()
        val view:View=when(page){
            Page.ACCESS->SetupView(this,true,{},{
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            },{
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    android.net.Uri.parse("package:"+packageName)))
            }).apply {
                show("DeepSeek JARVIS","ফোনে ট্যাপ, টাইপ, স্ক্রল ও অ্যাপ বদলাতে DeepSeek Free Controls অনুমতি দিন।",
                    "Enable phone access",canSkip=true)
            }
            Page.SIGN_IN->SetupView(this,false,{},{
                openDeepSeek()
            },{
                if(controlsEnabled()) {page=Page.HOME;draw()}
            }).apply {
                show("Powered by DeepSeek","Chrome-এ আপনার সাধারণ DeepSeek অ্যাকাউন্টে সাইন-ইন করুন। এখানে API Key বা পেইড ক্রেডিট লাগবে না।",
                    "Sign in with DeepSeek",canSkip=true)
            }
            Page.HOME->HomeView(this,{startOrStop()},::options,{openDeepSeek()}).apply {
                show(live(),false,homeStatus())
            }
        }
        holder.addView(view,FrameLayout.LayoutParams(-1,-1))
        if(page==Page.SIGN_IN){
            // SetupView's second action is a user-controlled confirmation
            // because an external Chrome login cannot be verified by this app.
            val bar=LinearLayout(this).apply {orientation=LinearLayout.VERTICAL}
            val done=Button(this).apply {
                isAllCaps=false;text="I signed in on Chrome — Continue"
                setOnClickListener {
                    prefs.edit().putBoolean("signed_in_confirmed",true).apply()
                    page=Page.HOME;draw()
                }
            }
            bar.addView(done)
            val params=FrameLayout.LayoutParams(-1,-2,android.view.Gravity.BOTTOM)
            params.leftMargin=dp(24);params.rightMargin=dp(24);params.bottomMargin=dp(24)
            holder.addView(bar,params)
        }
    }
    private fun dp(v:Int)=(v*resources.displayMetrics.density).toInt()
    private fun homeStatus():String {
        val agent=DeepSeekFreeVoiceService.active
        return when {
            agent!=null->DeepSeekFreeVoiceService.status
            !controlsEnabled()->"DeepSeek Free Controls বন্ধ। Settings থেকে চালু করুন।"
            SkydiveWindows.instance==null->"Accessibility reconnecting. Settings থেকে পুনরায় চালু করতে পারেন।"
            else->"DeepSeek Free · "+speed.name
        }
    }
    private fun refreshHome(){
        (holder.getChildAt(0) as? HomeView)?.show(live(),false,homeStatus(),
            repair=if(!controlsEnabled() || SkydiveWindows.instance==null){
                {startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))}
            }else null)
    }
    private fun openDeepSeek(){
        val uri=android.net.Uri.parse("https://chat.deepseek.com/")
        val web=Intent(Intent.ACTION_VIEW,uri)
        if(packageManager.getLaunchIntentForPackage("com.android.chrome")!=null)
            web.setPackage("com.android.chrome")
        try{startActivity(web)}catch(_:Exception){
            runCatching{startActivity(Intent(Intent.ACTION_VIEW,uri))}
        }
    }
    private fun startOrStop(){
        if(live()){
            startService(Intent(this,DeepSeekFreeVoiceService::class.java).setAction("stop"))
            main.postDelayed({refreshHome()},200L)
            return
        }
        if(!controlsEnabled()){
            page=Page.ACCESS;draw();return
        }
        if(SkydiveWindows.instance==null){
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            return
        }
        if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){
            pendingLaunch=true
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO),31)
            return
        }
        val service=Intent(this,DeepSeekFreeVoiceService::class.java)
            .putExtra("speed",speed.name)
        try{
            startForegroundService(service)
            main.postDelayed({refreshHome()},300L)
            // Open the user's existing signed-in DeepSeek website in Chrome.
            // Chrome retains the session; the app does not read cookies.
            openDeepSeek()
        }catch(_:Exception){
            Toast.makeText(this,"DeepSeek Live চালু হয়নি",Toast.LENGTH_LONG).show()
        }
    }
    private fun options(anchor:View) {
        val menu=PopupMenu(this,anchor)
        menu.menu.add("🎙️ Listen now").setOnMenuItemClickListener {
            DeepSeekFreeVoiceService.active?.listen();true
        }
        menu.menu.add("⌨️ Type an instruction").setOnMenuItemClickListener {
            textInput();true
        }
        for(mode in JarvisSpeed.entries) {
            menu.menu.add("Speed: "+mode.name+
                if(mode==speed)" ✓" else "").setOnMenuItemClickListener{
                speed=mode
                prefs.edit().putString("speed",mode.name).apply()
                DeepSeekFreeVoiceService.active?.setSpeed(mode)
                refreshHome();true
            }
        }
        menu.menu.add("Open DeepSeek (Chrome)").setOnMenuItemClickListener{
            openDeepSeek();true
        }
        menu.menu.add("Repair Accessibility").setOnMenuItemClickListener{
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));true
        }
        menu.menu.add("Reset DeepSeek sign-in step").setOnMenuItemClickListener{
            prefs.edit().putBoolean("signed_in_confirmed",false).apply()
            page=Page.SIGN_IN;draw();true
        }
        menu.show()
    }
    private fun textInput(){
        val text=EditText(this).apply {hint="কী করতে চান? বাংলায় লিখুন"}
        AlertDialog.Builder(this).setTitle("DeepSeek command")
            .setView(text).setPositiveButton("Send"){_,_->
                val input=text.text.toString().trim()
                if(input.isBlank())return@setPositiveButton
                val service=DeepSeekFreeVoiceService.active
                if(service==null){
                    Toast.makeText(this,"প্রথমে Start চাপুন",Toast.LENGTH_SHORT).show()
                }else if(!service.submit(input)){
                    Toast.makeText(this,"আগের কাজ শেষ হতে দিন",Toast.LENGTH_SHORT).show()
                }
            }.setNegativeButton("Cancel",null).show()
    }
    private fun incoming(value:String){
        if(value.isBlank())return
        if(live()){
            if(DeepSeekFreeVoiceService.active?.submit(value)!=true)
                Toast.makeText(this,"আগের নির্দেশ শেষ হতে দিন",Toast.LENGTH_LONG).show()
        }else{
            Toast.makeText(this,"Start করে তারপর বলুন",Toast.LENGTH_LONG).show()
        }
    }
    override fun onNewIntent(intent:Intent){
        super.onNewIntent(intent)
        setIntent(intent)
        if(intent.action==Intent.ACTION_SEND && intent.type=="text/plain")
            intent.getStringExtra(Intent.EXTRA_TEXT)?.let{incoming(it)}
    }
    override fun onRequestPermissionsResult(requestCode:Int,permissions:Array<String>,results:IntArray){
        super.onRequestPermissionsResult(requestCode,permissions,results)
        if(requestCode==31 && pendingLaunch){
            pendingLaunch=false
            if(results.firstOrNull()==PackageManager.PERMISSION_GRANTED)startOrStop()
        }
    }
    override fun onResume(){
        super.onResume()
        main.removeCallbacks(heartbeat)
        main.post(heartbeat)
    }
    override fun onPause(){main.removeCallbacks(heartbeat);super.onPause()}
}
