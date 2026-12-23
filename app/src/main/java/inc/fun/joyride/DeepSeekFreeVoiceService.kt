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

/** Free consumer DeepSeek Chrome page: no API key or credit transport. */
class DeepSeekFreeVoiceService : Service() {
    companion object {
        @Volatile var active: DeepSeekFreeVoiceService?=null
            private set
        @Volatile var status="প্রস্তুত"
            private set
        @Volatile var lastAnswer=""
            private set
    }
    private val main=Handler(Looper.getMainLooper())
    private var recognizer:SpeechRecognizer?=null
    private var speaker:TextToSpeech?=null
    private var bengaliVoice=false
    private var running=false
    private var listening=false
    private var busy=false
    private var speaking=false
    private var speed=JarvisSpeed.FAST
    private var chain=0
    private var currentCommand=""
    private var nonce=""
    private var answerDeadline=0L
    private var runner:DeepSeekActionRunner?=null
    private var nonceCounter=0
    private val retryVoice=Runnable {if(running && !busy && !speaking && !listening)listen()}
    private val pollResult=object:Runnable {
        override fun run() {
            if(!running || !busy || nonce.isBlank())return
            val ax=SkydiveWindows.instance
            val answer=if(ax!=null)DeepSeekChromeBridge.parseReply(
                DeepSeekChromeBridge.snapshot(ax),nonce) else null
            if(answer!=null){
                nonce=""
                acceptAnswer(answer)
            }else if(SystemClock.uptimeMillis()>answerDeadline) {
                nonce=""
                finish("DeepSeek-এর উত্তর পড়তে পারিনি। Chrome-এ DeepSeek চ্যাটটি খোলা রাখুন।")
            }else main.postDelayed(this,when(speed){
                JarvisSpeed.MAX->250L
                JarvisSpeed.FAST->350L
                JarvisSpeed.NORMAL->450L
                JarvisSpeed.SLOW->650L
            })
        }
    }
    override fun onBind(intent:Intent?)=null
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int {
        when(intent?.action) {
            "stop"->{stopAgent("বন্ধ করা হয়েছে");return START_NOT_STICKY}
            "listen"->{listen();return START_NOT_STICKY}
        }
        if(running)return START_NOT_STICKY
        if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){
            status="মাইক্রোফোন অনুমতি দিন";stopSelf();return START_NOT_STICKY
        }
        try{
            speed=JarvisSpeed.from(intent?.getStringExtra("speed"))
            val manager=getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel("deepseek-free-live",
                "DeepSeek Free JARVIS",NotificationManager.IMPORTANCE_LOW))
            val stop=PendingIntent.getService(this,161,
                Intent(this,javaClass).setAction("stop"),PendingIntent.FLAG_IMMUTABLE)
            val open=PendingIntent.getActivity(this,162,
                Intent(this,DeepSeekFreeActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE)
            val notification=Notification.Builder(this,"deepseek-free-live")
                .setSmallIcon(R.drawable.notification_cursor)
                .setContentTitle("DeepSeek Free JARVIS — Live")
                .setContentText("Stop দিয়ে বন্ধ করুন").setOngoing(true)
                .setContentIntent(open)
                .addAction(Notification.Action.Builder(null,"Stop",stop).build()).build()
            startForeground(161,notification,ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            active=this;running=true;busy=false;lastAnswer="";status="DeepSeek Live শুরু হয়েছে"
            setupRecognizer()
            speaker=TextToSpeech(this){code->
                main.post{
                    if(!running || code!=TextToSpeech.SUCCESS)return@post
                    val t=speaker?:return@post
                    var lang=t.setLanguage(Locale.forLanguageTag("bn-BD"))
                    if(lang==TextToSpeech.LANG_MISSING_DATA || lang==TextToSpeech.LANG_NOT_SUPPORTED)
                        lang=t.setLanguage(Locale.forLanguageTag("bn"))
                    bengaliVoice=lang!=TextToSpeech.LANG_MISSING_DATA &&
                        lang!=TextToSpeech.LANG_NOT_SUPPORTED
                    t.setOnUtteranceProgressListener(object:UtteranceProgressListener(){
                        override fun onStart(id:String?){}
                        override fun onDone(id:String?){main.post {spoken()}}
                        @Deprecated("Deprecated in Android")
                        override fun onError(id:String?){main.post {spoken()}}
                    })
                }
            }
            main.postDelayed(retryVoice,1100L)
        }catch(e:Exception){stopAgent("শুরু হয়নি: "+e.javaClass.simpleName)}
        return START_NOT_STICKY
    }
    private fun setupRecognizer(){
        if(!SpeechRecognizer.isRecognitionAvailable(this)){
            status="ভয়েস ইঞ্জিন নেই। অ্যাপের Text বক্স ব্যবহার করুন।";return
        }
        recognizer=SpeechRecognizer.createSpeechRecognizer(this).also {sr->
            sr.setRecognitionListener(object:RecognitionListener {
                override fun onReadyForSpeech(params:Bundle?){status="শুনছি — বাংলায় বলুন"}
                override fun onBeginningOfSpeech(){}
                override fun onRmsChanged(rmsdB:Float){}
                override fun onBufferReceived(buffer:ByteArray?){}
                override fun onEndOfSpeech(){status="কথা শনাক্ত করছি…"}
                override fun onPartialResults(partialResults:Bundle?){}
                override fun onEvent(eventType:Int,params:Bundle?){}
                override fun onResults(results:Bundle?){
                    listening=false
                    if(!running || busy)return
                    val words=results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()?.trim().orEmpty()
                    if(words.isBlank()){status="আবার বলুন";main.postDelayed(retryVoice,600L)}
                    else submit(words)
                }
                override fun onError(error:Int){
                    listening=false
                    if(!running || busy)return
                    status="ভয়েস ত্রুটি: "+error
                    if(error!=SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS &&
                        error!=SpeechRecognizer.ERROR_CLIENT)main.postDelayed(retryVoice,1250L)
                }
            })
        }
    }
    internal fun setSpeed(value:JarvisSpeed){speed=value;status="Speed "+value.name}
    fun listen(){
        if(!running || busy || speaking || listening || recognizer==null)return
        if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED)return
        main.removeCallbacks(retryVoice)
        val input=Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE,"bn-BD")
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS,false)
            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS,
                speed.silenceMs.toLong())
            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS,
                speed.silenceMs.toLong())
        listening=true;status="শুনছি — বাংলায় বলুন"
        runCatching{recognizer?.startListening(input)}.onFailure{
            listening=false;status="ভয়েস চালু হয়নি"
        }
    }
    fun submit(input:String):Boolean {
        val command=input.trim()
        if(!running || busy || command.isEmpty() || command.length>1400)return false
        main.removeCallbacks(retryVoice)
        if(listening){recognizer?.cancel();listening=false}
        val ax=SkydiveWindows.instance
        if(ax!=null){
            val local=when(command.lowercase()){
                "home","হোম","হোমে যাও" ->AccessibilityService.GLOBAL_ACTION_HOME
                "back","পিছনে যাও","পিছনে","ব্যাক"->AccessibilityService.GLOBAL_ACTION_BACK
                "recent apps","রিসেন্ট অ্যাপ","অ্যাপ বদলাও"->AccessibilityService.GLOBAL_ACTION_RECENTS
                else -> -1
            }
            if(local!=-1){finish(if(ax.performGlobalAction(local))"ঠিক আছে" else "কাজ হয়নি");return true}
        }
        busy=true
        currentCommand=command
        chain=0
        status="DeepSeek-কে পাঠাচ্ছি…"
        if(ax==null){finish("Accessibility সংযোগ দিন");return true}
        if(!DeepSeekChromeBridge.isChrome(ax)){
            if(!DeepSeekChromeBridge.openChrome(this,ax)){
                finish("Chrome-এ DeepSeek চ্যাট খুলে আবার বলুন");return true
            }
            main.postDelayed({ask(null,0)},950L)
        }else ask(null,0)
        return true
    }
    private fun ask(observation:String?,attempt:Int){
        if(!running || !busy)return
        val ax=SkydiveWindows.instance
        if(ax==null){finish("Accessibility বিচ্ছিন্ন");return}
        if(!DeepSeekChromeBridge.isChrome(ax) || DeepSeekChromeBridge.snapshot(ax)==null){
            if(attempt>=7){finish("Chrome-এ DeepSeek চ্যাট দেখা যাচ্ছে না");return}
            if(attempt==2)DeepSeekChromeBridge.openChrome(this,ax)
            main.postDelayed({ask(observation,attempt+1)},500L)
            return
        }
        if(chain>=5){finish("সর্বোচ্চ পাঁচটি AI ধাপ শেষ");return}
        val marker=(SystemClock.elapsedRealtime()%100000000).toString()+(++nonceCounter).toString()
        val message=DeepSeekChromeBridge.buildPrompt(currentCommand,marker,observation)
        // Two short UI mutations because Chrome's accessibility tree is asynchronous.
        if(!DeepSeekChromeBridge.fill(ax,message)){
            finish("DeepSeek লেখার জায়গা পাওয়া যায়নি");return
        }
        main.postDelayed({
            if(!running || !busy)return@postDelayed
            val current=SkydiveWindows.instance
            if(current==null || !DeepSeekChromeBridge.pressSend(current)){
                finish("DeepSeek Send বোতাম পাওয়া যায়নি");return@postDelayed
            }
            nonce=marker
            chain++
            answerDeadline=SystemClock.uptimeMillis()+45000L
            status="DeepSeek-এর উত্তর পড়ছি…"
            main.postDelayed(pollResult,350L)
        },if(speed==JarvisSpeed.MAX)90L else 160L)
    }
    private fun acceptAnswer(answer:DeepSeekChromeBridge.Reply){
        if(!running)return
        if(answer.actions.length()==0){
            finish(answer.say.ifBlank{"সম্পন্ন"})
            return
        }
        lastAnswer=answer.say
        status=answer.say.take(90).ifBlank{"ফোনে কাজ করছি…"}
        runner?.cancel()
        val next=DeepSeekActionRunner(this,speed){ok,report,observation->
            if(!running || !busy)return@DeepSeekActionRunner
            runner=null
            if(!ok){
                finish("কাজ বন্ধ: "+report.take(130));return@DeepSeekActionRunner
            }
            if(answer.done || chain>=5) {
                finish(answer.say.ifBlank{"কাজ সম্পন্ন"})
            }else{
                val ax=SkydiveWindows.instance
                if(ax==null){finish("Accessibility বিচ্ছিন্ন");return@DeepSeekActionRunner}
                if(!DeepSeekChromeBridge.openChrome(this,ax)){
                    finish("Chrome ফিরে পাওয়া যায়নি");return@DeepSeekActionRunner
                }
                main.postDelayed({ask(observation,0)},700L)
            }
        }
        runner=next
        next.execute(answer.actions)
    }
    private fun finish(message:String){
        if(!running)return
        nonce="";busy=false
        main.removeCallbacks(pollResult)
        lastAnswer=message
        status=message.take(100)
        if(bengaliVoice && message.isNotBlank()){
            speaking=true
            val ok=speaker?.speak(message.take(550),TextToSpeech.QUEUE_FLUSH,null,
                "deepseek-"+SystemClock.uptimeMillis()) == TextToSpeech.SUCCESS
            if(ok)return
            speaking=false
        }
        scheduleListen()
    }
    private fun spoken(){if(!running)return;speaking=false;scheduleListen()}
    private fun scheduleListen(){
        if(!running || busy || speaking)return
        main.removeCallbacks(retryVoice)
        main.postDelayed(retryVoice,if(speed==JarvisSpeed.MAX)300L else 550L)
    }
    fun stopAgent(message:String){
        if(!running)return
        running=false;busy=false;listening=false;speaking=false
        status=message
        main.removeCallbacksAndMessages(null)
        runner?.cancel();runner=null
        recognizer?.cancel();recognizer?.destroy();recognizer=null
        speaker?.stop();speaker?.shutdown();speaker=null
        if(active===this)active=null
        stopForeground(STOP_FOREGROUND_REMOVE);stopSelf()
    }
    override fun onDestroy(){
        if(running)stopAgent("Android সার্ভিস বন্ধ করেছে")
        super.onDestroy()
    }
}
