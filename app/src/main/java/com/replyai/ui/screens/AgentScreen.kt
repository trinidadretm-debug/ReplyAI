package com.replyai.ui.screens

import androidx.compose.material.icons.automirrored.rounded.Rule
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.replyai.domain.model.*
import com.replyai.domain.repository.SettingsRepository
import com.replyai.ui.components.*
import com.replyai.ui.theme.RA
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject
import kotlin.math.roundToInt

@HiltViewModel
class AgentViewModel @Inject constructor(private val settings: SettingsRepository) : ViewModel() {
    val agent = settings.agentSettings.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    fun update(transform: (AgentSettings) -> AgentSettings) = viewModelScope.launch { settings.updateAgent(transform) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AgentScreen(onOpenKnowledge: () -> Unit, onOpenRules: () -> Unit, vm: AgentViewModel = hiltViewModel()) {
    val agent = vm.agent.collectAsStateWithLifecycle().value ?: return
    var prompt by remember(agent.prompt) { mutableStateOf(agent.prompt) }
    var template by remember(agent.templateId) { mutableStateOf(agent.templateId) }
    var saved by remember { mutableStateOf(false) }
    val dirty = prompt != agent.prompt || template != agent.templateId

    ScrollPage(bottomBarSpace = true) {
        ScreenHeader("Agente", "Define cómo responde la IA a tus clientes.")
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PromptTemplates.all.forEach { t ->
                FilterPill(t.name, template == t.id) { template = t.id; prompt = t.prompt; saved = false }
            }
        }
        RCard(Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionLabel("Cómo debe actuar con los clientes")
                RTextField(prompt, { prompt = it; saved = false }, minLines = 6, maxLines = 14, modifier = Modifier.fillMaxWidth())
                Text("Se envía como prompt de sistema en cada respuesta.", style = MaterialTheme.typography.labelSmall, color = RA.c.textMuted)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.weight(1f)) {
                        OutlineButton("Restablecer", onClick = { prompt = PromptTemplates.DEFAULT_PROMPT; template = PromptTemplates.CUSTOMER_SERVICE.id; saved = false })
                    }
                    Box(Modifier.weight(1f)) {
                        PrimaryButton(if (saved && !dirty) "Guardado ✓" else "Guardar cambios", height = 44.dp, enabled = dirty || !saved, onClick = {
                            vm.update { it.copy(prompt = prompt.trim(), templateId = template) }
                            saved = true
                        })
                    }
                }
            }
        }

        RCard(Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ToggleRow("Biblioteca de conocimiento", "El agente consulta esta biblioteca antes de responder", agent.useKnowledge, { v -> vm.update { it.copy(useKnowledge = v) } })
                OutlineButton("Abrir biblioteca", onClick = onOpenKnowledge, icon = Icons.AutoMirrored.Rounded.MenuBook)
            }
        }

        RCard(Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                var temp by remember(agent.temperature) { mutableFloatStateOf(agent.temperature) }
                Row { SectionLabel("Creatividad", Modifier.weight(1f)); Text("%.1f".format(temp), style = MaterialTheme.typography.titleSmall, color = RA.c.blueText) }
                Slider(temp, { temp = it }, valueRange = 0f..1f, steps = 9, onValueChangeFinished = { vm.update { it.copy(temperature = temp) } }, colors = sliderColors())
                Text("Más bajo = más preciso · más alto = más creativo", style = MaterialTheme.typography.labelSmall, color = RA.c.textMuted)

                Spacer(Modifier.height(8.dp))
                var tokens by remember(agent.maxTokens) { mutableFloatStateOf(agent.maxTokens.toFloat()) }
                Row { SectionLabel("Máximo de tokens", Modifier.weight(1f)); Text("${tokens.roundToInt()}", style = MaterialTheme.typography.titleSmall, color = RA.c.blueText) }
                Slider(tokens, { tokens = it }, valueRange = 100f..2000f, onValueChangeFinished = { vm.update { it.copy(maxTokens = tokens.roundToInt()) } }, colors = sliderColors())

                Spacer(Modifier.height(8.dp))
                SectionLabel("Longitud de respuesta")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ResponseLength.entries.forEach { l -> FilterPill("${l.label} (≤${l.maxSentences} frases)", agent.responseLength == l) { vm.update { it.copy(responseLength = l) } } }
                }

                Spacer(Modifier.height(8.dp))
                var ctx by remember(agent.contextMessages) { mutableFloatStateOf(agent.contextMessages.toFloat()) }
                Row { SectionLabel("Memoria por contacto", Modifier.weight(1f)); Text("${ctx.roundToInt()} mensajes", style = MaterialTheme.typography.titleSmall, color = RA.c.blueText) }
                Slider(ctx, { ctx = it }, valueRange = 2f..40f, onValueChangeFinished = { vm.update { it.copy(contextMessages = ctx.roundToInt()) } }, colors = sliderColors())
            }
        }

        RCard(Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionLabel("Modo de respuesta")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterPill("Automático", agent.mode == AgentMode.AUTO) { vm.update { it.copy(mode = AgentMode.AUTO) } }
                    FilterPill("Borrador (apruebas tú)", agent.mode == AgentMode.DRAFT) { vm.update { it.copy(mode = AgentMode.DRAFT) } }
                }
                Text(
                    if (agent.mode == AgentMode.DRAFT) "La IA propone la respuesta y tú la apruebas con un toque desde Inicio." else "La IA responde sola con «escribiendo…» y retraso humano.",
                    style = MaterialTheme.typography.labelSmall, color = RA.c.textMuted
                )
            }
        }

        RCard(Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionLabel("Errores y archivos")
                ToggleRow("Mensaje por defecto si la IA falla", "Tras reintentos y modelo de respaldo", agent.fallbackEnabled, { v -> vm.update { it.copy(fallbackEnabled = v) } })
                if (agent.fallbackEnabled) {
                    var fb by remember(agent.fallbackMessage) { mutableStateOf(agent.fallbackMessage) }
                    RTextField(fb, { fb = it }, maxLines = 3, modifier = Modifier.fillMaxWidth())
                    if (fb != agent.fallbackMessage) OutlineButton("Guardar mensaje", onClick = { vm.update { it.copy(fallbackMessage = fb) } }, height = 40.dp)
                }
                ToggleRow("Enviar imágenes a la IA", "Solo si el modelo principal tiene visión", agent.sendMediaToVision, { v -> vm.update { it.copy(sendMediaToVision = v) } })
                Text("Respuesta a notas de voz, documentos y vídeos", style = MaterialTheme.typography.titleSmall, color = RA.c.text)
                var media by remember(agent.mediaReply) { mutableStateOf(agent.mediaReply) }
                RTextField(media, { media = it }, maxLines = 3, placeholder = "Vacío = no responder", modifier = Modifier.fillMaxWidth())
                if (media != agent.mediaReply) OutlineButton("Guardar respuesta", onClick = { vm.update { it.copy(mediaReply = media) } }, height = 40.dp)
            }
        }
        OutlineButton("Reglas: contactos, horarios y límites", onClick = onOpenRules, icon = Icons.AutoMirrored.Rounded.Rule)
    }
}

@Composable
fun sliderColors() = SliderDefaults.colors(
    thumbColor = RA.c.primary, activeTrackColor = RA.c.primary, inactiveTrackColor = RA.c.blueSoft,
    activeTickColor = RA.c.primarySoft, inactiveTickColor = RA.c.border
)
