package com.replyai.domain.repository

import com.replyai.domain.model.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

/** Cliente de WhatsApp (whatsmeow vía gomobile) + sincronización a Room. */
interface WhatsAppRepository {
    val connectionState: StateFlow<ConnectionState>
    val syncProgress: StateFlow<SyncProgress>
    val account: StateFlow<LinkedAccount?>
    val incomingMessages: SharedFlow<IncomingMessage>

    fun isLinked(): Boolean
    suspend fun connect()
    fun disconnect()
    suspend fun requestPairingCode(phone: String): Result<String>
    suspend fun logout()
    suspend fun resync()
    suspend fun sendText(chatId: String, text: String): Result<String>
    suspend fun sendTyping(chatId: String, typing: Boolean)
    suspend fun markAsRead(chatId: String, senderJid: String, messageId: String, timestampSec: Long)
    suspend fun refreshAccount()
}

interface ChatRepository {
    fun chats(): Flow<List<Chat>>
    fun chat(chatId: String): Flow<Chat?>
    fun messages(chatId: String): Flow<List<ChatMessage>>
    fun contacts(): Flow<List<Contact>>
    suspend fun recentMessages(chatId: String, limit: Int): List<ChatMessage>
    suspend fun chatTitle(chatId: String): String
    suspend fun setAiPaused(chatId: String, paused: Boolean, reason: String? = null, untilMs: Long? = null)
    suspend fun isAiPaused(chatId: String): Boolean
    suspend fun setSelected(chatId: String, selected: Boolean)
    suspend fun isSelected(chatId: String): Boolean
    suspend fun saveOutgoing(chatId: String, id: String, text: String, byAi: Boolean, latencyMs: Long?)
    suspend fun markChatRead(chatId: String)
    suspend fun clearAll()
}

interface SettingsRepository {
    val agentSettings: Flow<AgentSettings>
    val rules: Flow<AgentRules>
    val themeMode: Flow<String>
    val language: Flow<String>
    val onboardingDone: Flow<Boolean>
    val primaryModel: Flow<ModelRef?>
    val fallbackModel: Flow<ModelRef?>

    suspend fun updateAgent(transform: (AgentSettings) -> AgentSettings)
    suspend fun updateRules(transform: (AgentRules) -> AgentRules)
    suspend fun setThemeMode(mode: String)
    suspend fun setLanguage(language: String)
    suspend fun setOnboardingDone(done: Boolean)
    suspend fun setPrimaryModel(ref: ModelRef?)
    suspend fun setFallbackModel(ref: ModelRef?)
    suspend fun exportJson(): String
    suspend fun importJson(json: String)
    suspend fun clearAll()
}

interface KnowledgeRepository {
    fun sources(): Flow<List<KnowledgeSource>>
    suspend fun addDocument(uri: String, displayName: String, type: SourceType, sizeBytes: Long)
    suspend fun addText(title: String, text: String)
    suspend fun reindex(sourceId: Long)
    suspend fun setEnabled(sourceId: Long, enabled: Boolean)
    suspend fun delete(sourceId: Long)
    suspend fun preview(sourceId: Long): String
    /** Fragmentos más relevantes (BM25 sobre FTS4) para la consulta. */
    suspend fun search(query: String, limit: Int = 5): List<KnowledgeChunk>
    suspend fun hasIndexedContent(): Boolean
    suspend fun clearAll()
}

interface ProviderRepository {
    fun providers(): Flow<List<ProviderConfig>>
    fun models(providerId: String): Flow<List<AiModel>>
    fun allModels(): Flow<List<AiModel>>
    suspend fun saveApiKey(providerId: String, apiKey: String)
    suspend fun hasApiKey(providerId: String): Boolean
    suspend fun maskedKey(providerId: String): String?
    /** Verifica la key consultando el listado de modelos y los guarda. */
    suspend fun verify(providerId: String): Result<Int>
    suspend fun addCustom(name: String, baseUrl: String, apiKey: String): String
    suspend fun removeCustom(providerId: String)
    suspend fun setBaseUrl(providerId: String, baseUrl: String)
    /** Borra la key y los modelos del proveedor y lo quita de principal/respaldo. */
    suspend fun disconnect(providerId: String)
    suspend fun testModel(ref: ModelRef): ModelTestResult
    /** Llama al modelo principal y, si falla, al de respaldo. */
    suspend fun complete(
        system: String,
        turns: List<ChatTurn>,
        temperature: Float,
        maxTokens: Int,
        retries: Int
    ): Result<CompletionResult>
    suspend fun clearKeys()
}

interface ActivityRepository {
    fun logs(): Flow<List<RequestLog>>
    fun drafts(): Flow<List<Draft>>
    fun stats(): Flow<DashboardStats>
    suspend fun log(entry: RequestLog)
    suspend fun addDraft(chatId: String, chatTitle: String, incoming: String, proposed: String)
    suspend fun removeDraft(id: Long)
    suspend fun draft(id: Long): Draft?
    suspend fun recordAnswered(chatId: String, latencyMs: Long)
    suspend fun answeredInLastHour(chatId: String): Int
    suspend fun clearAll()
}
