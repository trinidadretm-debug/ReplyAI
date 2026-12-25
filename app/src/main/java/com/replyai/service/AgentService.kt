package com.replyai.service

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.replyai.MainActivity
import com.replyai.R
import com.replyai.aiagent.AgentEngine
import com.replyai.domain.model.ConnectionState
import com.replyai.domain.repository.SettingsRepository
import com.replyai.domain.repository.WhatsAppRepository
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.combine
import javax.inject.Inject

/**
 * Servicio en primer plano que mantiene viva la conexión con WhatsApp y el agente,
 * con la notificación persistente "Agente activo".
 */
@AndroidEntryPoint
class AgentService : Service() {

    @Inject lateinit var whatsApp: WhatsAppRepository
    @Inject lateinit var engine: AgentEngine
    @Inject lateinit var settings: SettingsRepository

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreate() {
        super.onCreate()
        createChannel()
        startInForeground(buildNotification("Conectando con WhatsApp…", false))
        engine.start(scope)
        scope.launch(Dispatchers.IO) { whatsApp.connect() }
        scope.launch {
            combine(whatsApp.connectionState, settings.agentSettings) { state, agent -> state to agent.enabled }
                .collect { (state, enabled) ->
                    val text = when (state) {
                        is ConnectionState.Connected -> if (enabled) "Agente activo · respondiendo mensajes" else "WhatsApp conectado · agente en pausa"
                        is ConnectionState.Syncing -> "Sincronizando chats…"
                        is ConnectionState.Reconnecting -> "Reconectando con WhatsApp…"
                        is ConnectionState.WaitingQr, is ConnectionState.LoggedOut -> "Vincula WhatsApp para activar el agente"
                        is ConnectionState.Error -> "Sin conexión: ${state.message}"
                        else -> "Conectando con WhatsApp…"
                    }
                    getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification(text, enabled && state is ConnectionState.Connected))
                }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onDestroy() {
        engine.stop()
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startInForeground(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun createChannel() {
        val channel = NotificationChannel(CHANNEL_ID, "Agente activo", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Mantiene el agente de ReplyAI conectado a WhatsApp"
            setShowBadge(false)
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun buildNotification(text: String, active: Boolean): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_agent_foreground)
            .setContentTitle(if (active) "Agente activo" else "ReplyAI")
            .setContentText(text)
            .setColor(0xFF29B6F6.toInt())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "agent_active"
        private const val NOTIFICATION_ID = 1001
        private const val ACTION_STOP = "com.replyai.STOP"

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, AgentService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, AgentService::class.java))
        }
    }
}
