package com.example.voicecontrol

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import android.widget.Toast
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import org.vosk.android.StorageService

class VoiceService : Service(), RecognitionListener {

    private var speechService: SpeechService? = null
    private var awakeUntil = 0L
    private var overlayView: View? = null

    private val aliases = mapOf(
        "whatsapp" to "whatsapp", "whatsup" to "whatsapp", "what's up" to "whatsapp",
        "what's app" to "whatsapp", "whatsap" to "whatsapp",
        "you tube" to "youtube", "youtube" to "youtube",
        "camera" to "camera", "chrome" to "chrome", "settings" to "settings",
        "gallery" to "gallery", "maps" to "maps", "phone" to "phone",
        "messages" to "messages", "play store" to "play store"
    )

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startAsForeground()
        addOverlay()
        if (speechService == null) {
            StorageService.unpack(this, "model-en-us", "model",
                { model: Model ->
                  speechService = SpeechService(Recognizer(model, 16000.0f, buildGrammar()), 16000.0f).also { it.startListening(this) }  
                },
                { e -> Toast.makeText(this, "Model error: ${e.message}", Toast.LENGTH_LONG).show() })
        }
        return START_STICKY
    }

    private fun startAsForeground() {
        val channelId = "voice_ctrl"
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(channelId, "Voice Control", NotificationManager.IMPORTANCE_LOW)
        )
        val notif = Notification.Builder(this, channelId)
            .setContentTitle("Voice control active")
            .setContentText("Say \"Hello Android, open WhatsApp\"")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .build()
        if (Build.VERSION.SDK_INT >= 29)
            startForeground(1, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        else startForeground(1, notif)
    }

    private fun addOverlay() {
        if (overlayView != null) return
        try {
            val wm = getSystemService(WindowManager::class.java)
            val v = View(this)
            val lp = WindowManager.LayoutParams(
                1, 1,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                PixelFormat.TRANSLUCENT
            )
            lp.gravity = Gravity.START or Gravity.TOP
            wm.addView(v, lp)
            overlayView = v
        } catch (e: Exception) { e.printStackTrace() }
    }

    override fun onResult(hypothesis: String?) { handle(hypothesis) }
    override fun onFinalResult(hypothesis: String?) { handle(hypothesis) }
    override fun onPartialResult(hypothesis: String?) {}
    override fun onError(e: Exception?) { e?.printStackTrace() }
    override fun onTimeout() {}
        private fun buildGrammar(): String {
        val words = linkedSetOf("hello", "android", "and", "droid", "open", "what's", "up", "app", "you", "tube", "[unk]")
        val pm = packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        pm.queryIntentActivities(launcher, 0).forEach {
            it.loadLabel(pm).toString().lowercase().split(" ").forEach { w ->
                val c = w.filter { ch -> ch.isLetter() }
                if (c.length > 1) words.add(c)
            }
        }
        return words.joinToString(prefix = "[", postfix = "]", separator = ",") { "\"$it\"" }
        }

    private fun handle(json: String?) {
        if (json == null) return
        val text = JSONObject(json).optString("text").lowercase().trim()
        if (text.isEmpty()) return
        Toast.makeText(this, "Heard: $text", Toast.LENGTH_SHORT).show()

        if (text.contains("hello") || text.contains("android") || text.contains("droid")) awakeUntil = System.currentTimeMillis() + 8000
        if (System.currentTimeMillis() > awakeUntil) return

        val idx = text.indexOf("open ")
        if (idx >= 0) {
            val spoken = text.substring(idx + 5).trim()
            if (spoken.isNotEmpty()) {
                openApp(spoken)
                awakeUntil = 0
            }
        }
    }

    private fun normalize(s: String) = s.lowercase().filter { it.isLetterOrDigit() }

    private fun openApp(spoken: String) {
        val target = normalize(aliases[spoken] ?: spoken)
        val pm = packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(launcher, 0)

        val match = apps.firstOrNull { normalize(it.loadLabel(pm).toString()) == target }
            ?: apps.firstOrNull { normalize(it.loadLabel(pm).toString()).contains(target) }
            ?: return

        pm.getLaunchIntentForPackage(match.activityInfo.packageName)?.let {
            it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(it)
        }
    }

    override fun onDestroy() {
        speechService?.stop(); speechService?.shutdown()
        try { overlayView?.let { getSystemService(WindowManager::class.java).removeView(it) } } catch (_: Exception) {}
        super.onDestroy()
    }

    override fun onBind(i: Intent?): IBinder? = null
}
