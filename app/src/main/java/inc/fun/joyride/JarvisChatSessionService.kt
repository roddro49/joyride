package inc.`fun`.joyride

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.*
import android.speech.*
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import inc.`fun`.joyride.skydive.SkydiveWindows
import java.util.Locale

/**
 * Experimental consumer-web-chat orchestrator. It is not Skydive, Work, Codex,
 * an OpenAI API client or an OAuth credential bridge.
 */
class JarvisChatSessionService:Service() {
    companion object{
        @Volatile var active:JarvisChatSessionService?=null
            private set
        @Volatile var status="প্রস্তুত"
            private set
        @Volatile var lastAnswer=""
            private set
    }
    private val main=Handler(Looper.getMainLooper())
    private val prefs by lazy {getSharedPreferences("jarvis_consumer_chat_bridge",MODE_PRIVATE)}
    private var running=false
    private var busy=false
    private var speaking=false
    private var listening=false
    private var speech:SpeechRecognizer?=null
    private var tts:TextToSpeech?=null
    private var ttsReady=false
    private var speed=JarvisSpeed.MAX
    private var command=""
    private var nonce=""
    private var nonceCount=0
    private var speechErrors=0
    private var chain=0
    private var answerDeadline=0L
    private var runner:JarvisPhoneRunner?=null
    private val restartListening=Runnable {
        if(running && !busy && !speaking && !listening)listen()
    }
    private val poll=object:Runnable {
        override fun run(){
            if(!running || !busy || nonce.isBlank())return
            val ax=SkydiveWindows.instance
            val result=if(ax!=null)JarvisChatWeb.parse(JarvisChatWeb.snapshot(ax),nonce) else null
            if(result!=null){
                nonce=""
                process(result)
            }else if(SystemClock.uptimeMillis()>answerDeadline){
                nonce=""
                finishAnswer("ChatGPT-এর ওয়েব উত্তর পড়তে পারিনি। Chrome-এ চ্যাটটি খোলা রাখুন।")
            }else main.postDelayed(this,when(speed){
                JarvisSpeed.MAX->270L
                JarvisSpeed.FAST->360L
                JarvisSpeed.NORMAL->500L
                JarvisSpeed.SLOW->800L
            })
        }
    }
    override fun onBind(intent:Intent?)=null
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int {
        when(intent?.action){
            "stop"->{stopSession("বন্ধ");return START_NOT_STICKY}
            "listen"->{listen();return START_NOT_STICKY}
        }
        if(running)return START_NOT_STICKY
        if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){
            status="মাইক্রোফোন অনুমতি প্রয়োজন";stopSelf();return START_NOT_STICKY
        }
        if(SkydiveWindows.instance==null){
            status="Accessibility অনুমতি চালু করুন";stopSelf();return START_NOT_STICKY
        }
        try{
            speed=JarvisSpeed.from(intent?.getStringExtra("speed"))
            val manager=getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel("jarvis-consumer-chat",
                "JARVIS Chat Live",NotificationManager.IMPORTANCE_LOW))
            val stop=PendingIntent.getService(this,933,
                Intent(this,javaClass).setAction("stop"),PendingIntent.FLAG_IMMUTABLE)
            val open=PendingIntent.getActivity(this,934,
                Intent(this,JarvisChatBridgeActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE)
            val note=Notification.Builder(this,"jarvis-consumer-chat")
                .setSmallIcon(R.drawable.notification_cursor)
                .setContentTitle("JARVIS · ChatGPT Chat")
                .setContentText("চলছে — Stop চাপলে বন্ধ হবে").setOngoing(true)
                .setContentIntent(open)
                .addAction(Notification.Action.Builder(null,"Stop",stop).build())
                .build()
            startForeground(933,note,ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            running=true;active=this;busy=false
            status="JARVIS Live চলছে";lastAnswer=""
            setupSpeech()
            tts=TextToSpeech(this){result ->
                main.post{
                    if(!running || result!=TextToSpeech.SUCCESS)return@post
                    val current=tts?:return@post
                    val code=current.setLanguage(Locale.forLanguageTag("bn-BD"))
                    if(code<0) current.setLanguage(Locale.forLanguageTag("bn"))
                    ttsReady=true
                    current.setOnUtteranceProgressListener(object:UtteranceProgressListener(){
                        override fun onStart(utteranceId:String?){}
                        override fun onDone(utteranceId:String?){main.post{onSpoken()}}
                        @Deprecated("Deprecated in Android")
                        override fun onError(utteranceId:String?){main.post{onSpoken()}}
                    })
                }
            }
            main.postDelayed(restartListening,850L)
        }catch(e:Exception){
            stopSession("সার্ভিস চালু হয়নি: "+e.javaClass.simpleName)
        }
        return START_NOT_STICKY
    }
    private fun setupSpeech(){
        if(!SpeechRecognizer.isRecognitionAvailable(this)){
            status="ভয়েস শনাক্তকরণ নেই; Text Command ব্যবহার করুন";return
        }
        speech=SpeechRecognizer.createSpeechRecognizer(this).also{sr->
            sr.setRecognitionListener(object:RecognitionListener{
                override fun onReadyForSpeech(params:Bundle?){status="শুনছি — বাংলায় বলুন"}
                override fun onBeginningOfSpeech(){}
                override fun onRmsChanged(rmsdB:Float){}
                override fun onBufferReceived(buffer:ByteArray?){}
                override fun onEndOfSpeech(){status="আপনার কথা বুঝছি…"}
                override fun onPartialResults(partialResults:Bundle?){}
                override fun onEvent(eventType:Int,params:Bundle?){}
                override fun onResults(results:Bundle?){
                    listening=false
                    speechErrors=0
                    if(!running || busy)return
                    val value=results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()?.trim().orEmpty()
                    if(value.isNotBlank())submit(value)
                    else main.postDelayed(restartListening,400L)
                }
                override fun onError(error:Int){
                    listening=false
                    if(!running || busy)return
                    speechErrors=(speechErrors+1).coerceAtMost(8)
                    status="Speech status "+error
                    if(error!=SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS){
                        val backoff=(1100L*speechErrors).coerceAtMost(7500L)
                        main.postDelayed(restartListening,backoff)
                    }
                }
            })
        }
    }
    internal fun setSpeed(value:JarvisSpeed){speed=value;status="Speed "+value.name}
    fun listen(){
        if(!running || busy || speaking || listening || speech==null)return
        if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED)return
        main.removeCallbacks(restartListening)
        val input=Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE,"bn-BD")
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS,false)
            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS,
                speed.silenceMs.toLong())
        listening=true;status="শুনছি — বাংলায় বলুন"
        runCatching{speech?.startListening(input)}.onFailure{
            listening=false;status="মাইক্রোফোন শুনতে পারছে না"
        }
    }
    fun submit(raw:String):Boolean{
        val input=raw.trim()
        if(!running || busy || input.isBlank() || input.length>1400)return false
        main.removeCallbacks(restartListening)
        if(listening){speech?.cancel();listening=false}
        val ax=SkydiveWindows.instance
        if(ax!=null){
            val local=when(input.lowercase()){
                "home","হোম","হোমে যাও"->AccessibilityService.GLOBAL_ACTION_HOME
                "back","ব্যাক","পিছনে যাও"->AccessibilityService.GLOBAL_ACTION_BACK
                "recent apps","রিসেন্ট অ্যাপ"->AccessibilityService.GLOBAL_ACTION_RECENTS
                else->-1
            }
            if(local!=-1){
                finishAnswer(if(ax.performGlobalAction(local))"ঠিক আছে" else "Android কাজটি করেনি")
                return true
            }
        }
        command=input
        busy=true;chain=0;nonce=""
        status="সাধারণ ChatGPT চ্যাটে পাঠাচ্ছি…"
        if(ax==null){finishAnswer("Accessibility বিচ্ছিন্ন");return true}
        if(!JarvisChatWeb.isChrome(ax)){
            if(!JarvisChatWeb.bringChrome(this,ax)){
                finishAnswer("Chrome খুলতে পারিনি");return true
            }
            main.postDelayed({ask(null,0)},850L)
        }else ask(null,0)
        return true
    }
    private fun ask(screen:String?,attempt:Int){
        if(!running || !busy)return
        val ax=SkydiveWindows.instance?:return finishAnswer("Accessibility বিচ্ছিন্ন")
        if(!JarvisChatWeb.isChrome(ax) || JarvisChatWeb.snapshot(ax)==null){
            if(attempt>=8)return finishAnswer(
                "Chrome-এ chatgpt.com চ্যাটটি খুলে Sign in করুন।")
            if(attempt==3)JarvisChatWeb.bringChrome(this,ax)
            main.postDelayed({ask(screen,attempt+1)},450L)
            return
        }
        if(chain>=6)return finishAnswer("কাজের ছয়টি সিদ্ধান্ত-চক্র সম্পন্ন")
        val marker=((SystemClock.elapsedRealtime()%100000000)*100+(++nonceCount)%100).toString()
        val payload=JarvisChatWeb.prompt(command,marker,
            prefs.getString("memory","").orEmpty(),screen)
        if(!JarvisChatWeb.fill(ax,payload))
            return finishAnswer("ChatGPT-এর লেখার ঘর Accessibility-তে পাওয়া যাচ্ছে না")
        main.postDelayed({
            if(!running || !busy)return@postDelayed
            val current=SkydiveWindows.instance
            if(current==null || !JarvisChatWeb.send(current)){
                finishAnswer("ChatGPT-এর Send বোতাম পাওয়া যায়নি")
                return@postDelayed
            }
            nonce=marker
            chain++
            answerDeadline=SystemClock.uptimeMillis()+60000L
            status="ChatGPT-এর উত্তর পড়ছি…"
            main.postDelayed(poll,320L)
        },if(speed==JarvisSpeed.MAX)240L else 360L)
    }
    private fun process(reply:JarvisChatWeb.Reply){
        if(!running)return
        if(reply.actions.length()==0){
            finishAnswer(reply.say.ifBlank{"ঠিক আছে"})
            return
        }
        lastAnswer=reply.say
        status=reply.say.ifBlank{"ফোনে কাজ করছি…"}.take(100)
        val tool=JarvisPhoneRunner(this,speed){ok,reason,screen->
            if(!running || !busy)return@JarvisPhoneRunner
            runner=null
            if(!ok){
                finishAnswer("ফোনের কাজ আটকে গেছে: "+reason.take(120))
                return@JarvisPhoneRunner
            }
            if(reply.done || chain>=6){
                finishAnswer(reply.say.ifBlank{"কাজ শেষ"})
            }else{
                val ax=SkydiveWindows.instance
                if(ax==null || !JarvisChatWeb.bringChrome(this,ax)){
                    finishAnswer("Chrome-এ ফিরে যেতে পারিনি")
                }else main.postDelayed({ask(screen,0)},750L)
            }
        }
        runner=tool
        tool.start(reply.actions)
    }
    private fun finishAnswer(message:String){
        if(!running)return
        busy=false;nonce=""
        main.removeCallbacks(poll)
        status=message.take(120);lastAnswer=message.take(1100)
        if(ttsReady && message.isNotBlank()){
            speaking=true
            if(tts?.speak(message.take(500),TextToSpeech.QUEUE_FLUSH,null,
                    "jarvis-chat-"+SystemClock.uptimeMillis())==TextToSpeech.SUCCESS)
                return
            speaking=false
        }
        resumeListening()
    }
    private fun onSpoken(){
        if(!running)return
        speaking=false
        resumeListening()
    }
    private fun resumeListening(){
        if(!running || busy || speaking)return
        main.removeCallbacks(restartListening)
        main.postDelayed(restartListening,if(speed==JarvisSpeed.MAX)350L else 650L)
    }
    fun stopSession(message:String){
        if(!running){stopSelf();return}
        running=false;busy=false;listening=false;speaking=false
        status=message
        main.removeCallbacksAndMessages(null)
        runner?.cancel();runner=null
        speech?.cancel();speech?.destroy();speech=null
        tts?.stop();tts?.shutdown();tts=null
        if(active===this)active=null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }
    override fun onDestroy(){
        if(running)stopSession("Android সার্ভিস বন্ধ করেছে")
        super.onDestroy()
    }
}
