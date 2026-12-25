package com.replyai.aiagent.provider

import com.replyai.data.db.ProviderEntity
import com.replyai.data.db.ReplyDatabase
import com.replyai.data.secure.SecretStore
import com.replyai.domain.model.*
import com.replyai.domain.repository.ProviderRepository
import com.replyai.domain.repository.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Proveedores preconfigurados (Anthropic, OpenAI, Ollama Cloud, OpenRouter) + personalizados compatibles con OpenAI.
 * El usuario solo pega su API key: los endpoints van incluidos y los modelos se detectan consultando /models.
 */
@Singleton
class ProviderRepositoryImpl @Inject constructor(
    private val db: ReplyDatabase,
    private val secrets: SecretStore,
    private val settings: SettingsRepository,
    private val api: AiHttpApi
) : ProviderRepository {

    private val dao get() = db.providerDao()

    init {
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            dao.insertIgnore(
                listOf(
                    ProviderEntity("anthropic", ProviderKind.ANTHROPIC.name, ProviderKind.ANTHROPIC.displayName, ProviderKind.ANTHROPIC.defaultBaseUrl, sortOrder = 0),
                    ProviderEntity("openai", ProviderKind.OPENAI.name, ProviderKind.OPENAI.displayName, ProviderKind.OPENAI.defaultBaseUrl, sortOrder = 1),
                    ProviderEntity("ollama", ProviderKind.OLLAMA_CLOUD.name, ProviderKind.OLLAMA_CLOUD.displayName, ProviderKind.OLLAMA_CLOUD.defaultBaseUrl, sortOrder = 2),
                    ProviderEntity("openrouter", ProviderKind.OPENROUTER.name, ProviderKind.OPENROUTER.displayName, ProviderKind.OPENROUTER.defaultBaseUrl, sortOrder = 3),
                    ProviderEntity("groq", ProviderKind.GROQ.name, ProviderKind.GROQ.displayName, ProviderKind.GROQ.defaultBaseUrl, sortOrder = 4),
                    ProviderEntity("mistral", ProviderKind.MISTRAL.name, ProviderKind.MISTRAL.displayName, ProviderKind.MISTRAL.defaultBaseUrl, sortOrder = 5),
                    ProviderEntity("gemini", ProviderKind.GEMINI.name, ProviderKind.GEMINI.displayName, ProviderKind.GEMINI.defaultBaseUrl, sortOrder = 6),
                    ProviderEntity("cerebras", ProviderKind.CEREBRAS.name, ProviderKind.CEREBRAS.displayName, ProviderKind.CEREBRAS.defaultBaseUrl, sortOrder = 7),
                    ProviderEntity("lmstudio", ProviderKind.LM_STUDIO.name, ProviderKind.LM_STUDIO.displayName, ProviderKind.LM_STUDIO.defaultBaseUrl, sortOrder = 8)
                )
            )
        }
    }

    private fun clientFor(kind: ProviderKind): AiProvider = when (kind) {
        ProviderKind.ANTHROPIC -> AnthropicProvider(api)
        ProviderKind.OPENAI -> OpenAiCompatibleProvider(api, OpenAiCompatibleProvider.Flavor.OPENAI)
        ProviderKind.OPENROUTER -> OpenAiCompatibleProvider(api, OpenAiCompatibleProvider.Flavor.OPENROUTER)
        ProviderKind.OLLAMA_CLOUD -> OpenAiCompatibleProvider(api, OpenAiCompatibleProvider.Flavor.OLLAMA)
        ProviderKind.GROQ -> OpenAiCompatibleProvider(api, OpenAiCompatibleProvider.Flavor.GROQ)
        ProviderKind.MISTRAL -> OpenAiCompatibleProvider(api, OpenAiCompatibleProvider.Flavor.MISTRAL)
        ProviderKind.GEMINI -> OpenAiCompatibleProvider(api, OpenAiCompatibleProvider.Flavor.GEMINI)
        ProviderKind.CEREBRAS -> OpenAiCompatibleProvider(api, OpenAiCompatibleProvider.Flavor.CEREBRAS)
        ProviderKind.LM_STUDIO -> OpenAiCompatibleProvider(api, OpenAiCompatibleProvider.Flavor.LOCAL)
        ProviderKind.CUSTOM -> OpenAiCompatibleProvider(api, OpenAiCompatibleProvider.Flavor.GENERIC)
    }

    override fun providers(): Flow<List<ProviderConfig>> =
        combine(dao.observeAll(), dao.observeAllModels()) { providers, models ->
            val counts = models.groupingBy { it.providerId }.eachCount()
            providers.map { p ->
                val hasKey = secrets.apiKey(p.id) != null
                ProviderConfig(
                    id = p.id, kind = ProviderKind.valueOf(p.kind), name = p.name, baseUrl = p.baseUrl, hasKey = hasKey,
                    status = if (!hasKey && ProviderKind.valueOf(p.kind).needsKey) ProviderStatus.NOT_CONFIGURED else ProviderStatus.valueOf(p.status),
                    statusMessage = p.statusMessage, modelCount = counts[p.id] ?: 0
                )
            }
        }

    override fun models(providerId: String): Flow<List<AiModel>> = dao.observeModels(providerId).map { it.map(::toModel) }

    override fun allModels(): Flow<List<AiModel>> = dao.observeAllModels().map { it.map(::toModel) }

    private fun toModel(m: com.replyai.data.db.ModelEntity) =
        AiModel(m.providerId, m.id, m.name, m.contextLength, m.vision, m.free, m.promptPrice, m.completionPrice)

    override suspend fun saveApiKey(providerId: String, apiKey: String) {
        if (apiKey.isBlank()) secrets.removeApiKey(providerId) else secrets.setApiKey(providerId, apiKey)
        dao.setStatus(providerId, ProviderStatus.NOT_CONFIGURED.name, null)
    }

    override suspend fun hasApiKey(providerId: String): Boolean = secrets.apiKey(providerId) != null

    override suspend fun maskedKey(providerId: String): String? = secrets.apiKey(providerId)?.let {
        if (it.length <= 8) "••••" else it.take(6) + "••••••••" + it.takeLast(4)
    }

    override suspend fun verify(providerId: String): Result<Int> = withContext(Dispatchers.IO) {
        val p = dao.get(providerId) ?: return@withContext Result.failure(IllegalArgumentException("Proveedor no encontrado"))
        val kind = ProviderKind.valueOf(p.kind)
        val key = secrets.apiKey(providerId).orEmpty()
        if (key.isBlank() && kind.needsKey) return@withContext Result.failure(IllegalStateException("Pega tu API key primero"))
        runCatching {
            val models = clientFor(kind).listModels(providerId, p.baseUrl, key)
            if (models.isEmpty()) throw IllegalStateException("El proveedor no devolvió modelos")
            dao.replaceModels(providerId, models)
            dao.setStatus(providerId, ProviderStatus.CONNECTED.name, "${models.size} modelos detectados")
            autoSelect(providerId, models.map(::toModel))
            models.size
        }.recoverCatching {
            // readable() consume el cuerpo del error: se lee una sola vez
            val readable = it.readable()
            dao.setStatus(providerId, ProviderStatus.ERROR.name, readable)
            throw IllegalStateException(readable)
        }
    }

    /** Si aún no hay modelo principal, elige uno razonable del primer proveedor verificado. */
    private suspend fun autoSelect(providerId: String, models: List<AiModel>) {
        if (settings.primaryModel.first() != null) return
        val preferred = listOf("claude-haiku", "claude-3-5-haiku", "gpt-4o-mini", "gpt-4.1-mini", "gemini-flash-latest", "gemini-2.5-flash", "gpt-oss", "llama-3.3-70b", "mistral-small-latest")
        val pick = preferred.firstNotNullOfOrNull { p -> models.firstOrNull { it.id.contains(p) } }
            ?: models.firstOrNull { it.free } ?: models.first()
        settings.setPrimaryModel(ModelRef(providerId, pick.id))
    }

    override suspend fun addCustom(name: String, baseUrl: String, apiKey: String): String {
        val id = "custom_" + UUID.randomUUID().toString().take(8)
        dao.upsert(ProviderEntity(id, ProviderKind.CUSTOM.name, name.ifBlank { "Personalizado" }, baseUrl.trim().trimEnd('/'), sortOrder = 10))
        if (apiKey.isNotBlank()) secrets.setApiKey(id, apiKey)
        return id
    }

    override suspend fun setBaseUrl(providerId: String, baseUrl: String) {
        val url = baseUrl.trim().trimEnd('/')
        if (url.isNotBlank()) dao.setBaseUrl(providerId, url)
    }

    override suspend fun removeCustom(providerId: String) {
        disconnect(providerId)
        dao.delete(providerId)
    }

    override suspend fun disconnect(providerId: String) {
        secrets.removeApiKey(providerId)
        dao.deleteModels(providerId)
        dao.setStatus(providerId, ProviderStatus.NOT_CONFIGURED.name, null)
        val fallback = settings.fallbackModel.first()
        if (fallback?.providerId == providerId) settings.setFallbackModel(null)
        if (settings.primaryModel.first()?.providerId == providerId) {
            // Si el respaldo es de otro proveedor, pasa a ser el principal para que el agente siga respondiendo.
            val promoted = fallback?.takeIf { it.providerId != providerId }
            settings.setPrimaryModel(promoted)
            if (promoted != null) settings.setFallbackModel(null)
        }
    }

    override suspend fun testModel(ref: ModelRef): ModelTestResult = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        runCatching {
            call(ref, "Eres un asistente de prueba. Responde en español en una sola frase.", listOf(ChatTurn("user", "Hola, ¿me confirmas que funcionas?")), 0.3f, 80)
        }.fold(
            onSuccess = { ModelTestResult(true, it.text, System.currentTimeMillis() - start, null) },
            onFailure = { ModelTestResult(false, "", System.currentTimeMillis() - start, it.readable()) }
        )
    }

    private suspend fun call(ref: ModelRef, system: String, turns: List<ChatTurn>, temperature: Float, maxTokens: Int): CompletionResult {
        val p = dao.get(ref.providerId) ?: throw IllegalStateException("Proveedor eliminado")
        val kind = ProviderKind.valueOf(p.kind)
        val key = secrets.apiKey(p.id).orEmpty()
        val vision = dao.model(ref.providerId, ref.modelId)?.vision ?: false
        val start = System.currentTimeMillis()
        val raw = clientFor(kind).complete(p.baseUrl, key, ref.modelId, system, turns, temperature, maxTokens, vision)
        if (raw.text.isBlank()) throw IllegalStateException("El modelo devolvió una respuesta vacía")
        return CompletionResult(raw.text, p.name, ref.modelId, raw.inputTokens, raw.outputTokens, System.currentTimeMillis() - start)
    }

    override suspend fun complete(
        system: String, turns: List<ChatTurn>, temperature: Float, maxTokens: Int, retries: Int
    ): Result<CompletionResult> = withContext(Dispatchers.IO) {
        val candidates = listOfNotNull(settings.primaryModel.first(), settings.fallbackModel.first()).distinct()
        if (candidates.isEmpty()) return@withContext Result.failure(IllegalStateException("No hay modelo principal configurado"))
        var lastError: String? = null
        for (ref in candidates) {
            for (attempt in 0..retries.coerceAtLeast(0)) {
                try {
                    return@withContext Result.success(call(ref, system, turns, temperature, maxTokens))
                } catch (t: Throwable) {
                    val readable = t.readable()
                    lastError = readable
                    val status = (t as? retrofit2.HttpException)?.code()
                    // Key inválida, modelo inexistente o sin saldo: reintentar no sirve, pasar al respaldo
                    if (status == 401 || status == 403 || status == 404 || readable.isAccountLimitError()) break
                    if (attempt < retries) delay(1000L shl attempt)
                }
            }
        }
        Result.failure(IllegalStateException(lastError ?: "Error desconocido"))
    }

    override suspend fun clearKeys() {
        secrets.clear()
        dao.all().forEach { dao.setStatus(it.id, ProviderStatus.NOT_CONFIGURED.name, null) }
    }
}

/** Nombre corto del modelo para la UI ("Llama 3.3 70B (free)"). */
fun AiModel.shortName(): String = name.substringAfter(": ").ifBlank { id }

@Suppress("unused")
private fun ProviderEntity.kindEnum() = ProviderKind.valueOf(kind)
