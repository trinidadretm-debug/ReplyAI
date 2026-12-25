package com.replyai.ui.screens

import androidx.compose.material.icons.automirrored.rounded.Rule
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import com.replyai.domain.model.*
import com.replyai.domain.repository.ActivityRepository
import com.replyai.domain.repository.ProviderRepository
import com.replyai.domain.repository.SettingsRepository
import com.replyai.domain.repository.WhatsAppRepository
import com.replyai.ui.components.*
import com.replyai.ui.navigation.Routes
import com.replyai.ui.theme.RA
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

@HiltViewModel
class HomeViewModel @Inject constructor(
    whatsApp: WhatsAppRepository,
    private val settings: SettingsRepository,
    activity: ActivityRepository,
    providers: ProviderRepository
) : ViewModel() {
    val state = whatsApp.connectionState
    val agent = settings.agentSettings.stateIn(viewModelScope, SharingStarted.Eagerly, AgentSettings())
    val stats = activity.stats().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), DashboardStats(0, 0, 0, List(7) { 0 }, 0))
    val modelLabel = combine(settings.primaryModel, providers.allModels(), providers.providers()) { ref, models, provs ->
        if (ref == null) null else {
            val p = provs.firstOrNull { it.id == ref.providerId }?.name?.substringBefore(" ·") ?: ref.providerId
            val m = models.firstOrNull { it.providerId == ref.providerId && it.id == ref.modelId }
            "$p · " + (m?.name ?: ref.modelId) + if (m?.free == true) " (gratis)" else ""
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    fun toggleAgent() = viewModelScope.launch { settings.updateAgent { it.copy(enabled = !it.enabled) } }
}

@Composable
fun HomeScreen(nav: NavHostController, vm: HomeViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val agent by vm.agent.collectAsStateWithLifecycle()
    val stats by vm.stats.collectAsStateWithLifecycle()
    val model by vm.modelLabel.collectAsStateWithLifecycle()

    ScrollPage(bottomBarSpace = true) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text("ReplyAI", style = MaterialTheme.typography.titleLarge.copy(fontSize = MaterialTheme.typography.headlineSmall.fontSize), color = RA.c.text, modifier = Modifier.weight(1f))
            ConnectionChip(state)
        }

        // Tarjeta principal con degradado (glassmorphism suave) e interruptor maestro.
        Box(
            Modifier.fillMaxWidth()
                .shadow(18.dp, RoundedCornerShape(28.dp), ambientColor = RA.c.primary.copy(alpha = 0.4f), spotColor = RA.c.primary.copy(alpha = 0.4f))
                .clip(RoundedCornerShape(28.dp))
                .background(Brush.linearGradient(listOf(RA.c.heroStart, RA.c.heroEnd)))
                .padding(horizontal = 12.dp, vertical = 14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                MasterSwitch(on = agent.enabled, onToggle = vm::toggleAgent)
                Column(Modifier.padding(start = 6.dp).weight(1f)) {
                    Text("Agente de IA", style = MaterialTheme.typography.labelMedium, color = RA.c.heroText)
                    Text(if (agent.enabled) "Activo" else "Apagado", style = MaterialTheme.typography.displaySmall, color = RA.c.text)
                    Text(
                        model ?: "Configura un modelo en «Modelos»",
                        style = MaterialTheme.typography.bodySmall, color = RA.c.heroText, maxLines = 2
                    )
                    if (agent.mode == AgentMode.DRAFT) {
                        Spacer(Modifier.height(4.dp))
                        StatusChip("Modo borrador", ChipKind.ORANGE)
                    }
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile("${stats.answeredToday}", "Respondidos hoy", RA.c.blueText, Modifier.weight(1f))
            StatTile(formatMinutes(stats.timeSavedMinutes), "Tiempo ahorrado", RA.c.greenText, Modifier.weight(1f))
            StatTile(if (stats.avgLatencyMs == 0L) "—" else "%.1f s".format(stats.avgLatencyMs / 1000.0), "Respuesta media", RA.c.orangeText, Modifier.weight(1f))
        }

        WeeklyChart(stats.weekly)

        PrimaryButton(
            text = when (stats.pendingDrafts) {
                0 -> "Sin borradores pendientes"
                1 -> "Revisar 1 borrador pendiente"
                else -> "Revisar ${stats.pendingDrafts} borradores pendientes"
            },
            onClick = { nav.navigate(Routes.DRAFTS) },
            enabled = stats.pendingDrafts > 0
        )

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            QuickLink(Icons.Rounded.CalendarMonth, "Citas", Modifier.weight(1f)) { nav.navigate(Routes.APPOINTMENTS) }
            QuickLink(Icons.AutoMirrored.Rounded.MenuBook, "Biblioteca", Modifier.weight(1f)) { nav.navigate(Routes.KNOWLEDGE) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            QuickLink(Icons.AutoMirrored.Rounded.Rule, "Reglas", Modifier.weight(1f)) { nav.navigate(Routes.RULES) }
            QuickLink(Icons.Rounded.History, "Registros", Modifier.weight(1f)) { nav.navigate(Routes.LOGS) }
        }
        if (state is ConnectionState.LoggedOut || state is ConnectionState.WaitingQr) {
            PrimaryButton("Vincular WhatsApp", onClick = { nav.navigate(Routes.LINK) }, color = RA.c.primary, icon = Icons.Rounded.QrCode2)
        }
    }
}

@Composable
fun ConnectionChip(state: ConnectionState) {
    when (state) {
        is ConnectionState.Connected -> StatusChip("WhatsApp conectado", ChipKind.GREEN, dot = true)
        is ConnectionState.Syncing -> StatusChip("Sincronizando…", ChipKind.BLUE, dot = true)
        is ConnectionState.Connecting, is ConnectionState.Scanned -> StatusChip("Conectando…", ChipKind.BLUE, dot = true)
        is ConnectionState.Reconnecting -> StatusChip("Reconectando…", ChipKind.ORANGE, dot = true)
        is ConnectionState.WaitingQr, is ConnectionState.LoggedOut -> StatusChip("Sin vincular", ChipKind.ORANGE, dot = true)
        is ConnectionState.Error -> StatusChip("Sin conexión", ChipKind.RED, dot = true)
        ConnectionState.Disconnected -> StatusChip("Desconectado", ChipKind.NEUTRAL, dot = true)
    }
}

@Composable
private fun WeeklyChart(values: List<Int>) {
    val max = (values.maxOrNull() ?: 0).coerceAtLeast(1)
    val today = LocalDate.now().dayOfWeek.value - 1
    RCard(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 18.dp, vertical = 16.dp)) {
        Row(Modifier.fillMaxWidth()) {
            Text("Mensajes esta semana", style = MaterialTheme.typography.titleSmall, color = RA.c.text, modifier = Modifier.weight(1f))
            Text("${values.sum()} respuestas", style = MaterialTheme.typography.labelSmall, color = RA.c.textMuted)
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth().height(128.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
            listOf("L", "M", "X", "J", "V", "S", "D").forEachIndexed { i, d ->
                val v = values.getOrElse(i) { 0 }
                val h by animateDpAsState((8 + 70f * v / max).dp, tween(700), label = "bar$i")
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (v > 0) Text("$v", style = MaterialTheme.typography.labelSmall, color = RA.c.textMuted)
                    Box(
                        Modifier.width(30.dp).height(h).clip(RoundedCornerShape(10.dp))
                            .background(
                                when {
                                    i == today -> RA.c.orange
                                    i > today -> RA.c.blueSoft
                                    else -> RA.c.sky
                                }
                            )
                    )
                    Text(d, style = MaterialTheme.typography.labelSmall, color = RA.c.textMuted)
                }
            }
        }
    }
}

@Composable
private fun QuickLink(icon: ImageVector, label: String, modifier: Modifier, onClick: () -> Unit) {
    RCard(modifier, onClick = onClick, padding = PaddingValues(vertical = 14.dp, horizontal = 8.dp)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
            Icon(icon, null, tint = RA.c.blueText)
            Spacer(Modifier.height(4.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, color = RA.c.text)
        }
    }
}

private fun formatMinutes(m: Int): String = when {
    m < 60 -> "$m min"
    m % 60 == 0 -> "${m / 60} h"
    else -> "${m / 60} h ${m % 60}"
}
