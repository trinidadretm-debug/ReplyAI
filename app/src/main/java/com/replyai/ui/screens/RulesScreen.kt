package com.replyai.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.replyai.domain.model.AgentRules
import com.replyai.domain.model.ContactScope
import com.replyai.domain.repository.ChatRepository
import com.replyai.domain.repository.SettingsRepository
import com.replyai.ui.components.*
import com.replyai.ui.theme.RA
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject
import kotlin.math.roundToInt

@HiltViewModel
class RulesViewModel @Inject constructor(
    private val settings: SettingsRepository,
    private val chats: ChatRepository
) : ViewModel() {
    val rules = settings.rules.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val chatList = chats.chats().map { list -> list.filter { !it.isGroup } }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    fun update(t: (AgentRules) -> AgentRules) = viewModelScope.launch { settings.updateRules(t) }
    fun select(chatId: String, selected: Boolean) = viewModelScope.launch { chats.setSelected(chatId, selected) }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun RulesScreen(onBack: () -> Unit, vm: RulesViewModel = hiltViewModel()) {
    val rules = vm.rules.collectAsStateWithLifecycle().value ?: return
    val chats by vm.chatList.collectAsStateWithLifecycle()
    var timeDialog by remember { mutableStateOf<Boolean?>(null) } // true = inicio, false = fin
    var contactQuery by remember { mutableStateOf("") }

    ScrollPage {
        ScreenHeader("Reglas", "Quién, cuándo y cómo responde el agente.", onBack = onBack)

        RCard(Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionLabel("Contactos")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterPill("Todos", rules.scope == ContactScope.ALL) { vm.update { it.copy(scope = ContactScope.ALL) } }
                    FilterPill("Solo marcados", rules.scope == ContactScope.ONLY_SELECTED) { vm.update { it.copy(scope = ContactScope.ONLY_SELECTED) } }
                    FilterPill("Todos excepto marcados", rules.scope == ContactScope.ALL_EXCEPT_SELECTED) { vm.update { it.copy(scope = ContactScope.ALL_EXCEPT_SELECTED) } }
                }
                if (rules.scope != ContactScope.ALL) {
                    RTextField(contactQuery, { contactQuery = it }, placeholder = "Buscar contacto…", modifier = Modifier.fillMaxWidth())
                    val filtered = chats.filter { contactQuery.isBlank() || it.title.contains(contactQuery, true) || it.phone?.contains(contactQuery) == true }
                    Text("${chats.count { it.selected }} marcados", style = MaterialTheme.typography.labelSmall, color = RA.c.textMuted)
                    filtered.take(40).forEach { c ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { vm.select(c.chatId, !c.selected) }
                        ) {
                            Checkbox(c.selected, { vm.select(c.chatId, it) }, colors = CheckboxDefaults.colors(checkedColor = RA.c.green))
                            Avatar(c.title, c.photoUrl, 32.dp)
                            Spacer(Modifier.width(10.dp))
                            Text(c.title, style = MaterialTheme.typography.bodyMedium, color = RA.c.text, maxLines = 1)
                        }
                    }
                }
                ToggleRow("Ignorar grupos", null, rules.ignoreGroups, { v -> vm.update { it.copy(ignoreGroups = v) } })
                ToggleRow("Ignorar estados y difusiones", null, rules.ignoreStatus, { v -> vm.update { it.copy(ignoreStatus = v) } })
            }
        }

        RCard(Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ToggleRow("Horario de funcionamiento", "Fuera del horario el agente no responde", rules.scheduleEnabled, { v -> vm.update { it.copy(scheduleEnabled = v) } })
                if (rules.scheduleEnabled) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.weight(1f)) { OutlineButton("Desde ${hhmm(rules.startMinute)}", onClick = { timeDialog = true }) }
                        Box(Modifier.weight(1f)) { OutlineButton("Hasta ${hhmm(rules.endMinute)}", onClick = { timeDialog = false }) }
                    }
                    Text("Días activos", style = MaterialTheme.typography.titleSmall, color = RA.c.text)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("L", "M", "X", "J", "V", "S", "D").forEachIndexed { i, d ->
                            val day = i + 1
                            FilterPill(d, day in rules.activeDays) {
                                vm.update { r -> r.copy(activeDays = if (day in r.activeDays) r.activeDays - day else r.activeDays + day) }
                            }
                        }
                    }
                }
            }
        }

        RCard(Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                var range by remember(rules.delayMinSec, rules.delayMaxSec) { mutableStateOf(rules.delayMinSec.toFloat()..rules.delayMaxSec.toFloat()) }
                Row { SectionLabel("Retraso humano", Modifier.weight(1f)); Text("${range.start.roundToInt()}–${range.endInclusive.roundToInt()} s", style = MaterialTheme.typography.titleSmall, color = RA.c.blueText) }
                RangeSlider(
                    value = range, onValueChange = { range = it }, valueRange = 2f..15f, steps = 12,
                    onValueChangeFinished = { vm.update { it.copy(delayMinSec = range.start.roundToInt(), delayMaxSec = range.endInclusive.roundToInt()) } },
                    colors = sliderColors()
                )
                Text("Se muestra «escribiendo…» durante el retraso.", style = MaterialTheme.typography.labelSmall, color = RA.c.textMuted)
                Spacer(Modifier.height(6.dp))
                var limit by remember(rules.maxPerContactPerHour) { mutableFloatStateOf(rules.maxPerContactPerHour.toFloat()) }
                Row { SectionLabel("Límite por contacto", Modifier.weight(1f)); Text("${limit.roundToInt()} / hora", style = MaterialTheme.typography.titleSmall, color = RA.c.blueText) }
                Slider(limit, { limit = it }, valueRange = 1f..60f, onValueChangeFinished = { vm.update { it.copy(maxPerContactPerHour = limit.roundToInt()) } }, colors = sliderColors())
                Text("Evita bucles con otros bots y envíos masivos.", style = MaterialTheme.typography.labelSmall, color = RA.c.textMuted)
                ToggleRow("Marcar como leído", "Doble check azul al responder", rules.markAsRead, { v -> vm.update { it.copy(markAsRead = v) } })
            }
        }

        RCard(Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                KeywordEditor("Palabras o frases que pausan el agente", rules.pauseKeywords) { v -> vm.update { it.copy(pauseKeywords = v) } }
                KeywordEditor("Frases que transfieren a un humano", rules.handoffKeywords) { v -> vm.update { it.copy(handoffKeywords = v) } }
                var handoff by remember(rules.handoffMessage) { mutableStateOf(rules.handoffMessage) }
                Text("Mensaje al transferir", style = MaterialTheme.typography.titleSmall, color = RA.c.text)
                RTextField(handoff, { handoff = it }, maxLines = 3, modifier = Modifier.fillMaxWidth())
                if (handoff != rules.handoffMessage) OutlineButton("Guardar mensaje", onClick = { vm.update { it.copy(handoffMessage = handoff) } }, height = 40.dp)
                ToggleRow("Pausar cuando respondo a mano", "Si contestas desde tu teléfono, la IA se pausa en ese chat", rules.pauseOnManualReply, { v -> vm.update { it.copy(pauseOnManualReply = v) } })
                if (rules.pauseOnManualReply) {
                    var minutes by remember(rules.manualPauseMinutes) { mutableFloatStateOf(rules.manualPauseMinutes.toFloat()) }
                    Row { Text("Durante", style = MaterialTheme.typography.bodySmall, color = RA.c.textMuted, modifier = Modifier.weight(1f)); Text("${minutes.roundToInt()} min", style = MaterialTheme.typography.titleSmall, color = RA.c.blueText) }
                    Slider(minutes, { minutes = it }, valueRange = 5f..720f, onValueChangeFinished = { vm.update { it.copy(manualPauseMinutes = minutes.roundToInt()) } }, colors = sliderColors())
                }
            }
        }
    }

    timeDialog?.let { start ->
        val initial = if (start) rules.startMinute else rules.endMinute
        val state = rememberTimePickerState(initial / 60, initial % 60, true)
        AlertDialog(
            onDismissRequest = { timeDialog = null }, containerColor = RA.c.surface, shape = RoundedCornerShape(24.dp),
            title = { Text(if (start) "Hora de inicio" else "Hora de fin", style = MaterialTheme.typography.titleLarge, color = RA.c.text) },
            text = { TimePicker(state) },
            confirmButton = {
                TextButton(onClick = {
                    val m = state.hour * 60 + state.minute
                    vm.update { if (start) it.copy(startMinute = m) else it.copy(endMinute = m) }
                    timeDialog = null
                }) { Text("Aceptar", color = RA.c.primaryStrong) }
            },
            dismissButton = { TextButton({ timeDialog = null }) { Text("Cancelar", color = RA.c.textMuted) } }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun KeywordEditor(title: String, words: List<String>, onChange: (List<String>) -> Unit) {
    var input by remember { mutableStateOf("") }
    Text(title, style = MaterialTheme.typography.titleSmall, color = RA.c.text)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        words.forEach { w ->
            InputChip(
                selected = false, onClick = { onChange(words - w) },
                label = { Text(w) },
                trailingIcon = { Icon(Icons.Rounded.Close, "Quitar $w", Modifier.size(16.dp)) },
                shape = RoundedCornerShape(99.dp)
            )
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        RTextField(input, { input = it }, placeholder = "Añadir palabra o frase…", modifier = Modifier.weight(1f))
        Box(Modifier.width(96.dp)) {
            PrimaryButton("Añadir", height = 44.dp, color = RA.c.primary, enabled = input.isNotBlank(), onClick = {
                val w = input.trim().lowercase()
                if (w !in words) onChange(words + w)
                input = ""
            })
        }
    }
}

private fun hhmm(m: Int) = "%02d:%02d".format(m / 60, m % 60)
