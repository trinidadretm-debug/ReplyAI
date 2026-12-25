package com.replyai.waclient

import android.content.Context
import android.util.Log
import com.replyai.data.db.ChatEntity
import com.replyai.data.db.ContactEntity
import com.replyai.data.db.MessageEntity
import com.replyai.data.db.ReplyDatabase
import com.replyai.domain.model.*
import com.replyai.domain.repository.WhatsAppRepository
import com.replyai.wabridge.Client
import com.replyai.wabridge.EventListener
import com.replyai.wabridge.Wabridge
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.*
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.min

/**
 * Cliente de WhatsApp sobre whatsmeow (Go, compilado con gomobile → wabridge.aar).
 *
 * - La sesión vive cifrada por el sistema en el almacenamiento privado de la app (filesDir/wa/whatsmeow.db,
 *   excluido de las copias de seguridad), así que tras reiniciar se reconecta sin volver a escanear.
 * - Los eventos del puente llegan como JSON y se traducen a estados, filas de Room y mensajes entrantes.
 * - Reconexión con backoff exponencial (2 s → 5 min) además de la reconexión interna de whatsmeow.
 */
@Singleton
class WhatsAppRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val db: ReplyDatabase
) : WhatsAppRepository {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true }
    private val clientMutex = Mutex()
    private var client: Client? = null

    private val _state = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
    override val connectionState: StateFlow<ConnectionState> = _state.asStateFlow()

    private val _sync = MutableStateFlow(SyncProgress())
    override val syncProgress: StateFlow<SyncProgress> = _sync.asStateFlow()

    private val _account = MutableStateFlow<LinkedAccount?>(null)
    override val account: StateFlow<LinkedAccount?> = _account.asStateFlow()

    private val _incoming = MutableSharedFlow<IncomingMessage>(extraBufferCapacity = 256)
    override val incomingMessages: SharedFlow<IncomingMessage> = _incoming.asSharedFlow()

    @Volatile private var userDisconnected = false
    @Volatile private var awaitingInitialSync = false
    private var reconnectJob: Job? = null
    private var syncWatchdog: Job? = null
    private var reconnectAttempt = 0
    private val historyLock = Mutex()

    private val dataDir: File get() = File(context.filesDir, "wa").apply { mkdirs() }

    private val listener = object : EventListener {
        override fun onEvent(eventType: String, payload: String) {
            scope.launch {
                runCatching { handle(eventType, json.parseToJsonElement(payload).jsonObject) }
                    .onFailure { Log.w(TAG, "evento $eventType: ${it.message}") }
            }
        }
    }

    private suspend fun bridge(): Client = clientMutex.withLock {
        client ?: Wabridge.newClient(dataDir.absolutePath, listener).also { client = it }
    }

    override fun isLinked(): Boolean = runCatching { runBlocking { bridge().isLoggedIn } }.getOrDefault(false)

    override suspend fun connect() {
        userDisconnected = false
        val c = bridge()
        if (c.isConnected) {
            if (c.isLoggedIn) _state.value = ConnectionState.Connected
            return
        }
        _state.value = ConnectionState.Connecting
        try {
            withContext(Dispatchers.IO) { c.connect() }
            if (c.isLoggedIn) reconnectAttempt = 0
        } catch (t: Throwable) {
            _state.value = ConnectionState.Error(t.message ?: "No se pudo conectar")
            scheduleReconnect()
        }
    }

    override fun disconnect() {
        userDisconnected = true
        reconnectJob?.cancel()
        client?.disconnect()
        _state.value = ConnectionState.Disconnected
    }

    override suspend fun requestPairingCode(phone: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            userDisconnected = false
            val code = bridge().pairPhone(phone)
            // Formato que muestra WhatsApp: XXXX-XXXX
            if (code.length == 8 && !code.contains('-')) code.substring(0, 4) + "-" + code.substring(4) else code
        }
    }

    override suspend fun logout() {
        userDisconnected = true
        reconnectJob?.cancel()
        withContext(Dispatchers.IO) {
            runCatching { client?.logout() }
            clientMutex.withLock { client = null }
        }
        _account.value = null
        _sync.value = SyncProgress()
        _state.value = ConnectionState.LoggedOut("Dispositivo desvinculado")
    }

    /** Vuelve a leer contactos y agenda del store de whatsmeow (el historial antiguo solo llega al vincular). */
    override suspend fun resync() {
        _sync.value = _sync.value.copy(phase = SyncPhase.IMPORTING, error = null)
        importContactsFromStore()
        refreshPhotos()
        _sync.value = _sync.value.copy(
            phase = SyncPhase.COMPLETED, percent = 100,
            chats = db.chatDao().count(), contacts = db.contactDao().count(), messages = db.messageDao().count()
        )
    }

    override suspend fun sendText(chatId: String, text: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching { bridge().sendText(chatId, text) }
    }

    override suspend fun sendTyping(chatId: String, typing: Boolean) {
        withContext(Dispatchers.IO) { runCatching { bridge().sendTyping(chatId, typing) } }
    }

    override suspend fun markAsRead(chatId: String, senderJid: String, messageId: String, timestampSec: Long) {
        withContext(Dispatchers.IO) { runCatching { bridge().markRead(chatId, senderJid, messageId, timestampSec) } }
    }

    override suspend fun refreshAccount() {
        val self = withContext(Dispatchers.IO) { runCatching { json.parseToJsonElement(bridge().selfJSON).jsonObject }.getOrNull() } ?: return
        val jid = self.str("jid") ?: return
        _account.value = LinkedAccount(
            jid = jid,
            phone = self.str("phone").orEmpty(),
            pushName = self.str("pushName").orEmpty(),
            status = self.str("status"),
            pictureUrl = self.str("pictureUrl")
        )
    }

    // ─── Eventos del puente ─────────────────────────────────────────────────

    private suspend fun handle(type: String, data: JsonObject) {
        when (type) {
            "qr" -> {
                val timeout = data.long("timeoutMs").takeIf { it > 0 } ?: 20_000L
                _state.value = ConnectionState.WaitingQr(data.str("code").orEmpty(), System.currentTimeMillis() + timeout, timeout)
            }
            "qr_timeout" -> {
                // Se agotaron los códigos: pedimos una nueva ronda automáticamente.
                client?.disconnect()
                if (!userDisconnected) { delay(500); connect() }
            }
            "pair_success" -> {
                awaitingInitialSync = true
                _state.value = ConnectionState.Scanned
                _sync.value = SyncProgress(phase = SyncPhase.WAITING)
            }
            "pair_error" -> _state.value = ConnectionState.Error(data.str("error") ?: "Error al vincular")
            "connected" -> onConnected()
            "disconnected", "keepalive_timeout" -> if (!userDisconnected && client?.isLoggedIn == true) {
                // whatsmeow suele reconectar solo en segundos (p. ej. justo después de vincular);
                // solo entramos en backoff propio si sigue sin conexión.
                delay(6_000)
                if (client?.isConnected != true && !userDisconnected) scheduleReconnect()
            }
            "connect_failure" -> {
                _state.value = ConnectionState.Error(data.str("message")?.takeIf { it.isNotBlank() } ?: "Fallo de conexión (${data.str("reason")})")
                scheduleReconnect()
            }
            "stream_replaced" -> _state.value = ConnectionState.Error("La sesión se abrió en otro lugar")
            "logged_out" -> onLoggedOut(data.str("reason") ?: "")
            "history_chat" -> historyLock.withLock { importHistoryChat(data) }
            "history_pushnames" -> data["items"]?.jsonArray?.forEach { item ->
                val o = item.jsonObject
                val jid = o.str("jid") ?: return@forEach
                upsertContact(jid, pushName = o.str("pushName"))
            }
            "history_progress" -> {
                val p = data.long("progress").toInt()
                updateCounts(percent = p.coerceIn(0, 100))
                if (p >= 100) finishInitialSync()
            }
            "contact" -> {
                val jid = data.str("jid") ?: return
                upsertContact(jid, agendaName = data.str("agendaName"), pushName = data.str("pushName"))
            }
            "app_state_complete" -> importContactsFromStore()
            "offline_sync_complete" -> if (!awaitingInitialSync) _state.value = ConnectionState.Connected
            "message" -> onMessage(data)
        }
    }

    private suspend fun onConnected() {
        reconnectAttempt = 0
        reconnectJob?.cancel()
        refreshAccount()
        if (awaitingInitialSync) {
            _state.value = ConnectionState.Syncing
            _sync.value = _sync.value.copy(phase = SyncPhase.IMPORTING)
            // Si el teléfono no envía historial (o termina sin marcar 100 %), cerramos la sincronización igualmente.
            syncWatchdog?.cancel()
            syncWatchdog = scope.launch {
                var lastMessages = -1
                while (isActive) {
                    delay(45_000)
                    val now = db.messageDao().count()
                    if (now == lastMessages) { finishInitialSync(); break }
                    lastMessages = now
                }
            }
        } else {
            _state.value = ConnectionState.Connected
        }
        scope.launch { importContactsFromStore() }
    }

    private suspend fun finishInitialSync() {
        if (!awaitingInitialSync) return
        awaitingInitialSync = false
        syncWatchdog?.cancel()
        importContactsFromStore()
        updateCounts(percent = 100)
        _sync.value = _sync.value.copy(phase = SyncPhase.COMPLETED)
        _state.value = ConnectionState.Connected
        scope.launch { refreshPhotos() }
    }

    private suspend fun onLoggedOut(reason: String) {
        awaitingInitialSync = false
        clientMutex.withLock {
            runCatching { client?.disconnect() }
            client = null
        }
        _account.value = null
        _state.value = ConnectionState.LoggedOut(reason.ifBlank { "La sesión se cerró desde el teléfono" })
        // Mostramos un QR nuevo para volver a vincular.
        if (!userDisconnected) { delay(1500); connect() }
    }

    private fun scheduleReconnect() {
        if (userDisconnected || reconnectJob?.isActive == true) return
        reconnectJob = scope.launch {
            while (isActive && !userDisconnected) {
                val c = client
                if (c != null && c.isConnected) break
                val wait = min(300_000L, 2_000L shl min(reconnectAttempt, 8))
                reconnectAttempt++
                _state.value = ConnectionState.Reconnecting(reconnectAttempt, wait)
                delay(wait)
                if (client?.isConnected == true) break
                runCatching { withContext(Dispatchers.IO) { bridge().connect() } }
                delay(3_000)
            }
        }
    }

    private suspend fun onMessage(data: JsonObject) {
        val msg = data.toIncoming() ?: return
        if (data.str("type") in setOf("protocol", "reaction")) return
        if (!msg.isStatus && msg.type == MessageType.OTHER && msg.text.isBlank()) return
        if (!msg.isStatus) {
            saveMessages(msg.chatId, listOf(msg.toEntity()), chatName = null, isGroup = msg.isGroup)
            db.chatDao().touch(msg.chatId, preview(msg), msg.timestamp, if (msg.fromMe) 0 else 1)
            // En chats con ID oculto (LID), WhatsApp adjunta el número real: permite reconocer que es la misma persona.
            val phone = data.str("senderAlt")?.takeIf { !msg.fromMe && !msg.isGroup && it.endsWith("@s.whatsapp.net") }?.substringBefore("@")
            if (!msg.fromMe && !msg.isGroup && (msg.pushName.isNotBlank() || phone != null)) upsertContact(msg.chatId, pushName = msg.pushName, phone = phone)
            if (msg.fromMe) db.chatDao().clearUnread(msg.chatId)
        }
        _incoming.emit(msg)
    }

    private suspend fun importHistoryChat(data: JsonObject) {
        val chatId = data.str("chat") ?: return
        if (chatId == "status@broadcast") return
        val isGroup = data.bool("isGroup")
        val messages = data["messages"]?.jsonArray.orEmpty().mapNotNull { it.jsonObject.toIncoming() }
            .filter { it.type != MessageType.OTHER || it.text.isNotBlank() }
        saveMessages(chatId, messages.map { it.toEntity() }, data.str("name"), isGroup)
        val last = messages.maxByOrNull { it.timestamp }
        val ts = maxOf(data.long("timestamp") * 1000, last?.timestamp ?: 0)
        db.chatDao().get(chatId)?.let { chat ->
            db.chatDao().update(
                chat.copy(
                    name = data.str("name")?.takeIf { it.isNotBlank() } ?: chat.name,
                    lastMessage = last?.let(::preview) ?: chat.lastMessage,
                    lastTimestamp = maxOf(chat.lastTimestamp, ts),
                    unreadCount = data.long("unread").toInt(),
                    archived = data.bool("archived")
                )
            )
        }
        messages.filter { !it.fromMe && !isGroup && it.pushName.isNotBlank() }.lastOrNull()?.let {
            upsertContact(chatId, pushName = it.pushName)
        }
        updateCounts()
    }

    private suspend fun saveMessages(chatId: String, messages: List<MessageEntity>, chatName: String?, isGroup: Boolean) {
        db.chatDao().insertIgnore(ChatEntity(chatId = chatId, name = chatName, isGroup = isGroup))
        if (messages.isNotEmpty()) db.messageDao().insertAll(messages)
    }

    private suspend fun importContactsFromStore() {
        val raw = withContext(Dispatchers.IO) { runCatching { bridge().contactsJSON }.getOrNull() } ?: return
        val list = runCatching { json.parseToJsonElement(raw).jsonArray }.getOrNull() ?: return
        val entities = list.mapNotNull { el ->
            val o = el.jsonObject
            val jid = o.str("jid") ?: return@mapNotNull null
            val existing = db.contactDao().get(jid)
            ContactEntity(
                jid = jid,
                agendaName = o.str("agendaName")?.takeIf { it.isNotBlank() } ?: existing?.agendaName,
                pushName = o.str("pushName")?.takeIf { it.isNotBlank() } ?: existing?.pushName,
                businessName = o.str("businessName")?.takeIf { it.isNotBlank() } ?: existing?.businessName,
                phone = o.str("phone")?.takeIf { it.isNotBlank() } ?: existing?.phone,
                photoUrl = existing?.photoUrl,
                isLid = o.bool("isLid"),
                isGroup = o.bool("isGroup")
            )
        }
        entities.chunked(200).forEach { db.contactDao().upsertAll(it) }
        updateCounts()
    }

    private suspend fun upsertContact(jid: String, agendaName: String? = null, pushName: String? = null, phone: String? = null) {
        val existing = db.contactDao().get(jid)
        val isLid = jid.endsWith("@lid")
        db.contactDao().upsert(
            ContactEntity(
                jid = jid,
                agendaName = agendaName?.takeIf { it.isNotBlank() } ?: existing?.agendaName,
                pushName = pushName?.takeIf { it.isNotBlank() } ?: existing?.pushName,
                businessName = existing?.businessName,
                phone = existing?.phone?.takeIf { it.isNotBlank() } ?: phone ?: jid.takeIf { it.endsWith("@s.whatsapp.net") }?.substringBefore("@"),
                photoUrl = existing?.photoUrl,
                isLid = isLid,
                isGroup = jid.endsWith("@g.us")
            )
        )
    }

    /** Fotos de perfil de los chats más recientes (las URLs de WhatsApp caducan; se refrescan al resincronizar). */
    private suspend fun refreshPhotos() {
        val chats = db.chatDao().observeAll().first().take(40)
        for (c in chats) {
            val url = withContext(Dispatchers.IO) { runCatching { bridge().getProfilePictureURL(c.chat.chatId) }.getOrNull() }
            if (!url.isNullOrBlank()) {
                val existing = db.contactDao().get(c.chat.chatId)
                db.contactDao().upsert(
                    (existing ?: ContactEntity(jid = c.chat.chatId, isGroup = c.chat.isGroup, isLid = c.chat.chatId.endsWith("@lid"),
                        phone = c.chat.chatId.takeIf { it.endsWith("@s.whatsapp.net") }?.substringBefore("@"))).copy(photoUrl = url)
                )
            }
            delay(250)
        }
    }

    private suspend fun updateCounts(percent: Int? = null) {
        _sync.value = _sync.value.copy(
            percent = percent ?: _sync.value.percent,
            chats = db.chatDao().count(),
            contacts = db.contactDao().count(),
            messages = db.messageDao().count()
        )
    }

    // ─── JSON helpers ───────────────────────────────────────────────────────

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.long(key: String): Long = (this[key] as? JsonPrimitive)?.longOrNull ?: 0L
    private fun JsonObject.bool(key: String): Boolean = (this[key] as? JsonPrimitive)?.booleanOrNull ?: false

    private fun JsonObject.toIncoming(): IncomingMessage? {
        val id = str("id") ?: return null
        val chat = str("chat") ?: return null
        val type = when (str("type")) {
            "text" -> MessageType.TEXT
            "image" -> MessageType.IMAGE
            "audio" -> MessageType.AUDIO
            "video" -> MessageType.VIDEO
            "document" -> MessageType.DOCUMENT
            "sticker" -> MessageType.STICKER
            else -> MessageType.OTHER
        }
        return IncomingMessage(
            id = id, chatId = chat, senderJid = str("sender").orEmpty(), pushName = str("pushName").orEmpty(),
            fromMe = bool("fromMe"), isGroup = bool("isGroup"), isStatus = bool("isStatus"), isBroadcast = bool("broadcast"),
            timestamp = long("timestamp") * 1000, type = type, text = str("text").orEmpty(),
            mediaPath = str("mediaPath")?.takeIf { it.isNotBlank() }, mimeType = str("mimetype"), fileName = str("fileName")
        )
    }

    private fun IncomingMessage.toEntity() = MessageEntity(
        id = id, chatId = chatId, senderJid = senderJid, senderName = pushName.ifBlank { null }, fromMe = fromMe,
        timestamp = timestamp, type = type.name, text = text, mediaPath = mediaPath
    )

    private fun preview(m: IncomingMessage): String = when (m.type) {
        MessageType.TEXT -> m.text
        MessageType.IMAGE -> "📷 " + m.text.ifBlank { "Imagen" }
        MessageType.AUDIO -> "🎤 Nota de voz"
        MessageType.VIDEO -> "🎬 " + m.text.ifBlank { "Video" }
        MessageType.DOCUMENT -> "📄 " + (m.fileName ?: "Documento")
        MessageType.STICKER -> "Sticker"
        MessageType.OTHER -> m.text
    }

    companion object {
        private const val TAG = "WhatsApp"
    }
}
