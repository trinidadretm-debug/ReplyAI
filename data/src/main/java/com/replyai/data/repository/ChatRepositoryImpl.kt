package com.replyai.data.repository

import com.replyai.data.db.*
import com.replyai.domain.model.*
import com.replyai.domain.repository.ChatRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ChatRepositoryImpl @Inject constructor(private val db: ReplyDatabase) : ChatRepository {

    override fun chats(): Flow<List<Chat>> = db.chatDao().observeAll().map { list -> list.map { it.toDomain() } }

    override fun chat(chatId: String): Flow<Chat?> = db.chatDao().observe(chatId).map { it?.toDomain() }

    override fun messages(chatId: String): Flow<List<ChatMessage>> =
        db.messageDao().observe(chatId).map { list -> list.map { it.toDomain() } }

    override fun contacts(): Flow<List<Contact>> = db.contactDao().observeAll().map { list ->
        list.filter { !it.isGroup }.map { it.toDomain() }
    }

    override suspend fun recentMessages(chatId: String, limit: Int): List<ChatMessage> =
        db.messageDao().recent(chatId, limit).map { it.toDomain() }

    override suspend fun chatTitle(chatId: String): String {
        val chat = db.chatDao().get(chatId)
        val contact = db.contactDao().get(chatId)
        return titleFor(chatId, chat?.name, contact)
    }

    override suspend fun setAiPaused(chatId: String, paused: Boolean, reason: String?, untilMs: Long?) {
        ensureChat(chatId)
        db.chatDao().setPaused(chatId, paused, if (paused) reason else null, if (paused) untilMs else null)
    }

    /** Respeta pausas temporales (p. ej. "el dueño respondió a mano"), que caducan solas. */
    override suspend fun isAiPaused(chatId: String): Boolean {
        val chat = db.chatDao().get(chatId) ?: return false
        if (!chat.aiPaused) return false
        val until = chat.pausedUntil
        if (until != null && until < System.currentTimeMillis()) {
            db.chatDao().setPaused(chatId, false, null, null)
            return false
        }
        return true
    }

    override suspend fun setSelected(chatId: String, selected: Boolean) {
        ensureChat(chatId)
        db.chatDao().setSelected(chatId, selected)
    }

    override suspend fun isSelected(chatId: String): Boolean = db.chatDao().isSelected(chatId)

    override suspend fun phoneOf(chatId: String): String? =
        db.contactDao().get(chatId)?.phone?.takeIf { it.isNotBlank() }
            ?: chatId.takeIf { it.endsWith("@s.whatsapp.net") }?.substringBefore("@")

    override suspend fun isSameContact(chatId: String, otherChatId: String): Boolean {
        if (chatId == otherChatId) return true
        if (chatId.endsWith("@g.us") || otherChatId.endsWith("@g.us")) return false
        val phone = phoneOf(chatId) ?: return false
        return phone == phoneOf(otherChatId)
    }

    override suspend fun saveOutgoing(chatId: String, id: String, text: String, byAi: Boolean, latencyMs: Long?) {
        ensureChat(chatId)
        val now = System.currentTimeMillis()
        db.messageDao().insert(
            MessageEntity(
                id = id, chatId = chatId, senderJid = "me", fromMe = true, timestamp = now,
                type = MessageType.TEXT.name, text = text, byAi = byAi, aiLatencyMs = latencyMs
            )
        )
        db.chatDao().touch(chatId, text, now, 0)
    }

    override suspend fun markChatRead(chatId: String) = db.chatDao().clearUnread(chatId)

    override suspend fun clearAll() {
        db.messageDao().deleteAll()
        db.chatDao().deleteAll()
        db.contactDao().deleteAll()
    }

    private suspend fun ensureChat(chatId: String) {
        db.chatDao().insertIgnore(ChatEntity(chatId = chatId, isGroup = chatId.endsWith("@g.us")))
    }

    companion object {
        fun titleFor(chatId: String, chatName: String?, contact: ContactEntity?): String {
            if (contact != null && !chatId.endsWith("@g.us")) return contact.toDomain().displayName
            return chatName?.takeIf { it.isNotBlank() }
                ?: contact?.toDomain()?.displayName
                ?: if (chatId.endsWith("@s.whatsapp.net")) "+" + chatId.substringBefore("@") else "Chat"
        }
    }
}

fun ContactEntity.toDomain() = Contact(
    jid = jid,
    agendaName = agendaName,
    pushName = pushName ?: businessName,
    phone = phone,
    photoUrl = photoUrl,
    isLid = isLid,
    isGroup = isGroup
)

fun ChatWithContact.toDomain(): Chat {
    val contactEntity = if (agendaName != null || pushName != null || phone != null) {
        ContactEntity(jid = chat.chatId, agendaName = agendaName, pushName = pushName, phone = phone, photoUrl = photoUrl)
    } else null
    val fallbackPhone = phone ?: chat.chatId.takeIf { it.endsWith("@s.whatsapp.net") }?.substringBefore("@")
    return Chat(
        chatId = chat.chatId,
        title = ChatRepositoryImpl.titleFor(chat.chatId, chat.name, contactEntity?.copy(phone = fallbackPhone)),
        isGroup = chat.isGroup,
        phone = fallbackPhone,
        photoUrl = photoUrl,
        lastMessage = chat.lastMessage,
        lastTimestamp = chat.lastTimestamp,
        unreadCount = chat.unreadCount,
        aiPaused = chat.aiPaused && (chat.pausedUntil == null || chat.pausedUntil > System.currentTimeMillis()),
        pausedReason = chat.pausedReason,
        selected = chat.selected
    )
}

fun MessageEntity.toDomain() = ChatMessage(
    id = id,
    chatId = chatId,
    senderJid = senderJid,
    senderName = senderName,
    fromMe = fromMe,
    timestamp = timestamp,
    type = runCatching { MessageType.valueOf(type) }.getOrDefault(MessageType.OTHER),
    text = text,
    mediaPath = mediaPath,
    byAi = byAi,
    aiLatencyMs = aiLatencyMs
)
