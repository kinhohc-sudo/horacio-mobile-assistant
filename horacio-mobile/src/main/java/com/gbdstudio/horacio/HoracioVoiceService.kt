package com.gbdstudio.horacio

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder

/** Started only by the user's Falar button while the Activity is visible. */
class HoracioVoiceService : Service() {
    override fun onCreate() {
        super.onCreate()
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(NotificationChannel("horacio_voice", "Conversa do Horácio", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 1, Intent(this, XiaoZhiChatActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val stop = PendingIntent.getService(this, 2, Intent(this, HoracioVoiceService::class.java).setAction("stop"), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, "horacio_voice") else Notification.Builder(this)
        val notification = builder.setSmallIcon(android.R.drawable.ic_btn_speak_now).setContentTitle("Horácio — conversa ativa")
            .setContentText("Toque para voltar ou parar o microfone.").setContentIntent(open).setOngoing(true)
            .addAction(Notification.Action.Builder(android.R.drawable.ic_media_pause, "Parar", stop).build()).build()
        if (Build.VERSION.SDK_INT >= 30) startForeground(41, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        else startForeground(41, notification)
        VoiceRuntime.foreground = true
    }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val voice = VoiceRuntime.get(this)
        if (intent?.action == "stop") { voice.sleep(); stopSelf(); return START_NOT_STICKY }
        VoiceRuntime.observe(this) { event ->
            // Stop only after a requested conversation has actually been started.
            if (event.type == "mode" && event.value == "off" && started) stopSelf()
        }
        started = true
        voice.toggleConversation()
        return START_NOT_STICKY
    }
    private var started = false
    override fun onDestroy() {
        VoiceRuntime.remove(this)
        VoiceRuntime.foreground = false
        VoiceRuntime.get(this).sleep()
        super.onDestroy()
    }
    override fun onBind(intent: Intent?): IBinder? = null
}
