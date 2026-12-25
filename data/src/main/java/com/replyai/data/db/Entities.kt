package com.replyai.data.db

import androidx.room.Entity
import androidx.room.Fts4
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "chats")
data class ChatEntity(
    @PrimaryKey val chatId: String,
    val name: String? = null,
    val isGroup: Boolean = false,
    val lastMessage: String? = null,
    val lastTimestamp: Long = 0,
    val unreadCount: Int = 0,
    val aiPaused: Boolean = false,
    val pausedReason: String? = null,
    /** Si no es null, la pausa automática termina en ese instante (epoch ms). */
    val pausedUntil: Long? = null,
    /** Marcado en Reglas (para "solo contactos específicos" / "todos excepto"). */
    val selected: Boolean = false,
    val archived: Boolean = false
)

@Entity(tableName = "contacts")
data class ContactEntity(
    @PrimaryKey val jid: String,
    val agendaName: String? = null,
    val pushName: String? = null,
    val businessName: String? = null,
    val phone: String? = null,
    val photoUrl: String? = null,
    val isLid: Boolean = false,
    val isGroup: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "messages",
    indices = [Index(value = ["chatId", "timestamp"])]
)
data class MessageEntity(
    @PrimaryKey val id: String,
    val chatId: String,
    val senderJid: String,
    val senderName: String? = null,
    val fromMe: Boolean,
    val timestamp: Long,
    val type: String,
    val text: String,
    val mediaPath: String? = null,
    val byAi: Boolean = false,
    val aiLatencyMs: Long? = null
)

@Entity(tableName = "knowledge_sources")
data class KnowledgeSourceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: String,
    val name: String,
    val uri: String? = null,
    val rawText: String? = null,
    val sizeBytes: Long = 0,
    val pages: Int? = null,
    val sheets: Int? = null,
    val rows: Int? = null,
    val words: Int? = null,
    val status: String,
    val progress: Int = 0,
    val error: String? = null,
    val enabled: Boolean = true,
    val chunkCount: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
    val baseKey: String? = null
)

@Entity(tableName = "knowledge_chunks", indices = [Index("sourceId")])
data class KnowledgeChunkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sourceId: Long,
    val position: Int,
    val text: String
)

/** Índice de texto completo (FTS4) sobre los fragmentos; el ranking BM25 se calcula con matchinfo. */
@Fts4(contentEntity = KnowledgeChunkEntity::class, tokenizer = "unicode61")
@Entity(tableName = "knowledge_chunks_fts")
data class KnowledgeChunkFts(val text: String)

@Entity(tableName = "providers")
data class ProviderEntity(
    @PrimaryKey val id: String,
    val kind: String,
    val name: String,
    val baseUrl: String,
    val status: String = "NOT_CONFIGURED",
    val statusMessage: String? = null,
    val sortOrder: Int = 0
)

@Entity(tableName = "models", primaryKeys = ["providerId", "id"])
data class ModelEntity(
    val providerId: String,
    val id: String,
    val name: String,
    val contextLength: Int? = null,
    val vision: Boolean = false,
    val free: Boolean = false,
    val promptPrice: Double? = null,
    val completionPrice: Double? = null
)

@Entity(tableName = "request_logs", indices = [Index("timestamp")])
data class RequestLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestamp: Long,
    val chatId: String,
    val chatTitle: String,
    val providerName: String,
    val model: String,
    val inputTokens: Int,
    val outputTokens: Int,
    val latencyMs: Long,
    val success: Boolean,
    val error: String?,
    val incoming: String,
    val response: String
)

@Entity(tableName = "drafts")
data class DraftEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val chatId: String,
    val chatTitle: String,
    val incomingText: String,
    val proposedReply: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "appointments", indices = [Index("startsAt")])
data class AppointmentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val chatId: String,
    val clientName: String,
    val phone: String?,
    val service: String,
    val notes: String,
    val startsAt: Long,
    val minutes: Int,
    val status: String,
    val forwarded: Boolean,
    val createdAt: Long
)

/** Una fila por respuesta enviada: alimenta estadísticas y el límite por contacto/hora. */
@Entity(tableName = "answers", indices = [Index("timestamp"), Index("chatId")])
data class AnswerEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val chatId: String,
    val timestamp: Long,
    val latencyMs: Long
)
