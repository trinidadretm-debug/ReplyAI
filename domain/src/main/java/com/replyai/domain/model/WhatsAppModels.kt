package com.replyai.domain.model

/** Estado de la vinculación con WhatsApp (dispositivo vinculado multi-dispositivo). */
sealed class ConnectionState {
    data object Disconnected : ConnectionState()
    data object Connecting : ConnectionState()
    /** Esperando a que el teléfono escanee [qrCode]; caduca en [expiresAt] (epoch ms). */
    data class WaitingQr(val qrCode: String, val expiresAt: Long, val totalMs: Long) : ConnectionState()
    /** El usuario escaneó el QR (o introdujo el código) y WhatsApp aceptó el dispositivo. */
    data object Scanned : ConnectionState()
    data object Syncing : ConnectionState()
    data object Connected : ConnectionState()
    /** Se reintenta conectar tras [retryInMs] (backoff exponencial). */
    data class Reconnecting(val attempt: Int, val retryInMs: Long) : ConnectionState()
    /** La sesión se cerró desde el teléfono: hay que volver a mostrar el QR. */
    data class LoggedOut(val reason: String) : ConnectionState()
    data class Error(val message: String) : ConnectionState()

    val isOnline: Boolean get() = this is Connected || this is Syncing
}

data class LinkedAccount(
    val jid: String,
    val phone: String,
    val pushName: String,
    val status: String? = null,
    val pictureUrl: String? = null
)

/** Origen del nombre mostrado para un contacto. */
enum class NameSource { AGENDA, PROFILE, NUMBER, HIDDEN }

data class Contact(
    val jid: String,
    val agendaName: String?,
    val pushName: String?,
    val phone: String?,
    val photoUrl: String?,
    val isLid: Boolean,
    val isGroup: Boolean
) {
    /** Mejor dato disponible: agenda → perfil → número. Nunca se inventa un número. */
    val displayName: String
        get() = agendaName?.takeIf { it.isNotBlank() }
            ?: pushName?.takeIf { it.isNotBlank() }
            ?: phone?.takeIf { it.isNotBlank() }?.let { "+$it" }
            ?: "Contacto sin nombre"

    val isHiddenNumber: Boolean get() = phone.isNullOrBlank()

    val nameSource: NameSource
        get() = when {
            isHiddenNumber -> NameSource.HIDDEN
            !agendaName.isNullOrBlank() -> NameSource.AGENDA
            !pushName.isNullOrBlank() -> NameSource.PROFILE
            else -> NameSource.NUMBER
        }
}

data class Chat(
    val chatId: String,
    val title: String,
    val isGroup: Boolean,
    val phone: String?,
    val photoUrl: String?,
    val lastMessage: String?,
    val lastTimestamp: Long,
    val unreadCount: Int,
    val aiPaused: Boolean,
    val pausedReason: String?,
    val selected: Boolean
)

enum class MessageType { TEXT, IMAGE, AUDIO, VIDEO, DOCUMENT, STICKER, OTHER }

data class ChatMessage(
    val id: String,
    val chatId: String,
    val senderJid: String,
    val senderName: String?,
    val fromMe: Boolean,
    val timestamp: Long,
    val type: MessageType,
    val text: String,
    val mediaPath: String?,
    val byAi: Boolean,
    val aiLatencyMs: Long?
)

/** Mensaje entrante en tiempo real tal como lo entrega el puente de whatsmeow. */
data class IncomingMessage(
    val id: String,
    val chatId: String,
    val senderJid: String,
    val pushName: String,
    val fromMe: Boolean,
    val isGroup: Boolean,
    val isStatus: Boolean,
    val isBroadcast: Boolean,
    val timestamp: Long,
    val type: MessageType,
    val text: String,
    val mediaPath: String?,
    val mimeType: String?,
    val fileName: String?
)

enum class SyncPhase { IDLE, WAITING, IMPORTING, COMPLETED, ERROR }

data class SyncProgress(
    val phase: SyncPhase = SyncPhase.IDLE,
    val percent: Int = 0,
    val chats: Int = 0,
    val contacts: Int = 0,
    val messages: Int = 0,
    val error: String? = null
)
