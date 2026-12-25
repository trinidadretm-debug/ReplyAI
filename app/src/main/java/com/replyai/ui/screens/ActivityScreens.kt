package com.replyai.ui.screens

import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.replyai.aiagent.AgentEngine
import com.replyai.domain.model.AgentReply
import com.replyai.domain.model.AppointmentPlanner
import com.replyai.domain.model.Draft
import com.replyai.domain.repository.ActivityRepository
import com.replyai.ui.components.*
import com.replyai.ui.theme.RA
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject

@HiltViewModel
class ActivityViewModel @Inject constructor(
    private val activity: ActivityRepository,
    private val engine: AgentEngine
) : ViewModel() {
    val drafts = activity.drafts().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val logs = activity.logs().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val sending = MutableStateFlow<Set<Long>>(emptySet())
    val error = MutableStateFlow<String?>(null)

    fun approve(d: Draft, text: String) = viewModelScope.launch {
        sending.update { it + d.id }
        engine.approveDraft(d.id, text).onFailure { error.value = it.message ?: "No se pudo enviar" }
        sending.update { it - d.id }
    }

    fun discard(d: Draft) = viewModelScope.launch { activity.removeDraft(d.id) }
}

@Composable
fun DraftsScreen(onBack: () -> Unit, vm: ActivityViewModel = hiltViewModel()) {
    val drafts by vm.drafts.collectAsStateWithLifecycle()
    val sending by vm.sending.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    ScrollPage {
        ScreenHeader("Borradores pendientes", "La IA propone; tú apruebas con un toque.", onBack = onBack)
        error?.let { StatusChip(it, ChipKind.RED) }
        if (drafts.isEmpty()) {
            RCard(Modifier.fillMaxWidth()) {
                Text("No hay borradores. Activa el modo «Borrador» en Agente para revisar cada respuesta antes de enviarla.", style = MaterialTheme.typography.bodyMedium, color = RA.c.textMuted)
            }
        }
        drafts.forEach { d ->
            val reply = remember(d.id) { AgentReply.parse(d.proposedReply) }
            var text by remember(d.id) { mutableStateOf(reply.text) }
            RCard(Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(d.chatTitle, style = MaterialTheme.typography.titleSmall, color = RA.c.text, modifier = Modifier.weight(1f))
                        Text(time(d.createdAt), style = MaterialTheme.typography.labelSmall, color = RA.c.textMuted)
                    }
                    ChatBubble(d.incomingText, fromMe = false)
                    actionLabel(reply)?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = RA.c.blueText) }
                    RTextField(text, { text = it }, minLines = 2, maxLines = 6, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.weight(1f)) { OutlineButton("Descartar", onClick = { vm.discard(d) }, height = 42.dp) }
                        Box(Modifier.weight(1f)) { PrimaryButton("Enviar", onClick = { vm.approve(d, text) }, height = 42.dp, loading = d.id in sending, enabled = text.isNotBlank(), icon = Icons.AutoMirrored.Rounded.Send) }
                    }
                }
            }
        }
    }
}

/** Lo que hará la app además de enviar el mensaje. */
private fun actionLabel(r: AgentReply): String? = when {
    r.appointment != null -> "Al enviar reserva: " + AppointmentPlanner.format(r.appointment!!.start) + " · " + r.appointment!!.service
    r.cancelAppointment -> "Al enviar cancela su próxima cita"
    r.handoff != null -> "Al enviar lo pasa a una persona"
    else -> null
}

@Composable
fun LogsScreen(onBack: () -> Unit, vm: ActivityViewModel = hiltViewModel()) {
    val logs by vm.logs.collectAsStateWithLifecycle()
    ScrollPage {
        ScreenHeader("Registros", "Peticiones al proveedor de IA (últimos 30 días).", onBack = onBack)
        when {
            logs == null -> repeat(4) { ShimmerBlock(height = 80.dp) }
            logs!!.isEmpty() -> RCard(Modifier.fillMaxWidth()) {
                Text("Aún no hay peticiones. Aparecerán aquí cuando el agente responda.", style = MaterialTheme.typography.bodyMedium, color = RA.c.textMuted)
            }
            else -> logs!!.forEach { l ->
                RCard(Modifier.fillMaxWidth(), padding = PaddingValues(14.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(l.chatTitle, style = MaterialTheme.typography.titleSmall, color = RA.c.text, modifier = Modifier.weight(1f), maxLines = 1)
                            StatusChip(if (l.success) "OK" else "Error", if (l.success) ChipKind.GREEN else ChipKind.RED)
                        }
                        Text("${l.providerName} · ${l.model}", style = MaterialTheme.typography.labelMedium, color = RA.c.blueText, maxLines = 1)
                        Text(
                            "${time(l.timestamp)} · ${l.inputTokens} + ${l.outputTokens} tokens · ${l.latencyMs} ms",
                            style = MaterialTheme.typography.labelSmall, color = RA.c.textMuted
                        )
                        if (l.incoming.isNotBlank()) Text("Cliente: " + l.incoming, style = MaterialTheme.typography.bodySmall, color = RA.c.text, maxLines = 2)
                        if (l.success) Text("IA: " + l.response, style = MaterialTheme.typography.bodySmall, color = RA.c.textMuted, maxLines = 3)
                        else Text(l.error.orEmpty(), style = MaterialTheme.typography.bodySmall, color = RA.c.danger)
                    }
                }
            }
        }
    }
}

fun time(ms: Long): String = SimpleDateFormat("dd MMM · HH:mm", Locale("es")).format(Date(ms))
