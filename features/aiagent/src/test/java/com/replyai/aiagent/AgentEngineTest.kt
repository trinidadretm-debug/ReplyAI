package com.replyai.aiagent

import com.replyai.domain.model.*
import com.replyai.domain.repository.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.lang.reflect.Proxy
import java.util.concurrent.CopyOnWriteArrayList

/** Prueba el motor con repositorios falsos: qué se envía, qué se descarta y por qué. */
class AgentEngineTest {
    private val incoming = MutableSharedFlow<IncomingMessage>(extraBufferCapacity = 16)
    private val agent = MutableStateFlow(AgentSettings(enabled = true, useKnowledge = false))
    private val rules = MutableStateFlow(AgentRules(delayMinSec = 0, delayMaxSec = 0, markAsRead = false))
    private val primary = MutableStateFlow<ModelRef?>(ModelRef("p", "m"))
    private val sent = CopyOnWriteArrayList<String>()
    private val logs = CopyOnWriteArrayList<RequestLog>()
    private val drafts = CopyOnWriteArrayList<String>()
    private val alerts = CopyOnWriteArrayList<String>()
    private val paused = MutableStateFlow(false)
    private val history = CopyOnWriteArrayList<ChatMessage>()
    private val booked = CopyOnWriteArrayList<Appointment>()
    private val config = MutableStateFlow(AppointmentSettings(days = (1..7).toSet(), startMinute = 0, endMinute = 24 * 60 - 1, responsibleChatId = BOSS))
    private val toBoss = CopyOnWriteArrayList<String>()
    private val calls = java.util.concurrent.atomic.AtomicInteger()
    private val replies = CopyOnWriteArrayList<String>()
    @Volatile private var bossFails = false
    private val aiCalled = CompletableDeferred<Unit>()
    @Volatile private var aiResult: CompletableDeferred<Result<CompletionResult>> =
        CompletableDeferred(Result.success(CompletionResult("respuesta IA", "P", "m", 1, 1, 5)))

    /** Implementa solo los métodos indicados; el resto devuelve Unit/null. */
    private inline fun <reified T> fake(crossinline on: (String, Array<Any?>) -> Any?): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, m, a -> on(m.name, a ?: emptyArray()) } as T

    private val whatsApp = fake<WhatsAppRepository> { name, _ -> if (name == "getIncomingMessages") incoming else Unit }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var engine: AgentEngine

    @Before fun setUp() {
        val wa = object : WhatsAppRepository by whatsApp {
            override suspend fun sendText(chatId: String, text: String): Result<String> {
                if (chatId == BOSS) { if (bossFails) return Result.failure(IllegalStateException("sin conexión")); toBoss += text } else sent += text
                return Result.success("id${sent.size + toBoss.size}")
            }
        }
        val chats = object : ChatRepository by fake<ChatRepository>({ _, _ -> Unit }) {
            override suspend fun chatTitle(chatId: String) = "Ana"
            override suspend fun isAiPaused(chatId: String) = paused.value
            override suspend fun isSelected(chatId: String) = false
            override suspend fun setAiPaused(chatId: String, paused: Boolean, reason: String?, untilMs: Long?) { this@AgentEngineTest.paused.value = paused }
            override suspend fun recentMessages(chatId: String, limit: Int) = history.toList()
            override suspend fun phoneOf(chatId: String): String? = chatId.substringBefore("@")
            override suspend fun isSameContact(chatId: String, otherChatId: String) = chatId == otherChatId
        }
        val settings = fake<SettingsRepository> { name, _ ->
            when (name) {
                "getAgentSettings" -> agent
                "getRules" -> rules
                "getPrimaryModel" -> primary
                "getFallbackModel" -> flowOf<ModelRef?>(null)
                "getAppointments" -> config
                "getLanguage" -> flowOf("auto")
                else -> Unit
            }
        }
        val providers = object : ProviderRepository by fake<ProviderRepository>({ _, _ -> Unit }) {
            override suspend fun complete(system: String, turns: List<ChatTurn>, temperature: Float, maxTokens: Int, retries: Int): Result<CompletionResult> {
                calls.incrementAndGet()
                aiCalled.complete(Unit)
                if (replies.isNotEmpty()) return Result.success(CompletionResult(replies.removeAt(0), "P", "m", 1, 1, 5))
                return aiResult.await()
            }
        }
        val activity = object : ActivityRepository by fake<ActivityRepository>({ _, _ -> Unit }) {
            override suspend fun log(entry: RequestLog) { logs += entry }
            override suspend fun answeredInLastHour(chatId: String) = 0
            override suspend fun draft(id: Long) = Draft(id, "c@s.whatsapp.net", "Ana", "confirmo", drafts.last(), 0)
            override suspend fun addDraft(chatId: String, chatTitle: String, incoming: String, proposed: String) { drafts += proposed }
        }
        val notifier = object : OwnerNotifier {
            override fun chatNeedsAttention(chatId: String, chatTitle: String, reason: String) { alerts += reason }
        }
        val appointments = object : AppointmentRepository by fake<AppointmentRepository>({ _, _ -> Unit }) {
            override suspend fun upcoming() = booked.filter { it.status == AppointmentStatus.SCHEDULED }
            override suspend fun add(appointment: Appointment): Long { booked += appointment.copy(id = booked.size + 1L); return booked.size.toLong() }
            override suspend fun setStatus(id: Long, status: AppointmentStatus) { booked.replaceAll { if (it.id == id) it.copy(status = status) else it } }
            override suspend fun setForwarded(id: Long) { booked.replaceAll { if (it.id == id) it.copy(forwarded = true) else it } }
        }
        engine = AgentEngine(wa, chats, settings, fake { _, _ -> Unit }, providers, activity, notifier, AppointmentDesk(appointments, chats, settings))
        engine.groupWindowMs = 150
        engine.start(scope)
        runBlocking { withTimeout(5_000) { incoming.subscriptionCount.first { it > 0 } } }
    }

    @After fun tearDown() { engine.stop(); scope.cancel() }

    private fun receive(text: String, fromMe: Boolean = false, ageMs: Long = 0, chatId: String = "c@s.whatsapp.net") = runBlocking {
        incoming.emit(
            IncomingMessage("in-$text", chatId, "c", "Ana", fromMe, false, false, false,
                System.currentTimeMillis() - ageMs, MessageType.TEXT, text, null, null, null)
        )
    }

    private fun waitUntil(what: String, cond: () -> Boolean) = runBlocking {
        withTimeoutOrNull(5_000) { while (!cond()) delay(10) } ?: fail("No ocurrió: $what (enviado=$sent, logs=${logs.map { it.error }})")
    }

    private fun waitLog(text: String) = waitUntil("log «$text»") { logs.any { it.error?.contains(text) == true } }

    @Test fun `responde un mensaje normal`() {
        receive("hola")
        waitUntil("envío") { sent == listOf("respuesta IA") }
    }

    @Test fun `apagado no envia nada`() {
        agent.value = agent.value.copy(enabled = false)
        receive("hola"); waitLog("apagado")
        assertTrue(sent.isEmpty())
    }

    @Test fun `sin modelo no envia ni el mensaje por defecto`() {
        primary.value = null
        receive("hola"); waitLog("ningún modelo")
        assertTrue(sent.isEmpty())
    }

    @Test fun `si el modelo falla se envia el mensaje por defecto`() {
        aiResult = CompletableDeferred(Result.failure(IllegalStateException("x")))
        receive("hola")
        waitUntil("mensaje por defecto") { sent == listOf(agent.value.fallbackMessage) }
    }

    private fun duringGeneration(expectedLog: String, action: () -> Unit) {
        aiResult = CompletableDeferred()
        receive("hola")
        runBlocking { withTimeout(5_000) { aiCalled.await() } }
        action()
        aiResult.complete(Result.success(CompletionResult("tarde", "P", "m", 1, 1, 5)))
        waitLog(expectedLog)
        assertTrue("$sent", "tarde" !in sent)
        assertTrue(drafts.isEmpty())
    }

    @Test fun `si el dueno contesta desde su telefono se descarta la respuesta`() = duringGeneration("ya respondiste tú") {
        receive("ya te atiendo", fromMe = true)
        waitUntil("pausa") { paused.value }
    }

    @Test fun `si el dueno contesta se descarta aunque no pause el chat`() {
        rules.value = rules.value.copy(pauseOnManualReply = false)
        duringGeneration("ya respondiste tú") { runBlocking { engine.replyManually("c@s.whatsapp.net", "yo") } }
        assertEquals(listOf("yo"), sent.toList())
    }

    @Test fun `apagar el agente mientras genera descarta la respuesta`() =
        duringGeneration("apagado") { agent.value = agent.value.copy(enabled = false) }

    @Test fun `pausar el chat mientras genera descarta la respuesta`() = duringGeneration("pausada") { paused.value = true }

    @Test fun `ignora mensajes atrasados`() {
        receive("hola", ageMs = 11 * 60_000); waitLog("retraso")
        assertTrue(sent.isEmpty())
        receive("reciente", ageMs = 60_000)
        waitUntil("envío") { sent == listOf("respuesta IA") }
    }

    @Test fun `en modo borrador un mensaje atrasado queda como borrador`() {
        agent.value = agent.value.copy(mode = AgentMode.DRAFT)
        receive("hola", ageMs = 11 * 60_000)
        waitUntil("borrador") { drafts == listOf("respuesta IA") }
        assertTrue(sent.isEmpty())
    }

    @Test fun `pedir una persona avisa al dueno pausa y envia el mensaje de transferencia`() {
        receive("quiero hablar con una persona")
        waitUntil("transferencia") { sent == listOf(rules.value.handoffMessage) }
        assertTrue(paused.value)
        assertEquals(1, alerts.size)
    }

    @Test fun `una peticion atrasada de persona avisa sin escribir al cliente`() {
        receive("quiero hablar con una persona", ageMs = 11 * 60_000)
        waitUntil("aviso") { alerts.size == 1 }
        receive("hola"); waitLog("pausada")
        assertTrue(sent.isEmpty())
    }

    private fun alreadySent(text: String) {
        history += ChatMessage("h${history.size}", "c", "me", null, true, System.currentTimeMillis() - 1000, MessageType.TEXT, text, null, true, null)
    }

    private val slot = java.time.LocalDate.now().plusDays(1).atTime(10, 0)
    private fun mark(extra: String = "") = "[[CITA|fecha=${slot.toLocalDate()}|hora=10:00|nombre=Ana|servicio=Corte|notas=$extra]]\n"

    @Test fun `si repite una respuesta pide otra distinta`() {
        alreadySent("El corte cuesta veinte dólares y dura media hora")
        replies += listOf("El corte cuesta veinte dólares y dura media hora.", "Son veinte dólares; ¿le reservo un turno?")
        receive("precio")
        waitUntil("envío") { sent == listOf("Son veinte dólares; ¿le reservo un turno?") }
        assertEquals(2, calls.get())
    }

    @Test fun `si insiste en repetir no envia y avisa`() {
        alreadySent("El corte cuesta veinte dólares y dura media hora")
        repeat(2) { replies += "El corte cuesta veinte dólares y dura media hora" }
        receive("precio"); waitLog("repetía")
        waitUntil("aviso") { alerts.size == 1 }
        assertTrue(sent.isEmpty())
    }

    @Test fun `el mensaje por defecto no se repite`() {
        alreadySent(agent.value.fallbackMessage)
        aiResult = CompletableDeferred(Result.failure(IllegalStateException("x")))
        receive("hola"); waitLog("mismo mensaje automático")
        assertTrue(sent.isEmpty())
    }

    @Test fun `varios mensajes seguidos reciben una sola respuesta`() {
        receive("hola"); receive("una pregunta"); receive("precio?")
        waitUntil("envío") { sent.size == 1 }
        runBlocking { delay(500) }
        assertEquals(1, sent.size)
        assertEquals("hola\nuna pregunta\nprecio?", logs.single().incoming)
    }

    @Test fun `registra la cita y la envia al responsable`() {
        replies += mark() + "Listo, Ana."
        receive("confirmo")
        waitUntil("cita enviada") { booked.singleOrNull()?.forwarded == true }
        assertEquals(listOf("Listo, Ana."), sent.toList())
        assertEquals(slot, AppointmentPlanner.local(booked.single().startsAt))
        assertTrue(toBoss.single(), "Ana" in toBoss.single() && "Corte" in toBoss.single())
        assertEquals(1, alerts.size)
    }

    @Test fun `si falla el envio al responsable la cita queda guardada sin enviar`() {
        bossFails = true
        replies += mark() + "Listo."
        receive("confirmo")
        waitUntil("aviso") { alerts.size == 1 }
        assertFalse(booked.single().forwarded)
    }

    @Test fun `no confirma una hora ocupada`() {
        booked += Appointment(1, "otro", "Luis", null, "Corte", "", AppointmentPlanner.millis(slot), 30, AppointmentStatus.SCHEDULED, true, 0)
        replies += mark() + "Su cita quedó registrada."
        receive("confirmo")
        waitUntil("rechazo") { sent.size == 1 }
        assertTrue(sent.single(), "ya está ocupada" in sent.single())
        assertEquals(1, booked.size)
        assertTrue(toBoss.isEmpty())
    }

    @Test fun `en borrador la cita se registra al aprobar`() {
        agent.value = agent.value.copy(mode = AgentMode.DRAFT)
        replies += mark() + "Listo."
        receive("confirmo")
        waitUntil("borrador") { drafts.size == 1 }
        assertTrue(booked.isEmpty() && "[[CITA" in drafts.single())
        assertTrue(runBlocking { engine.approveDraft(1, "Listo, Ana.") }.isSuccess)
        assertEquals(listOf("Listo, Ana."), sent.toList())
        assertTrue(booked.single().forwarded && toBoss.size == 1)
    }

    @Test fun `la IA puede pasar el chat al responsable`() {
        replies += "[[PERSONA|motivo=reembolso]] Le atenderá una persona."
        receive("quiero mi dinero")
        waitUntil("aviso al responsable") { toBoss.size == 1 }
        assertTrue("reembolso" in toBoss.single() && paused.value)
        assertEquals(listOf("Le atenderá una persona."), sent.toList())
    }

    @Test fun `nunca responde al chat responsable`() {
        receive("ok, gracias", chatId = BOSS)
        receive("hola")
        waitUntil("envío") { sent.size == 1 }
        assertTrue(toBoss.isEmpty())
        assertEquals(1, calls.get())
    }

    private companion object { const val BOSS = "boss@s.whatsapp.net" }
}
