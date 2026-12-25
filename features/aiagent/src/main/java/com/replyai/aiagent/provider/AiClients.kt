package com.replyai.aiagent.provider

import android.util.Base64
import com.replyai.data.db.ModelEntity
import com.replyai.domain.model.ChatTurn
import kotlinx.serialization.json.*
import retrofit2.HttpException
import retrofit2.http.*
import java.io.File

/** API HTTP genérica: cada proveedor arma sus URLs y cabeceras; el usuario nunca configura endpoints. */
interface AiHttpApi {
    @GET
    suspend fun get(@Url url: String, @HeaderMap headers: Map<String, String>): JsonElement

    @POST
    suspend fun post(@Url url: String, @HeaderMap headers: Map<String, String>, @Body body: JsonElement): JsonElement
}

data class RawCompletion(val text: String, val inputTokens: Int, val outputTokens: Int)

/**
 * Abstracción de proveedor: listar modelos y generar una respuesta.
 * Para añadir un proveedor nuevo basta con implementar esta interfaz y registrarlo en [ProviderRepositoryImpl].
 */
interface AiProvider {
    suspend fun listModels(providerId: String, baseUrl: String, apiKey: String): List<ModelEntity>
    suspend fun complete(
        baseUrl: String, apiKey: String, model: String, system: String, turns: List<ChatTurn>,
        temperature: Float, maxTokens: Int, vision: Boolean
    ): RawCompletion
}

internal fun JsonObject.s(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
internal fun JsonObject.i(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull

/** Prefijo de los errores de saldo/cuota: la key es válida pero la cuenta no tiene crédito. */
internal const val NO_CREDIT_PREFIX = "La API key es válida, pero la cuenta no tiene saldo de API."

/** Prefijo de los errores de tope de uso (p. ej. el límite mensual gratuito de Ollama Cloud). */
internal const val USAGE_LIMIT_PREFIX = "La API key es válida, pero tu cuenta alcanzó su límite de uso."

/** Errores de cuenta (saldo o tope de uso): reintentar no sirve, hay que pasar al modelo de respaldo. */
internal fun String.isAccountLimitError() = startsWith(NO_CREDIT_PREFIX) || startsWith(USAGE_LIMIT_PREFIX)

/** El cuerpo de error de Retrofit solo se puede leer una vez: llamar a esta función una sola vez por excepción. */
internal fun Throwable.readable(): String = when (this) {
    is HttpException -> {
        val body = runCatching { response()?.errorBody()?.string() }.getOrNull().orEmpty()
        val msg = runCatching {
            val o = Json.parseToJsonElement(body).jsonObject
            (o["error"] as? JsonObject)?.s("message") ?: o.s("error") ?: o.s("message")
        }.getOrNull()
        val detail = msg?.let { "\n\nDetalle: $it" } ?: ""
        val usageLimit = listOf("usage limit", "monthly limit", "weekly limit", "hourly limit", "daily limit")
            .any { body.contains(it, ignoreCase = true) }
        val billing = code() == 402 || listOf("credit balance", "insufficient_quota", "billing", "quota", "credits")
            .any { body.contains(it, ignoreCase = true) }
        when {
            usageLimit -> USAGE_LIMIT_PREFIX + " Los modelos gratuitos tienen un tope de uso; espera a que se renueve, " +
                "mejora tu plan o añade créditos en la web del proveedor, o usa otro proveedor (por ejemplo, " +
                "OpenRouter con modelos :free)." + detail
            billing -> NO_CREDIT_PREFIX + " Recarga saldo en la consola del proveedor o elige otro proveedor o un modelo " +
                "gratuito. Ojo: las suscripciones Claude Pro/Max y ChatGPT Plus no incluyen saldo de API, se pagan aparte." + detail
            else -> when (code()) {
            401, 403 ->"API key inválida o sin permisos" + (msg?.let { ": $it" } ?: "")
            404 -> "Modelo o endpoint no encontrado" + (msg?.let { ": $it" } ?: "")
            429 -> "Límite de uso alcanzado (429)" + (msg?.let { ": $it" } ?: "")
            else -> "HTTP ${code()}" + (msg?.let { ": $it" } ?: "")
            }
        }
    }
    is java.net.ConnectException, is java.net.NoRouteToHostException ->
        "No se pudo conectar con el servidor. Si es LM Studio u Ollama local: ábrelo, inicia el servidor " +
            "(Developer → Start Server), activa «Serve on Local Network» y revisa la IP y el puerto de la URL."
    is java.net.UnknownHostException -> "Sin conexión a internet"
    is java.net.SocketTimeoutException -> "Tiempo de espera agotado"
    else -> message ?: javaClass.simpleName
}

private fun imageBase64(path: String?): Pair<String, String>? {
    if (path == null) return null
    val file = File(path)
    if (!file.exists() || file.length() > 5_000_000) return null
    val mime = if (path.endsWith(".png")) "image/png" else "image/jpeg"
    return mime to Base64.encodeToString(file.readBytes(), Base64.NO_WRAP)
}

/** Une turnos consecutivos del mismo rol y garantiza que la conversación empiece por el usuario. */
internal fun normalizeTurns(turns: List<ChatTurn>): List<ChatTurn> {
    val merged = mutableListOf<ChatTurn>()
    for (t in turns) {
        val last = merged.lastOrNull()
        if (last != null && last.role == t.role) {
            merged[merged.size - 1] = last.copy(text = last.text + "\n" + t.text, imagePath = t.imagePath ?: last.imagePath)
        } else merged += t
    }
    while (merged.firstOrNull()?.role == "assistant") merged.removeAt(0)
    return merged
}

class AnthropicProvider(private val api: AiHttpApi) : AiProvider {
    private fun headers(key: String) = mapOf("x-api-key" to key, "anthropic-version" to "2023-06-01")

    override suspend fun listModels(providerId: String, baseUrl: String, apiKey: String): List<ModelEntity> {
        val out = mutableListOf<ModelEntity>()
        var after: String? = null
        do {
            val url = "$baseUrl/v1/models?limit=1000" + (after?.let { "&after_id=$it" } ?: "")
            val res = api.get(url, headers(apiKey)).jsonObject
            res["data"]?.jsonArray?.forEach { el ->
                val o = el.jsonObject
                val id = o.s("id") ?: return@forEach
                out += ModelEntity(
                    providerId = providerId, id = id, name = o.s("display_name") ?: id,
                    contextLength = o.i("max_input_tokens") ?: 200_000, vision = true, free = false
                )
            }
            after = if ((res["has_more"] as? JsonPrimitive)?.booleanOrNull == true) res.s("last_id") else null
        } while (after != null)
        return out
    }

    override suspend fun complete(
        baseUrl: String, apiKey: String, model: String, system: String, turns: List<ChatTurn>,
        temperature: Float, maxTokens: Int, vision: Boolean
    ): RawCompletion {
        val body = buildJsonObject {
            put("model", model)
            if (acceptsTemperature(model)) {
                put("max_tokens", maxTokens)
                put("temperature", temperature.toDouble().coerceIn(0.0, 1.0))
            } else {
                // Los modelos nuevos rechazan temperature y razonan antes de contestar; ese razonamiento gasta max_tokens.
                // Se pide poco esfuerzo y se deja margen para que la respuesta no llegue vacía o cortada.
                put("max_tokens", maxTokens + THINKING_HEADROOM)
                putJsonObject("output_config") { put("effort", "low") }
            }
            put("system", system)
            putJsonArray("messages") {
                normalizeTurns(turns).forEach { t ->
                    addJsonObject {
                        put("role", t.role)
                        val img = if (vision) imageBase64(t.imagePath) else null
                        if (img == null) put("content", t.text.ifBlank { "(sin texto)" })
                        else putJsonArray("content") {
                            addJsonObject {
                                put("type", "image")
                                putJsonObject("source") { put("type", "base64"); put("media_type", img.first); put("data", img.second) }
                            }
                            addJsonObject { put("type", "text"); put("text", t.text.ifBlank { "El cliente envió esta imagen." }) }
                        }
                    }
                }
            }
        }
        val res = api.post("$baseUrl/v1/messages", headers(apiKey), body).jsonObject
        if (res.s("stop_reason") == "refusal") throw IllegalStateException("El modelo rechazó responder a este mensaje")
        val text = res["content"]?.jsonArray.orEmpty()
            .mapNotNull { it.jsonObject.takeIf { o -> o.s("type") == "text" }?.s("text") }
            .joinToString("").trim()
        val usage = res["usage"]?.jsonObject
        return RawCompletion(text, usage?.i("input_tokens") ?: 0, usage?.i("output_tokens") ?: 0)
    }

    companion object {
        internal const val THINKING_HEADROOM = 4_000
        private val LEGACY_4 = Regex("claude-(?:opus|sonnet|haiku)-4(?:-(\\d{1,2}))?(?:-\\d{8})?")

        /** Solo Claude 3.x y 4.0–4.6 aceptan temperature. Un modelo desconocido se trata como nuevo. */
        internal fun acceptsTemperature(model: String): Boolean {
            if (model.startsWith("claude-3")) return true
            val m = LEGACY_4.matchEntire(model) ?: return false
            return (m.groupValues[1].toIntOrNull() ?: 0) <= 6
        }
    }
}

/** OpenAI, OpenRouter, Ollama Cloud y cualquier servidor compatible con la API de OpenAI. */
class OpenAiCompatibleProvider(
    private val api: AiHttpApi,
    private val flavor: Flavor
) : AiProvider {
    enum class Flavor { OPENAI, OPENROUTER, OLLAMA, GROQ, MISTRAL, GEMINI, CEREBRAS, LOCAL, GENERIC }

    private fun headers(key: String): Map<String, String> = buildMap {
        if (key.isNotBlank()) put("Authorization", "Bearer $key")
        if (flavor == Flavor.OPENROUTER) {
            put("HTTP-Referer", "https://replyai.app")
            put("X-Title", "ReplyAI")
        }
    }

    override suspend fun listModels(providerId: String, baseUrl: String, apiKey: String): List<ModelEntity> {
        val res = api.get("${baseUrl.trimEnd('/')}/models", headers(apiKey))
        val data = (res as? JsonObject)?.get("data")?.jsonArray ?: (res as? JsonArray) ?: JsonArray(emptyList())
        return data.mapNotNull { el ->
            val o = el.jsonObject
            // Gemini devuelve "models/gemini-2.5-flash"; el endpoint de chat espera el id sin prefijo
            val id = o.s("id")?.removePrefix("models/") ?: return@mapNotNull null
            if (flavor == Flavor.GEMINI && !isGeminiChatModel(id)) return@mapNotNull null
            if (flavor == Flavor.OPENAI && !isOpenAiChatModel(id)) return@mapNotNull null
            // Groq y Mistral también listan modelos de audio, OCR, embeddings y moderación: solo dejamos los de chat
            if (flavor == Flavor.GROQ && (o["active"] as? JsonPrimitive)?.booleanOrNull == false) return@mapNotNull null
            if (flavor == Flavor.GROQ && listOf("whisper", "tts", "playai", "orpheus", "guard").any { it in id }) return@mapNotNull null
            val capabilities = o["capabilities"] as? JsonObject
            if (flavor == Flavor.MISTRAL && (capabilities?.get("completion_chat") as? JsonPrimitive)?.booleanOrNull != true) return@mapNotNull null
            val pricing = o["pricing"] as? JsonObject
            val prompt = pricing?.s("prompt")?.toDoubleOrNull()
            val completion = pricing?.s("completion")?.toDoubleOrNull()
            val modalities = ((o["architecture"] as? JsonObject)?.get("input_modalities") as? JsonArray)
                ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()
            // Ollama no publica precios: en Ollama Cloud todos los modelos entran en el plan gratuito (con límites de uso)
            // y un servidor Ollama local (:11434) no cobra nada.
            val ollama = flavor == Flavor.OLLAMA || (flavor == Flavor.GENERIC && ":11434" in baseUrl)
            // Groq y Mistral (plan «Experiment») dan todos sus modelos gratis con límites de uso por minuto/día.
            // Gemini: el plan gratis de AI Studio cubre Flash, Flash-Lite y Gemma (Pro suele ser de pago). Cerebras: todos con cuota diaria.
            val geminiFree = flavor == Flavor.GEMINI && ("flash" in id || "gemma" in id)
            val freeTier = ollama || geminiFree || flavor == Flavor.GROQ || flavor == Flavor.MISTRAL || flavor == Flavor.CEREBRAS
            val free = freeTier || flavor == Flavor.LOCAL || id.endsWith(":free") || (prompt == 0.0 && completion == 0.0)
            ModelEntity(
                providerId = providerId,
                id = id,
                name = o.s("name") ?: id,
                contextLength = o.i("context_length") ?: o.i("context_window") ?: o.i("max_context_length")
                    ?: (if (flavor == Flavor.GEMINI && id.startsWith("gemini")) 1_000_000 else null) ?: knownContext(id),
                vision = "image" in modalities || (flavor == Flavor.GEMINI && id.startsWith("gemini")) || (capabilities?.get("vision") as? JsonPrimitive)?.booleanOrNull == true || guessVision(id),
                free = free,
                promptPrice = prompt?.times(1_000_000),
                completionPrice = completion?.times(1_000_000)
            )
        }
    }

    override suspend fun complete(
        baseUrl: String, apiKey: String, model: String, system: String, turns: List<ChatTurn>,
        temperature: Float, maxTokens: Int, vision: Boolean
    ): RawCompletion {
        val reasoning = flavor == Flavor.OPENAI && (model.startsWith("o") || model.startsWith("gpt-5"))
        val body = buildJsonObject {
            put("model", model)
            if (reasoning) put("max_completion_tokens", maxTokens) else {
                put("max_tokens", maxTokens)
                put("temperature", temperature.toDouble())
            }
            putJsonArray("messages") {
                addJsonObject { put("role", "system"); put("content", system) }
                normalizeTurns(turns).forEach { t ->
                    addJsonObject {
                        put("role", t.role)
                        val img = if (vision) imageBase64(t.imagePath) else null
                        if (img == null) put("content", t.text.ifBlank { "(sin texto)" })
                        else putJsonArray("content") {
                            addJsonObject { put("type", "text"); put("text", t.text.ifBlank { "El cliente envió esta imagen." }) }
                            addJsonObject {
                                put("type", "image_url")
                                putJsonObject("image_url") { put("url", "data:${img.first};base64,${img.second}") }
                            }
                        }
                    }
                }
            }
        }
        val res = api.post("${baseUrl.trimEnd('/')}/chat/completions", headers(apiKey), body).jsonObject
        (res["error"] as? JsonObject)?.let { throw IllegalStateException(it.s("message") ?: "Error del proveedor") }
        val message = res["choices"]?.jsonArray?.firstOrNull()?.jsonObject?.get("message")?.jsonObject
        val content = message?.get("content")
        val text = when (content) {
            is JsonPrimitive -> content.contentOrNull.orEmpty()
            is JsonArray -> content.mapNotNull { (it as? JsonObject)?.s("text") }.joinToString("")
            else -> ""
        }.trim()
        val usage = res["usage"] as? JsonObject
        return RawCompletion(text, usage?.i("prompt_tokens") ?: 0, usage?.i("completion_tokens") ?: 0)
    }

    /** Gemini lista también embeddings, Imagen, Veo, TTS y modelos de audio en vivo: solo dejamos los de texto/chat. */
    private fun isGeminiChatModel(id: String): Boolean =
        (id.startsWith("gemini") || id.startsWith("gemma")) &&
            listOf("embedding", "imagen", "veo", "tts", "live", "native-audio", "image", "aqa", "robotics", "computer-use").none { it in id }

    private fun isOpenAiChatModel(id: String): Boolean {
        val exclude = listOf("embedding", "whisper", "tts", "dall-e", "image", "moderation", "audio", "realtime", "transcribe", "search", "davinci", "babbage", "instruct")
        if (exclude.any { id.contains(it) }) return false
        return id.startsWith("gpt") || id.startsWith("o1") || id.startsWith("o3") || id.startsWith("o4") || id.startsWith("chatgpt")
    }

    private fun guessVision(id: String): Boolean {
        val l = id.lowercase()
        return listOf("gpt-4o", "gpt-4.1", "gpt-5", "o3", "o4", "vision", "-vl", "llava", "gemini", "claude", "pixtral", "gemma3", "qwen2.5vl", "llama4").any { l.contains(it) }
    }

    private fun knownContext(id: String): Int? = when {
        id.startsWith("gpt-4.1") -> 1_047_576
        id.startsWith("gpt-5") -> 400_000
        id.startsWith("gpt-4o") || id.startsWith("o1") || id.startsWith("o3") || id.startsWith("o4") -> 128_000
        id.startsWith("gpt-4") -> 8_192
        id.startsWith("gpt-3.5") -> 16_385
        else -> null
    }
}
