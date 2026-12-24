package inc.`fun`.joyride

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.*
import android.content.pm.PackageManager
import android.os.*
import android.provider.Settings
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.PopupMenu
import android.widget.Toast
import inc.`fun`.joyride.art.HomeView
import inc.`fun`.joyride.art.SetupView
import inc.`fun`.joyride.skydive.SkydiveWindows

/**
 * The original Joyride look, but the Start button now launches regular
 * chatgpt.com in Chrome and local voice/accessibility, not Skydive.
 */
class JarvisChatBridgeActivity:Activity(){
    private enum class Screen{ACCESS,SIGN_IN,HOME}
    private val settings by lazy{getSharedPreferences("jarvis_consumer_chat_bridge",MODE_PRIVATE)}
    private val main=Handler(Looper.getMainLooper())
    private lateinit var root:FrameLayout
    private var screen=Screen.ACCESS
    private var speed=JarvisSpeed.MAX
    private var pendingStart=false
    private val refresh=object:Runnable{
        override fun run(){
            if(screen==Screen.ACCESS && accessEnabled()){
                screen=Screen.SIGN_IN;draw()
            }else if(screen==Screen.HOME)refreshHome()
            main.postDelayed(this,550L)
        }
    }
    private fun accessEnabled():Boolean=MainActivity.isServiceEnabled(contentResolver,
        ComponentName(this,SkydiveWindows::class.java))
    private fun live():Boolean=JarvisChatSessionService.active!=null

    override fun onCreate(state:Bundle?){
        super.onCreate(state)
        root=FrameLayout(this)
        setContentView(root)
        speed=JarvisSpeed.from(settings.getString("speed","MAX"))
        screen=when{
            !accessEnabled()->Screen.ACCESS
            !settings.getBoolean("chrome_signed_in",false)->Screen.SIGN_IN
            else->Screen.HOME
        }
        draw()
        if(intent?.component?.className?.endsWith(".WidgetStart")==true)
            main.postDelayed({startOrStop()},600L)
    }
    private fun draw(){
        root.removeAllViews()
        val display:View=when(screen){
            Screen.ACCESS->SetupView(this,true,{},{
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            },{
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    android.net.Uri.parse("package:"+packageName)))
            }).apply {
                show("JARVIS Phone Access",
                    "আগের Joyride-এর মতো ফোনে Tap, Type, Swipe ও অ্যাপ বদলাতে Accessibility চালু করুন।",
                    "Enable JARVIS Controls")
            }
            Screen.SIGN_IN->SetupView(this,false,{
                screen=Screen.ACCESS;draw()
            },{
                openChat()
            },{
                settings.edit().putBoolean("chrome_signed_in",true).apply()
                screen=Screen.HOME;draw()
            }).apply{
                show("JARVIS · Chat Only",
                    "Chrome-এ শুধু সাধারণ ChatGPT চ্যাটে সাইন-ইন করুন। Skydive, Work, Codex বা API ব্যবহার হবে না।",
                    "Sign in with ChatGPT (Chrome)",canSkip=true)
                setSecondaryLabel("আমি Chrome-এ সাইন-ইন করেছি — Continue")
            }
            Screen.HOME->HomeView(this,{startOrStop()},::options,{
                startActivity(Intent(this,JarvisWorkflowActivity::class.java))
            }).apply {
                show(live(),false,homeStatus())
            }
        }
        root.addView(display,FrameLayout.LayoutParams(-1,-1))
    }
    private fun homeStatus():String=when{
        live()->JarvisChatSessionService.status
        !accessEnabled()->"Accessibility বন্ধ — Settings থেকে চালু করুন"
        SkydiveWindows.instance==null->"Accessibility reconnecting"
        else->"ChatGPT normal chat · "+speed.name+" · Ready"
    }
    private fun refreshHome(){
        (root.getChildAt(0) as? HomeView)?.show(live(),false,homeStatus(),
            repair=if(!accessEnabled() || SkydiveWindows.instance==null){
                {startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))}
            }else null)
    }
    private fun openChat(){
        if(!JarvisChatWeb.openChat(this))
            Toast.makeText(this,"Chrome চালু হয়নি",Toast.LENGTH_LONG).show()
    }
    private fun startOrStop(){
        if(live()){
            startService(Intent(this,JarvisChatSessionService::class.java).setAction("stop"))
            main.postDelayed({refreshHome()},250L)
            return
        }
        if(!accessEnabled()){screen=Screen.ACCESS;draw();return}
        if(SkydiveWindows.instance==null){
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));return
        }
        if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){
            pendingStart=true
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO),42)
            return
        }
        if(Build.VERSION.SDK_INT>=33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED){
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS),43)
        }
        try{
            startForegroundService(Intent(this,JarvisChatSessionService::class.java)
                .putExtra("speed",speed.name))
            main.postDelayed({refreshHome()},280L)
            openChat()
        }catch(_:Exception){
            Toast.makeText(this,"JARVIS Live চালু হয়নি",Toast.LENGTH_LONG).show()
        }
    }
    private fun options(anchor:View){
        val menu=PopupMenu(this,anchor)
        menu.menu.add("🎙️ Listen now").setOnMenuItemClickListener{
            JarvisChatSessionService.active?.listen();true
        }
        menu.menu.add("⌨️ Text command").setOnMenuItemClickListener{
            inputCommand();true
        }
        menu.menu.add("🧠 Local memory").setOnMenuItemClickListener{
            editMemory();true
        }
        menu.menu.add("📋 Saved Workflows").setOnMenuItemClickListener{
            startActivity(Intent(this,JarvisWorkflowActivity::class.java));true
        }
        for(value in JarvisSpeed.entries){
            menu.menu.add("Speed: "+value.name+if(value==speed)" ✓" else "")
                .setOnMenuItemClickListener{
                    speed=value
                    settings.edit().putString("speed",value.name).apply()
                    JarvisChatSessionService.active?.setSpeed(value)
                    refreshHome();true
                }
        }
        menu.menu.add("Open ChatGPT Chrome").setOnMenuItemClickListener{
            openChat();true
        }
        menu.menu.add("Repair Accessibility").setOnMenuItemClickListener{
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));true
        }
        menu.menu.add("Sign in again").setOnMenuItemClickListener{
            settings.edit().putBoolean("chrome_signed_in",false).apply()
            screen=Screen.SIGN_IN;draw();true
        }
        menu.show()
    }
    private fun inputCommand(){
        val editor=EditText(this).apply{hint="আপনি কী করতে চান?"}
        AlertDialog.Builder(this).setTitle("JARVIS · ChatGPT")
            .setView(editor).setNegativeButton("Cancel",null)
            .setPositiveButton("Send"){_,_->
                val input=editor.text.toString().trim()
                if(input.isBlank())return@setPositiveButton
                val session=JarvisChatSessionService.active
                if(session==null)
                    Toast.makeText(this,"প্রথমে Start চাপুন",Toast.LENGTH_SHORT).show()
                else if(!session.submit(input))
                    Toast.makeText(this,"আগের কাজ শেষ হতে দিন",Toast.LENGTH_SHORT).show()
            }.show()
    }
    private fun editMemory(){
        val editor=EditText(this).apply{
            hint="JARVIS কী মনে রাখবে? যেমন: বাংলা বলবে, Max Speed ব্যবহার করবে"
            minLines=5
            setText(settings.getString("memory","").orEmpty())
        }
        AlertDialog.Builder(this).setTitle("JARVIS · Local Memory")
            .setView(editor).setNegativeButton("Cancel",null)
            .setPositiveButton("Save"){_,_->
                val value=editor.text.toString().trim()
                if(value.length>1800)
                    Toast.makeText(this,"মেমোরি ১৮০০ অক্ষরের মধ্যে রাখুন",Toast.LENGTH_LONG).show()
                else{
                    settings.edit().putString("memory",value).apply()
                    Toast.makeText(this,"মেমোরি সেভ হয়েছে",Toast.LENGTH_SHORT).show()
                }
            }.show()
    }
    override fun onRequestPermissionsResult(code:Int,names:Array<String>,grants:IntArray){
        super.onRequestPermissionsResult(code,names,grants)
        if(code==42 && pendingStart){
            pendingStart=false
            if(grants.firstOrNull()==PackageManager.PERMISSION_GRANTED)startOrStop()
        }
    }
    override fun onNewIntent(intent:Intent){
        super.onNewIntent(intent);setIntent(intent)
        if(intent.component?.className?.endsWith(".WidgetStart")==true)
            main.postDelayed({if(!live())startOrStop()},350L)
    }
    override fun onResume(){
        super.onResume();main.removeCallbacks(refresh);main.post(refresh)
    }
    override fun onPause(){
        main.removeCallbacks(refresh)
        super.onPause()
    }
}
