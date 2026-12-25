package com.replyai.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.replyai.MainActivity
import com.replyai.R
import com.replyai.domain.repository.OwnerNotifier
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject

/** Notifica al dueño los chats que esperan a una persona (una notificación por chat). */
class OwnerNotifierImpl @Inject constructor(@ApplicationContext private val context: Context) : OwnerNotifier {

    override fun chatNeedsAttention(chatId: String, chatTitle: String, reason: String) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Clientes que te necesitan", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Avisa cuando un cliente pide hablar con una persona o pausa la IA"
            }
        )
        val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        manager.notify(
            chatId, NOTIFICATION_ID,
            NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_agent_foreground)
                .setContentTitle(chatTitle)
                .setContentText(reason)
                .setStyle(NotificationCompat.BigTextStyle().bigText(reason))
                .setColor(0xFFFF9800.toInt())
                .setAutoCancel(true)
                .setContentIntent(open)
                .build()
        )
    }

    private companion object {
        const val CHANNEL_ID = "needs_attention"
        const val NOTIFICATION_ID = 2001
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class NotifierModule {
    @Binds abstract fun ownerNotifier(impl: OwnerNotifierImpl): OwnerNotifier
}
