package com.replyai.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class AgentMode { AUTO, DRAFT }

@Serializable
enum class ResponseLength(val label: String, val maxSentences: Int) {
    SHORT("Corta", 3), MEDIUM("Media", 5), LONG("Larga", 8)
}

@Serializable
data class AgentSettings(
    /** Apagado hasta que el dueño lo active: al vincular WhatsApp no se debe escribir a nadie sin su permiso. */
    val enabled: Boolean = false,
    val prompt: String = PromptTemplates.DEFAULT_PROMPT,
    val templateId: String = PromptTemplates.CUSTOMER_SERVICE.id,
    val temperature: Float = 0.4f,
    val maxTokens: Int = 400,
    val responseLength: ResponseLength = ResponseLength.SHORT,
    val contextMessages: Int = 12,
    val useKnowledge: Boolean = true,
    val mode: AgentMode = AgentMode.AUTO,
    val fallbackEnabled: Boolean = true,
    val fallbackMessage: String = "Gracias por tu mensaje. En breve una persona del equipo te responderá.",
    val sendMediaToVision: Boolean = true,
    val mediaReply: String = "Recibí tu archivo. Por ahora solo puedo leer texto; ¿me cuentas en un mensaje lo que necesitas?",
    val retries: Int = 2
)

@Serializable
enum class ContactScope { ALL, ONLY_SELECTED, ALL_EXCEPT_SELECTED }

@Serializable
data class AgentRules(
    val scope: ContactScope = ContactScope.ALL,
    val ignoreGroups: Boolean = true,
    val ignoreStatus: Boolean = true,
    val scheduleEnabled: Boolean = false,
    val startMinute: Int = 8 * 60,
    val endMinute: Int = 20 * 60,
    /** ISO: 1 = lunes … 7 = domingo. */
    val activeDays: Set<Int> = (1..7).toSet(),
    val delayMinSec: Int = 3,
    val delayMaxSec: Int = 8,
    val markAsRead: Boolean = true,
    val maxPerContactPerHour: Int = 10,
    val pauseKeywords: List<String> = listOf("stop", "pausa"),
    val handoffKeywords: List<String> = DEFAULT_HANDOFF_KEYWORDS,
    val handoffMessage: String = "Te paso con una persona del equipo, en breve te responde.",
    val pauseOnManualReply: Boolean = true,
    val manualPauseMinutes: Int = 60
) {
    /**
     * Las primeras versiones guardaban palabras sueltas («persona») que saltaban con «¿precio por persona?».
     * Si el usuario no las cambió, se sustituyen por las frases actuales.
     */
    fun migrated(): AgentRules =
        if (handoffKeywords == LEGACY_HANDOFF_KEYWORDS) copy(handoffKeywords = DEFAULT_HANDOFF_KEYWORDS) else this

    companion object {
        val LEGACY_HANDOFF_KEYWORDS = listOf("humano", "persona", "asesor")
        val DEFAULT_HANDOFF_KEYWORDS = listOf(
            "hablar con una persona", "hablar con un humano", "hablar con un asesor", "hablar con alguien",
            "atención humana", "agente humano", "persona real", "quiero un asesor"
        )
    }
}

data class PromptTemplate(val id: String, val name: String, val prompt: String)

object PromptTemplates {
    const val DEFAULT_PROMPT =
        "Eres el asistente de atención al cliente del negocio. Responde siempre con amabilidad, claridad y en el idioma del cliente. " +
            "Usa solo la información de la biblioteca de conocimiento; si no sabes algo, dilo y ofrece pasar la consulta a una persona. " +
            "No inventes precios ni plazos. Respuestas cortas, máximo 3 frases."

    val CUSTOMER_SERVICE = PromptTemplate("customer_service", "Servicio al cliente", DEFAULT_PROMPT)

    val SALES = PromptTemplate(
        "sales", "Ventas",
        "Eres el asesor comercial del negocio por WhatsApp. Saluda con calidez, entiende qué busca el cliente y recomienda el producto o servicio adecuado " +
            "usando solo la información de la biblioteca de conocimiento. Destaca beneficios concretos, responde objeciones con honestidad y propone un siguiente paso " +
            "(reservar, comprar o agendar). No inventes precios, descuentos ni disponibilidad. Respuestas cortas, máximo 3 frases."
    )

    val SUPPORT = PromptTemplate(
        "support", "Soporte técnico",
        "Eres el técnico de soporte del negocio. Pregunta lo necesario para entender el problema y guía al cliente paso a paso con instrucciones claras y numeradas, " +
            "basándote solo en la biblioteca de conocimiento. Si el problema no se resuelve o no tienes la información, ofrece pasar el caso a una persona. " +
            "No inventes procedimientos. Respuestas cortas."
    )

    val AWAY = PromptTemplate(
        "away", "Ausente/Vacaciones",
        "El equipo está ausente en este momento. Agradece el mensaje, informa amablemente que no hay nadie disponible y que se responderá al regresar. " +
            "Si la biblioteca de conocimiento indica fechas de regreso u horarios, compártelos; si no, no inventes fechas. Respuesta de máximo 2 frases."
    )

    val all = listOf(CUSTOMER_SERVICE, SALES, SUPPORT, AWAY)

    fun byId(id: String): PromptTemplate? = all.firstOrNull { it.id == id }
}

data class Draft(
    val id: Long,
    val chatId: String,
    val chatTitle: String,
    val incomingText: String,
    /** Puede incluir marcas de [AgentReply]: se ejecutan al aprobar el borrador. */
    val proposedReply: String,
    val createdAt: Long
)

data class RequestLog(
    val id: Long,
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

data class DashboardStats(
    val answeredToday: Int,
    val avgLatencyMs: Long,
    val timeSavedMinutes: Int,
    /** Respondidos por día, lunes → domingo de la semana actual. */
    val weekly: List<Int>,
    val pendingDrafts: Int
)
