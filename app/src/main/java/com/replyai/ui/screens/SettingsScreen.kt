package com.replyai.ui.screens

import androidx.compose.material.icons.automirrored.rounded.Rule
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import com.replyai.domain.model.ConnectionState
import com.replyai.domain.repository.*
import com.replyai.service.AgentService
import com.replyai.ui.components.*
import com.replyai.ui.navigation.Routes
import com.replyai.ui.theme.RA
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val whatsApp: WhatsAppRepository,
    private val settings: SettingsRepository,
    private val chats: ChatRepository,
    private val knowledge: KnowledgeRepository,
    private val providers: ProviderRepository,
    private val activity: ActivityRepository,
    private val appointments: AppointmentRepository
) : ViewModel() {
    val state = whatsApp.connectionState
    val account = whatsApp.account
    val sync = whatsApp.syncProgress
    val theme = settings.themeMode.stateIn(viewModelScope, SharingStarted.Eagerly, "system")
    val language = settings.language.stateIn(viewModelScope, SharingStarted.Eagerly, "auto")
    val message = MutableStateFlow<String?>(null)

    init { viewModelScope.launch(Dispatchers.IO) { whatsApp.refreshAccount() } }

    fun setTheme(t: String) = viewModelScope.launch { settings.setThemeMode(t) }
    fun setLanguage(l: String) = viewModelScope.launch { settings.setLanguage(l) }
    fun resync() = viewModelScope.launch(Dispatchers.IO) { whatsApp.resync(); message.value = "Contactos actualizados" }
    fun logout() = viewModelScope.launch(Dispatchers.IO) { whatsApp.logout() }

    fun export(uri: Uri, write: (Uri, String) -> Unit) = viewModelScope.launch {
        runCatching { val json = settings.exportJson(); withContext(Dispatchers.IO) { write(uri, json) } }
            .onSuccess { message.value = "Configuración exportada (sin API keys)" }
            .onFailure { message.value = "No se pudo exportar: ${it.message}" }
    }

    fun import(read: () -> String) = viewModelScope.launch {
        runCatching { settings.importJson(withContext(Dispatchers.IO) { read() }) }
            .onSuccess { message.value = "Configuración importada. El agente queda apagado hasta que lo actives." }
            .onFailure { message.value = "Archivo no válido: ${it.message}" }
    }

    fun clearHistory() = viewModelScope.launch {
        chats.clearAll(); activity.clearAll()
        message.value = "Historial borrado"
    }

    /** Borra todo: chats, biblioteca, keys, ajustes y desvincula WhatsApp. */
    fun wipe(onDone: () -> Unit) = viewModelScope.launch {
        withContext(Dispatchers.IO) {
            runCatching { whatsApp.logout() }
            chats.clearAll(); activity.clearAll(); appointments.clearAll(); knowledge.clearAll(); providers.clearKeys(); settings.clearAll()
        }
        onDone()
    }
}

@SuppressLint("BatteryLife")
@Composable
fun SettingsScreen(nav: NavHostController, vm: SettingsViewModel = hiltViewModel()) {
    val context = LocalContext.current
    val state by vm.state.collectAsStateWithLifecycle()
    val account by vm.account.collectAsStateWithLifecycle()
    val theme by vm.theme.collectAsStateWithLifecycle()
    val language by vm.language.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    var confirm by remember { mutableStateOf<String?>(null) }

    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        vm.export(uri) { u, json -> context.contentResolver.openOutputStream(u)!!.use { it.write(json.toByteArray()) } }
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        vm.import { context.contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() } }
    }

    ScrollPage(bottomBarSpace = true) {
        ScreenHeader("Ajustes")
        message?.let { StatusChip(it, ChipKind.BLUE) }

        // Cuenta vinculada
        RCard(Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Avatar(account?.pushName?.ifBlank { null } ?: "WhatsApp", account?.pictureUrl, 56.dp)
                    Column(Modifier.weight(1f)) {
                        Text(account?.pushName?.ifBlank { null } ?: if (account != null) "Cuenta vinculada" else "Sin cuenta vinculada", style = MaterialTheme.typography.titleMedium, color = RA.c.text)
                        account?.phone?.takeIf { it.isNotBlank() }?.let { Text("+$it", style = MaterialTheme.typography.bodySmall, color = RA.c.textMuted) }
                        account?.status?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = RA.c.textMuted, maxLines = 2) }
                    }
                    ConnectionChip(state)
                }
                if (account != null || state.isOnline) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.weight(1f)) { OutlineButton("Volver a sincronizar", onClick = { vm.resync(); nav.navigate(Routes.SYNC) }, icon = Icons.Rounded.Sync) }
                        Box(Modifier.weight(1f)) { OutlineButton("Desvincular", onClick = { confirm = "logout" }, color = RA.c.danger, textColor = RA.c.danger, icon = Icons.Rounded.LinkOff) }
                    }
                } else {
                    PrimaryButton("Vincular WhatsApp", onClick = { AgentService.start(context); nav.navigate(Routes.LINK) }, icon = Icons.Rounded.QrCode2)
                }
            }
        }

        RCard(Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionLabel("Apariencia")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterPill("Sistema", theme == "system") { vm.setTheme("system") }
                    FilterPill("Claro", theme == "light") { vm.setTheme("light") }
                    FilterPill("Oscuro", theme == "dark") { vm.setTheme("dark") }
                }
                SectionLabel("Idioma de las respuestas")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterPill("Del cliente", language == "auto") { vm.setLanguage("auto") }
                    FilterPill("Español", language == "es") { vm.setLanguage("es") }
                    FilterPill("English", language == "en") { vm.setLanguage("en") }
                }
            }
        }

        RCard(Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionLabel("Agente")
                SettingLink(Icons.AutoMirrored.Rounded.Rule, "Reglas") { nav.navigate(Routes.RULES) }
                SettingLink(Icons.Rounded.CalendarMonth, "Citas y persona responsable") { nav.navigate(Routes.APPOINTMENTS) }
                SettingLink(Icons.AutoMirrored.Rounded.MenuBook, "Biblioteca de conocimiento") { nav.navigate(Routes.KNOWLEDGE) }
                SettingLink(Icons.Rounded.History, "Registros / historial de peticiones") { nav.navigate(Routes.LOGS) }
                SettingLink(Icons.Rounded.EditNote, "Borradores pendientes") { nav.navigate(Routes.DRAFTS) }
                SettingLink(Icons.Rounded.BatteryChargingFull, if (batteryIgnored(context)) "Optimización de batería: desactivada ✓" else "Desactivar optimización de batería") {
                    runCatching { context.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + context.packageName))) }
                }
            }
        }

        RCard(Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionLabel("Datos")
                SettingLink(Icons.Rounded.FileUpload, "Exportar configuración") { exporter.launch("replyai-config.json") }
                SettingLink(Icons.Rounded.FileDownload, "Importar configuración") { importer.launch(arrayOf("application/json", "text/plain", "*/*")) }
                SettingLink(Icons.Rounded.DeleteSweep, "Borrar historial de chats y registros") { confirm = "history" }
                SettingLink(Icons.Rounded.DeleteForever, "Borrar todos los datos y desvincular", danger = true) { confirm = "wipe" }
            }
        }

        TosNotice()
        Text("Tus API keys y la sesión de WhatsApp se guardan cifradas solo en este dispositivo. Los mensajes y fragmentos de la biblioteca solo se envían al proveedor de IA que configures.", style = MaterialTheme.typography.labelSmall, color = RA.c.textMuted)
    }

    when (confirm) {
        "logout" -> ConfirmDialog("Desvincular WhatsApp", "ReplyAI dejará de ser un dispositivo vinculado. Para volver a usarlo tendrás que escanear el QR otra vez.", "Desvincular", { vm.logout() }, { confirm = null }, danger = true)
        "history" -> ConfirmDialog("Borrar historial", "Se eliminarán chats, mensajes, borradores y registros guardados en el dispositivo.", "Borrar", { vm.clearHistory() }, { confirm = null }, danger = true)
        "wipe" -> ConfirmDialog("Borrar todo", "Se desvinculará WhatsApp y se borrarán chats, citas, biblioteca, API keys y ajustes. No se puede deshacer.", "Borrar todo", {
            vm.wipe {
                AgentService.stop(context)
                nav.navigate(Routes.ONBOARDING) { popUpTo(0) }
            }
        }, { confirm = null }, danger = true)
    }
}

@Composable
private fun SettingLink(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, danger: Boolean = false, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(onClick = onClick)
    ) {
        androidx.compose.material3.Icon(icon, null, tint = if (danger) RA.c.danger else RA.c.blueText)
        Text(label, style = MaterialTheme.typography.bodyMedium, color = if (danger) RA.c.danger else RA.c.text, modifier = Modifier.weight(1f))
        androidx.compose.material3.Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = RA.c.textMuted)
    }
}

