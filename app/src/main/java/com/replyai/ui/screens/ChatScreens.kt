package com.replyai.ui.screens

import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.replyai.aiagent.AgentEngine
import com.replyai.domain.model.Chat
import com.replyai.domain.model.ChatMessage
import com.replyai.domain.model.MessageType
import com.replyai.domain.repository.ChatRepository
import com.replyai.domain.repository.SettingsRepository
import com.replyai.ui.components.*
import com.replyai.ui.theme.RA
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.*
import javax.inject.Inject

@HiltViewModel
class ChatsViewModel @Inject constructor(chats: ChatRepository) : ViewModel() {
    val filter = MutableStateFlow(0)
    val query = MutableStateFlow("")
    val all = chats.chats().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val visible = combine(all, filter, query) { list, f, q ->
        list?.filter { c ->
            (q.isBlank() || c.title.contains(q, true) || c.phone?.contains(q) == true) && when (f) {
                1 -> !c.aiPaused
                2 -> c.aiPaused
                else -> true
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
}

@Composable
fun ChatsScreen(onOpen: (String) -> Unit, vm: ChatsViewModel = hiltViewModel()) {
    val chats by vm.visible.collectAsStateWithLifecycle()
    val filter by vm.filter.collectAsStateWithLifecycle()
    val query by vm.query.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize().background(RA.c.background).statusBarsPadding()) {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ScreenHeader("Conversaciones")
            RTextField(query, { vm.query.value = it }, placeholder = "Buscar chat o número…", modifier = Modifier.fillMaxWidth(),
                trailing = { Icon(Icons.Rounded.Search, null, tint = RA.c.textMuted) })
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                listOf("Todas", "IA activa", "Pausadas").forEachIndexed { i, label -> FilterPill(label, filter == i) { vm.filter.value = i } }
            }
        }
        LazyColumn(
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 110.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            when {
                chats == null -> items(6) { ShimmerBlock(height = 66.dp) }
                chats!!.isEmpty() -> item {
                    RCard(Modifier.fillMaxWidth()) {
                        Text(
                            if (filter == 0 && query.isBlank()) "Aún no hay chats. Vincula WhatsApp y espera a que termine la sincronización." else "Ningún chat coincide.",
                            style = MaterialTheme.typography.bodyMedium, color = RA.c.textMuted
                        )
                    }
                }
                else -> items(chats!!, key = { it.chatId }) { c -> ChatRow(c) { onOpen(c.chatId) } }
            }
        }
    }
}

@Composable
private fun ChatRow(c: Chat, onClick: () -> Unit) {
    RCard(Modifier.fillMaxWidth(), onClick = onClick, padding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Avatar(c.title, c.photoUrl)
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(c.title + if (c.isGroup) " (grupo)" else "", style = MaterialTheme.typography.titleSmall, color = RA.c.text, maxLines = 1, modifier = Modifier.weight(1f, fill = false))
                    if (c.unreadCount > 0) {
                        Spacer(Modifier.width(6.dp))
                        Text("${c.unreadCount}", style = MaterialTheme.typography.labelSmall, color = RA.c.onAccent,
                            modifier = Modifier.clip(RoundedCornerShape(99.dp)).background(RA.c.green).padding(horizontal = 6.dp, vertical = 1.dp))
                    }
                }
                Text(c.lastMessage.orEmpty(), style = MaterialTheme.typography.bodySmall, color = RA.c.textMuted, maxLines = 1)
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (c.lastTimestamp > 0) Text(shortTime(c.lastTimestamp), style = MaterialTheme.typography.labelSmall, color = RA.c.textMuted)
                if (c.aiPaused) StatusChip("Pausada", ChipKind.ORANGE) else StatusChip("IA", ChipKind.GREEN)
            }
        }
    }
}

@HiltViewModel
class ChatDetailViewModel @Inject constructor(
    private val chats: ChatRepository,
    private val engine: AgentEngine,
    private val settings: SettingsRepository,
    saved: SavedStateHandle
) : ViewModel() {
    private val chatId: String = java.net.URLDecoder.decode(saved.get<String>("chatId").orEmpty(), "UTF-8")
    val chat = chats.chat(chatId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val messages = chats.messages(chatId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    /** Interruptor maestro de Inicio: si está apagado, ningún chat recibe respuestas. */
    val agentEnabled = settings.agentSettings.map { it.enabled }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)
    fun enableAgent() = viewModelScope.launch { settings.updateAgent { it.copy(enabled = true) } }
    val sending = MutableStateFlow(false)
    val error = MutableStateFlow<String?>(null)

    init { viewModelScope.launch { chats.markChatRead(chatId) } }

    fun togglePause() = viewModelScope.launch {
        val paused = chat.value?.aiPaused == true
        chats.setAiPaused(chatId, !paused, if (!paused) "Pausada manualmente" else null)
    }

    fun send(text: String, onSent: () -> Unit) = viewModelScope.launch {
        sending.value = true
        error.value = null
        engine.replyManually(chatId, text).onSuccess { onSent() }.onFailure { error.value = it.message ?: "No se pudo enviar" }
        sending.value = false
    }
}

@Composable
fun ChatDetailScreen(chatId: String, onBack: () -> Unit, vm: ChatDetailViewModel = hiltViewModel()) {
    val chat by vm.chat.collectAsStateWithLifecycle()
    val messages by vm.messages.collectAsStateWithLifecycle()
    val sending by vm.sending.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    val agentEnabled by vm.agentEnabled.collectAsStateWithLifecycle()
    var composing by rememberSaveable { mutableStateOf(false) }
    var text by rememberSaveable { mutableStateOf("") }
    val listState = rememberLazyListState()
    LaunchedEffect(messages.size) { if (messages.isNotEmpty()) listState.animateScrollToItem(messages.size - 1) }

    Column(Modifier.fillMaxSize().background(RA.c.background).statusBarsPadding().navigationBarsPadding().imePadding()) {
        Row(Modifier.padding(start = 8.dp, end = 20.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Volver", tint = RA.c.text) }
            Avatar(chat?.title ?: "", chat?.photoUrl, 40.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(chat?.title ?: "Chat", style = MaterialTheme.typography.titleMedium, color = RA.c.text, maxLines = 1)
                Text(chat?.phone?.let { "+$it" } ?: if (chat?.isGroup == true) "Grupo" else "Número oculto", style = MaterialTheme.typography.labelSmall, color = RA.c.textMuted)
            }
            chat?.let {
                when {
                    !agentEnabled -> Box(Modifier.clip(RoundedCornerShape(50)).clickable { vm.enableAgent() }) { StatusChip("Agente apagado · Activar", ChipKind.NEUTRAL) }
                    it.aiPaused -> StatusChip("Pausada", ChipKind.ORANGE)
                    else -> StatusChip("IA activa", ChipKind.GREEN)
                }
            }
        }
        if (!agentEnabled) {
            RCard(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
                Text("El agente está apagado", style = MaterialTheme.typography.titleSmall, color = RA.c.text)
                Text(
                    "No responde a ningún chat. Actívalo aquí o con el interruptor circular de Inicio.",
                    style = MaterialTheme.typography.bodySmall, color = RA.c.textMuted, modifier = Modifier.padding(top = 2.dp, bottom = 10.dp)
                )
                PrimaryButton("Activar agente", onClick = { vm.enableAgent() }, icon = Icons.Rounded.PowerSettingsNew)
            }
        }
        chat?.pausedReason?.takeIf { chat?.aiPaused == true }?.let {
            Text(it, style = MaterialTheme.typography.labelSmall, color = RA.c.orangeText, modifier = Modifier.padding(start = 20.dp, top = 4.dp))
        }
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (messages.isEmpty()) item {
                Text("Sin mensajes sincronizados en este chat.", style = MaterialTheme.typography.bodySmall, color = RA.c.textMuted)
            }
            items(messages, key = { it.id }) { m -> MessageItem(m, showSender = chat?.isGroup == true) }
        }
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            error?.let { StatusChip(it, ChipKind.RED) }
            if (composing) {
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RTextField(text, { text = it }, placeholder = "Escribe tu respuesta…", maxLines = 5, modifier = Modifier.weight(1f))
                    FilledIconButton(
                        onClick = { vm.send(text.trim()) { text = ""; composing = false } },
                        enabled = text.isNotBlank() && !sending,
                        colors = IconButtonDefaults.filledIconButtonColors(containerColor = RA.c.orange, contentColor = RA.c.onAccent),
                        modifier = Modifier.size(48.dp)
                    ) {
                        if (sending) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = RA.c.onAccent)
                        else Icon(Icons.AutoMirrored.Rounded.Send, "Enviar")
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f)) {
                    PrimaryButton(
                        if (chat?.aiPaused == true) "Reanudar IA aquí" else "Pausar IA aquí",
                        onClick = vm::togglePause, height = 46.dp,
                        color = if (chat?.aiPaused == true) RA.c.green else RA.c.orange
                    )
                }
                Box(Modifier.weight(1f)) {
                    OutlineButton(if (composing) "Cancelar" else "Responder yo", onClick = { composing = !composing }, height = 46.dp)
                }
            }
        }
    }
}

@Composable
private fun MessageItem(m: ChatMessage, showSender: Boolean) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = if (m.fromMe) Alignment.End else Alignment.Start) {
        if (showSender && !m.fromMe && !m.senderName.isNullOrBlank()) {
            Text(m.senderName!!, style = MaterialTheme.typography.labelSmall, color = RA.c.blueText)
        }
        val body = when (m.type) {
            MessageType.TEXT -> m.text
            MessageType.IMAGE -> "📷 " + m.text.ifBlank { "Imagen" }
            MessageType.AUDIO -> "🎤 Nota de voz"
            MessageType.VIDEO -> "🎬 " + m.text.ifBlank { "Video" }
            MessageType.DOCUMENT -> "📄 " + m.text.ifBlank { "Documento" }
            MessageType.STICKER -> "Sticker"
            MessageType.OTHER -> m.text.ifBlank { "Mensaje" }
        }
        ChatBubble(body, m.fromMe)
        Text(
            buildString {
                append(shortTime(m.timestamp))
                if (m.byAi) {
                    append(" · Respondido por IA")
                    m.aiLatencyMs?.takeIf { it > 0 }?.let { append(" · %.1f s".format(it / 1000.0)) }
                }
            },
            style = MaterialTheme.typography.labelSmall,
            color = if (m.byAi) RA.c.greenText else RA.c.textMuted,
            modifier = Modifier.padding(top = 2.dp, start = 4.dp, end = 4.dp)
        )
    }
}

@Composable
fun ChatBubble(text: String, fromMe: Boolean) {
    val shape = if (fromMe) RoundedCornerShape(16.dp, 16.dp, 4.dp, 16.dp) else RoundedCornerShape(16.dp, 16.dp, 16.dp, 4.dp)
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = RA.c.text,
        modifier = Modifier
            .widthIn(max = 300.dp)
            .clip(shape)
            .background(if (fromMe) RA.c.greenSoft else RA.c.surface)
            .padding(horizontal = 13.dp, vertical = 10.dp)
    )
}

private fun shortTime(ms: Long): String {
    val cal = Calendar.getInstance()
    val today = cal.get(Calendar.DAY_OF_YEAR) to cal.get(Calendar.YEAR)
    cal.timeInMillis = ms
    val same = (cal.get(Calendar.DAY_OF_YEAR) to cal.get(Calendar.YEAR)) == today
    return SimpleDateFormat(if (same) "HH:mm" else "dd/MM", Locale.getDefault()).format(Date(ms))
}
