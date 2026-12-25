package com.replyai.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.replyai.aiagent.AgentEngine
import com.replyai.domain.model.*
import com.replyai.domain.repository.AppointmentRepository
import com.replyai.domain.repository.ChatRepository
import com.replyai.domain.repository.SettingsRepository
import com.replyai.ui.components.*
import com.replyai.ui.theme.RA
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Chat que se puede elegir como responsable. */
data class ChatOption(val chatId: String, val name: String, val detail: String)

@HiltViewModel
class AppointmentsViewModel @Inject constructor(
    private val repo: AppointmentRepository,
    private val settings: SettingsRepository,
    private val engine: AgentEngine,
    chats: ChatRepository
) : ViewModel() {
    val config = settings.appointments.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val appointments = repo.all().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val options = combine(chats.chats(), chats.contacts()) { list, contacts ->
        (list.map { ChatOption(it.chatId, it.title, if (it.isGroup) "Grupo" else it.phone?.let { p -> "+$p" }.orEmpty()) } +
            contacts.map { ChatOption(it.jid, it.displayName, if (it.isGroup) "Grupo" else it.phone?.let { p -> "+$p" }.orEmpty()) })
            .distinctBy { it.chatId }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val sending = MutableStateFlow<Set<Long>>(emptySet())
    val message = MutableStateFlow<Pair<String, ChipKind>?>(null)

    fun update(t: (AppointmentSettings) -> AppointmentSettings) = viewModelScope.launch { settings.updateAppointments(t) }
    fun setStatus(a: Appointment, s: AppointmentStatus) = viewModelScope.launch { repo.setStatus(a.id, s) }
    fun delete(a: Appointment) = viewModelScope.launch { repo.delete(a.id) }
    fun forward(a: Appointment) = viewModelScope.launch {
        sending.update { it + a.id }
        message.value = engine.forwardAppointment(a).fold(
            { "Cita enviada al responsable" to ChipKind.GREEN },
            { (it.message ?: "No se pudo enviar") to ChipKind.RED }
        )
        sending.update { it - a.id }
    }
}

@Composable
fun AppointmentsScreen(onBack: () -> Unit, onOpenChat: (String) -> Unit, vm: AppointmentsViewModel = hiltViewModel()) {
    val config = vm.config.collectAsStateWithLifecycle().value ?: return
    val all by vm.appointments.collectAsStateWithLifecycle()
    val sending by vm.sending.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    var history by remember { mutableStateOf(false) }
    var picker by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<Pair<Appointment, Boolean>?>(null) } // true = cancelar, false = eliminar

    ScrollPage {
        ScreenHeader("Citas", "Las que la IA acuerda con tus clientes.", onBack = onBack)
        message?.let { (text, kind) -> StatusChip(text, kind) }

        ResponsibleCard(config, onPick = { picker = true }, onClear = { vm.update { it.copy(responsibleChatId = null, responsibleName = null) } })

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterPill("Próximas", !history) { history = false }
            FilterPill("Historial", history) { history = true }
        }
        val now = System.currentTimeMillis()
        val visible = all?.filter { (it.status == AppointmentStatus.SCHEDULED && it.endsAt > now) != history }
            ?.let { if (history) it.sortedByDescending { a -> a.startsAt } else it }
        when {
            visible == null -> repeat(2) { ShimmerBlock(height = 96.dp) }
            visible.isEmpty() -> RCard(Modifier.fillMaxWidth()) {
                Text(
                    if (history) "Aquí verás las citas pasadas, atendidas y canceladas."
                    else "No hay citas próximas. Cuando un cliente confirme una con la IA, aparecerá aquí.",
                    style = MaterialTheme.typography.bodyMedium, color = RA.c.textMuted
                )
            }
            else -> visible.forEach { a ->
                AppointmentCard(
                    a, sending = a.id in sending, canForward = config.responsibleChatId != null,
                    onOpenChat = { onOpenChat(a.chatId) }, onForward = { vm.forward(a) },
                    onDone = { vm.setStatus(a, AppointmentStatus.DONE) }, onCancel = { confirm = a to true }, onDelete = { confirm = a to false }
                )
            }
        }

        ScheduleCard(config, vm::update)
    }

    if (picker) {
        val options by vm.options.collectAsStateWithLifecycle()
        ChatPickerDialog(options, onDismiss = { picker = false }) { o ->
            vm.update { it.copy(responsibleChatId = o.chatId, responsibleName = o.name) }
            picker = false
        }
    }
    confirm?.let { (a, cancel) ->
        if (cancel) ConfirmDialog(
            "Cancelar cita", "La hora quedará libre. ReplyAI no avisa al cliente: escríbele a ${a.clientName} desde su chat.", "Cancelar cita",
            onConfirm = { vm.setStatus(a, AppointmentStatus.CANCELLED) }, onDismiss = { confirm = null }, danger = true
        ) else ConfirmDialog(
            "Eliminar cita", "Se borrará del historial la cita de ${a.clientName}.", "Eliminar",
            onConfirm = { vm.delete(a) }, onDismiss = { confirm = null }, danger = true
        )
    }
}

@Composable
private fun ResponsibleCard(config: AppointmentSettings, onPick: () -> Unit, onClear: () -> Unit) {
    RCard(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionLabel("Persona responsable")
            Text(
                "Recibe por WhatsApp cada cita nueva o cancelada, y los clientes que piden hablar con una persona. La IA nunca responde en este chat.",
                style = MaterialTheme.typography.bodySmall, color = RA.c.textMuted
            )
            if (config.responsibleChatId == null) {
                StatusChip("Sin asignar: solo recibirás la notificación en este teléfono", ChipKind.ORANGE)
                PrimaryButton("Elegir chat", onClick = onPick, height = 44.dp)
            } else {
                val name = config.responsibleName ?: "Chat responsable"
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Avatar(name, null, 38.dp)
                    Text(name, style = MaterialTheme.typography.titleSmall, color = RA.c.text, modifier = Modifier.weight(1f), maxLines = 1)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.weight(1f)) { OutlineButton("Cambiar", onClick = onPick, height = 42.dp) }
                    Box(Modifier.weight(1f)) { OutlineButton("Quitar", onClick = onClear, height = 42.dp, color = RA.c.danger, textColor = RA.c.danger) }
                }
            }
        }
    }
}

@Composable
private fun AppointmentCard(
    a: Appointment, sending: Boolean, canForward: Boolean,
    onOpenChat: () -> Unit, onForward: () -> Unit, onDone: () -> Unit, onCancel: () -> Unit, onDelete: () -> Unit
) {
    RCard(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    AppointmentPlanner.format(a.startsAt).replaceFirstChar { it.uppercase() },
                    style = MaterialTheme.typography.titleMedium, color = RA.c.text, modifier = Modifier.weight(1f)
                )
                when (a.status) {
                    AppointmentStatus.CANCELLED -> StatusChip("Cancelada", ChipKind.RED)
                    AppointmentStatus.DONE -> StatusChip("Atendida", ChipKind.GREEN)
                    AppointmentStatus.SCHEDULED -> if (a.forwarded) StatusChip("Enviada", ChipKind.GREEN) else StatusChip("Sin enviar", ChipKind.ORANGE)
                }
            }
            Text("${a.clientName} · ${a.service}", style = MaterialTheme.typography.bodyMedium, color = RA.c.text)
            a.phone?.let { Text("+$it", style = MaterialTheme.typography.bodySmall, color = RA.c.textMuted) }
            if (a.notes.isNotBlank()) Text(a.notes, style = MaterialTheme.typography.bodySmall, color = RA.c.textMuted)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f)) { OutlineButton("Abrir chat", onClick = onOpenChat, height = 42.dp) }
                if (a.status == AppointmentStatus.SCHEDULED) Box(Modifier.weight(1f)) {
                    OutlineButton(
                        if (sending) "Enviando…" else if (a.forwarded) "Reenviar" else "Enviar",
                        onClick = onForward, height = 42.dp, enabled = canForward && !sending
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                if (a.status == AppointmentStatus.SCHEDULED) {
                    TextButton(onCancel) { Text("Cancelar cita", color = RA.c.danger) }
                    TextButton(onDone) { Text("Marcar atendida", color = RA.c.primaryStrong) }
                } else TextButton(onDelete) { Text("Eliminar", color = RA.c.danger) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ScheduleCard(config: AppointmentSettings, update: ((AppointmentSettings) -> AppointmentSettings) -> Unit) {
    var timeDialog by remember { mutableStateOf<Boolean?>(null) } // true = inicio, false = fin
    RCard(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            ToggleRow("La IA puede tomar citas", "Si está apagado, pasa la petición a una persona", config.enabled, { v -> update { it.copy(enabled = v) } })
            if (config.enabled) {
                Text("Horario de citas", style = MaterialTheme.typography.titleSmall, color = RA.c.text)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.weight(1f)) { OutlineButton("Desde ${AppointmentPlanner.hhmm(config.startMinute)}", onClick = { timeDialog = true }) }
                    Box(Modifier.weight(1f)) { OutlineButton("Hasta ${AppointmentPlanner.hhmm(config.endMinute)}", onClick = { timeDialog = false }) }
                }
                if (config.startMinute + config.slotMinutes > config.endMinute) {
                    StatusChip("No cabe ninguna cita en este horario", ChipKind.RED)
                }
                Text("Días", style = MaterialTheme.typography.titleSmall, color = RA.c.text)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("L", "M", "X", "J", "V", "S", "D").forEachIndexed { i, d ->
                        val day = i + 1
                        FilterPill(d, day in config.days) { update { s -> s.copy(days = if (day in s.days) s.days - day else s.days + day) } }
                    }
                }
                Text("Duración de cada cita", style = MaterialTheme.typography.titleSmall, color = RA.c.text)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(15, 30, 45, 60, 90, 120).forEach { m ->
                        FilterPill(if (m < 60) "$m min" else if (m % 60 == 0) "${m / 60} h" else "${m / 60} h ${m % 60}", config.slotMinutes == m) {
                            update { it.copy(slotMinutes = m) }
                        }
                    }
                }
            }
        }
    }
    timeDialog?.let { start ->
        val initial = if (start) config.startMinute else config.endMinute
        val state = rememberTimePickerState(initial / 60, initial % 60, true)
        AlertDialog(
            onDismissRequest = { timeDialog = null }, containerColor = RA.c.surface, shape = RoundedCornerShape(24.dp),
            title = { Text(if (start) "Primera cita desde" else "Fin de la última cita", style = MaterialTheme.typography.titleLarge, color = RA.c.text) },
            text = { TimePicker(state) },
            confirmButton = {
                TextButton(onClick = {
                    val m = state.hour * 60 + state.minute
                    update { if (start) it.copy(startMinute = m) else it.copy(endMinute = m) }
                    timeDialog = null
                }) { Text("Aceptar", color = RA.c.primaryStrong) }
            },
            dismissButton = { TextButton({ timeDialog = null }) { Text("Cancelar", color = RA.c.textMuted) } }
        )
    }
}

@Composable
private fun ChatPickerDialog(options: List<ChatOption>, onDismiss: () -> Unit, onPick: (ChatOption) -> Unit) {
    var query by remember { mutableStateOf("") }
    val digits = query.filter { it.isDigit() }
    val isNumber = digits.length in 8..15 && query.all { it.isDigit() || it in " +-()" }
    val filtered = options.filter {
        query.isBlank() || it.name.contains(query.trim(), true) || (digits.length >= 3 && it.detail.contains(digits))
    }.take(60)
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = RA.c.surface, shape = RoundedCornerShape(24.dp),
        title = { Text("Chat responsable", style = MaterialTheme.typography.titleLarge, color = RA.c.text) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                RTextField(query, { query = it }, placeholder = "Nombre o número con código de país", modifier = Modifier.fillMaxWidth())
                LazyColumn(Modifier.heightIn(max = 340.dp)) {
                    if (isNumber && filtered.none { it.detail == "+$digits" }) item {
                        OptionRow(ChatOption("$digits@s.whatsapp.net", "+$digits", "Usar este número"), onPick)
                    }
                    items(filtered, key = { it.chatId }) { OptionRow(it, onPick) }
                }
                if (filtered.isEmpty() && !isNumber) {
                    Text("Sin resultados. Escribe el número completo con código de país.", style = MaterialTheme.typography.bodySmall, color = RA.c.textMuted)
                }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text("Cerrar", color = RA.c.textMuted) } }
    )
}

@Composable
private fun OptionRow(o: ChatOption, onPick: (ChatOption) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable { onPick(o) }
    ) {
        Avatar(o.name, null, 34.dp)
        Column(Modifier.weight(1f)) {
            Text(o.name, style = MaterialTheme.typography.bodyMedium, color = RA.c.text, maxLines = 1)
            if (o.detail.isNotBlank()) Text(o.detail, style = MaterialTheme.typography.labelSmall, color = RA.c.textMuted, maxLines = 1)
        }
    }
}
