package com.replyai.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class ProviderKind(
    val displayName: String,
    val defaultBaseUrl: String,
    val keyHelpUrl: String,
    /** false para servidores locales (LM Studio, personalizados), donde la key es opcional y la URL editable. */
    val needsKey: Boolean = true
) {
    ANTHROPIC("Anthropic · Claude", "https://api.anthropic.com", "https://console.anthropic.com/settings/keys"),
    OPENAI("OpenAI · GPT", "https://api.openai.com/v1", "https://platform.openai.com/api-keys"),
    OLLAMA_CLOUD("Ollama Cloud", "https://ollama.com/v1", "https://ollama.com/settings/keys"),
    OPENROUTER("OpenRouter", "https://openrouter.ai/api/v1", "https://openrouter.ai/settings/keys"),
    GROQ("Groq", "https://api.groq.com/openai/v1", "https://console.groq.com/keys"),
    MISTRAL("Mistral AI", "https://api.mistral.ai/v1", "https://console.mistral.ai/api-keys"),
    GEMINI("Google Gemini", "https://generativelanguage.googleapis.com/v1beta/openai", "https://aistudio.google.com/apikey"),
    CEREBRAS("Cerebras", "https://api.cerebras.ai/v1", "https://cloud.cerebras.ai/platform"),
    /** LM Studio en el PC: 10.0.2.2 es el PC anfitrión visto desde BlueStacks / el emulador; en un teléfono, la IP local del PC. */
    LM_STUDIO("LM Studio · local", "http://10.0.2.2:1234/v1", "", needsKey = false),
    CUSTOM("Personalizado", "", "", needsKey = false)
}

enum class ProviderStatus { NOT_CONFIGURED, CONNECTED, ERROR }

data class ProviderConfig(
    val id: String,
    val kind: ProviderKind,
    val name: String,
    val baseUrl: String,
    val hasKey: Boolean,
    val status: ProviderStatus,
    val statusMessage: String?,
    val modelCount: Int
)

data class AiModel(
    val providerId: String,
    val id: String,
    val name: String,
    val contextLength: Int?,
    val vision: Boolean,
    val free: Boolean,
    /** USD por millón de tokens, si el proveedor lo informa. */
    val promptPrice: Double?,
    val completionPrice: Double?
)

@Serializable
data class ModelRef(val providerId: String, val modelId: String)

data class ModelTestResult(val success: Boolean, val reply: String, val latencyMs: Long, val error: String?)

data class ChatTurn(val role: String, val text: String, val imagePath: String? = null)

data class CompletionResult(
    val text: String,
    val providerName: String,
    val model: String,
    val inputTokens: Int,
    val outputTokens: Int,
    val latencyMs: Long
)
