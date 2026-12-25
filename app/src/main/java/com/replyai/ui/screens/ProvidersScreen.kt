package com.replyai.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.replyai.domain.model.*
import com.replyai.domain.repository.ProviderRepository
import com.replyai.domain.repository.SettingsRepository
import com.replyai.ui.components.*
import com.replyai.ui.theme.RA
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class ProvidersViewModel @Inject constructor(
    private val repo: ProviderRepository,
    private val settings: SettingsRepository
) : ViewModel() {
    val providers = repo.providers().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val primary = settings.primaryModel.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val fallback = settings.fallbackModel.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val allModels = repo.allModels().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val expanded = MutableStateFlow<String?>(null)
    val verifying = MutableStateFlow<Set<String>>(emptySet())
    val messages = MutableStateFlow<Map<String, String>>(emptyMap())
    val testing = MutableStateFlow(false)
    val testResult = MutableStateFlow<Pair<String, ModelTestResult>?>(null)

    fun models(providerId: String) = repo.models(providerId)

    suspend fun maskedKey(id: String) = repo.maskedKey(id)

    fun toggle(id: String) { expanded.value = if (expanded.value == id) null else id }

    fun saveAndVerify(id: String, key: String?, baseUrl: String? = null) = viewModelScope.launch {
        if (!baseUrl.isNullOrBlank()) repo.setBaseUrl(id, baseUrl)
        if (key != null) repo.saveApiKey(id, key)
        verifying.update { it + id }
        repo.verify(id)
            .onSuccess { n -> messages.update { it + (id to "$n modelos detectados") } }
            .onFailure { e -> messages.update { it + (id to (e.message ?: "Error")) } }
        verifying.update { it - id }
    }

    fun setPrimary(ref: ModelRef) = viewModelScope.launch {
        settings.setPrimaryModel(ref)
        if (fallback.value == ref) settings.setFallbackModel(null)
    }

    fun setFallback(ref: ModelRef?) = viewModelScope.launch {
        if (ref != null && primary.value == ref) return@launch
        settings.setFallbackModel(ref)
    }

    fun test(ref: ModelRef?) = viewModelScope.launch {
        if (ref == null) return@launch
        testing.value = true
        val name = allModels.value.firstOrNull { it.providerId == ref.providerId && it.id == ref.modelId }?.name ?: ref.modelId
        testResult.value = name to repo.testModel(ref)
        testing.value = false
    }

    fun addCustom(name: String, url: String, key: String) = viewModelScope.launch {
        val id = repo.addCustom(name, url, key)
        expanded.value = id
        saveAndVerify(id, null)
    }

    fun removeCustom(id: String) = viewModelScope.launch { repo.removeCustom(id) }

    fun disconnect(id: String) = viewModelScope.launch {
        repo.disconnect(id)
        messages.update { it - id }
    }
}

@Composable
fun ProvidersScreen(vm: ProvidersViewModel = hiltViewModel()) {
    val primary by vm.primary.collectAsStateWithLifecycle()
    val testing by vm.testing.collectAsStateWithLifecycle()
    ScrollPage(bottomBarSpace = true) {
        ScreenHeader("Proveedores de IA", "Solo pega tu API key; los modelos se detectan solos.")
        ProvidersList(vm = vm)
        PrimaryButton(
            "Probar modelo principal", onClick = { vm.test(primary) }, enabled = primary != null, loading = testing,
            icon = Icons.Rounded.Bolt
        )
    }
}

@Composable
fun ProvidersList(compact: Boolean = false, vm: ProvidersViewModel = hiltViewModel()) {
    val providers by vm.providers.collectAsStateWithLifecycle()
    val expanded by vm.expanded.collectAsStateWithLifecycle()
    val testResult by vm.testResult.collectAsStateWithLifecycle()
    var showAdd by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (providers.isEmpty()) repeat(4) { ShimmerBlock(height = 54.dp) }
        providers.forEach { p ->
            ProviderCard(p, expanded == p.id, vm, compact)
        }
        OutlineButton("Añadir proveedor personalizado", onClick = { showAdd = true }, icon = Icons.Rounded.Add)
    }

    if (showAdd) AddProviderDialog(onDismiss = { showAdd = false }, onAdd = { n, u, k -> vm.addCustom(n, u, k); showAdd = false })
    testResult?.let { (name, r) ->
        AlertDialog(
            onDismissRequest = { vm.testResult.value = null },
            containerColor = RA.c.surface,
            shape = RoundedCornerShape(24.dp),
            title = { Text(if (r.success) "Modelo funcionando" else "La prueba falló", style = MaterialTheme.typography.titleLarge, color = RA.c.text) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(name, style = MaterialTheme.typography.titleSmall, color = RA.c.textMuted)
                    StatusChip("Latencia ${r.latencyMs} ms", if (r.success) ChipKind.GREEN else ChipKind.ORANGE)
                    Text(if (r.success) r.reply else r.error.orEmpty(), style = MaterialTheme.typography.bodyMedium, color = RA.c.text)
                }
            },
            confirmButton = { TextButton({ vm.testResult.value = null }) { Text("Cerrar", color = RA.c.primaryStrong) } }
        )
    }
}

@Composable
private fun ProviderCard(p: ProviderConfig, open: Boolean, vm: ProvidersViewModel, compact: Boolean) {
    val verifying by vm.verifying.collectAsStateWithLifecycle()
    val messages by vm.messages.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val isVerifying = p.id in verifying

    RCard(
        Modifier.fillMaxWidth().animateContentSize(),
        border = if (open) BorderStroke(2.dp, RA.c.primary) else null,
        padding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().heightIn(min = 32.dp).clickable { vm.toggle(p.id) }
        ) {
            Text(p.name, style = MaterialTheme.typography.titleMedium, color = RA.c.text, modifier = Modifier.weight(1f))
            when {
                isVerifying -> StatusChip("Verificando…", ChipKind.BLUE)
                p.status == ProviderStatus.CONNECTED -> StatusChip("Conectado", ChipKind.GREEN)
                p.status == ProviderStatus.ERROR -> StatusChip("Error", ChipKind.RED)
                else -> StatusChip("Sin configurar", ChipKind.ORANGE)
            }
        }
        AnimatedVisibility(open) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 12.dp)) {
                var key by remember(p.id) { mutableStateOf("") }
                var masked by remember(p.id) { mutableStateOf<String?>(null) }
                var visible by remember { mutableStateOf(false) }
                LaunchedEffect(p.id, p.hasKey) { masked = vm.maskedKey(p.id) }
                var url by remember(p.id, p.baseUrl) { mutableStateOf(p.baseUrl) }
                if (!p.kind.needsKey) {
                    if (p.kind == ProviderKind.LM_STUDIO) {
                        Text(
                            "En LM Studio: Developer → Start Server y activa «Serve on Local Network». " +
                                "Desde BlueStacks o el emulador usa 10.0.2.2; desde un teléfono, la IP local de tu PC (p. ej. http://192.168.1.10:1234/v1).",
                            style = MaterialTheme.typography.bodySmall, color = RA.c.textMuted
                        )
                    }
                    RTextField(value = url, onValueChange = { url = it.trim() }, placeholder = "http://IP:puerto/v1", modifier = Modifier.fillMaxWidth())
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    RTextField(
                        value = key, onValueChange = { key = it.trim() },
                        placeholder = masked ?: if (p.kind.needsKey) "Pega tu API key" else "API key (opcional)",
                        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                        trailing = {
                            Icon(
                                if (visible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = if (visible) "Ocultar key" else "Mostrar key",
                                tint = RA.c.textMuted,
                                modifier = Modifier.size(22.dp).clickable { visible = !visible }
                            )
                        },
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = { vm.saveAndVerify(p.id, key.ifBlank { null }, url.takeIf { !p.kind.needsKey }); key = "" },
                        enabled = !isVerifying && (key.isNotBlank() || p.hasKey || !p.kind.needsKey),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = RA.c.primary, contentColor = RA.c.onAccent),
                        modifier = Modifier.height(46.dp)
                    ) { Text("Verificar", style = MaterialTheme.typography.titleSmall) }
                }
                val msg = messages[p.id] ?: p.statusMessage
                if (msg != null) Text(msg, style = MaterialTheme.typography.labelMedium, color = if (p.status == ProviderStatus.ERROR) RA.c.danger else RA.c.textMuted)
                if (p.kind.keyHelpUrl.isNotBlank()) {
                    Text(
                        "¿No tienes key? Obtenerla en ${Uri.parse(p.kind.keyHelpUrl).host}",
                        style = MaterialTheme.typography.labelMedium, color = RA.c.blueText,
                        modifier = Modifier.clickable { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(p.kind.keyHelpUrl))) }.padding(vertical = 4.dp)
                    )
                }
                if (isVerifying) repeat(3) { ShimmerBlock(height = 52.dp) }
                else if (p.modelCount > 0) ModelList(p, vm, compact)
                var confirm by remember(p.id) { mutableStateOf(false) }
                if (p.kind == ProviderKind.CUSTOM) {
                    TextButton(onClick = { confirm = true }) { Text("Eliminar proveedor", color = RA.c.danger) }
                } else if (p.hasKey || p.modelCount > 0) {
                    TextButton(onClick = { confirm = true }) { Text("Desconectar", color = RA.c.danger) }
                }
                if (confirm) {
                    val custom = p.kind == ProviderKind.CUSTOM
                    ConfirmDialog(
                        title = if (custom) "¿Eliminar ${p.name}?" else "¿Desconectar ${p.name}?",
                        text = "Se borrarán la API key y los modelos detectados. Si un modelo de este proveedor era el principal " +
                            "o el respaldo, se quitará (el respaldo de otro proveedor pasa a principal).",
                        confirm = if (custom) "Eliminar" else "Desconectar",
                        onConfirm = { if (custom) vm.removeCustom(p.id) else vm.disconnect(p.id); confirm = false },
                        onDismiss = { confirm = false },
                        danger = true
                    )
                }
            }
        }
    }
}

private enum class ModelFilter(val label: String) { ALL("Todos"), FREE("Gratis"), PAID("De pago"), VISION("Visión"), LONG("Contexto largo") }

@Composable
private fun ModelList(p: ProviderConfig, vm: ProvidersViewModel, compact: Boolean) {
    val models by vm.models(p.id).collectAsStateWithLifecycle(emptyList())
    val primary by vm.primary.collectAsStateWithLifecycle()
    val fallback by vm.fallback.collectAsStateWithLifecycle()
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(ModelFilter.ALL) }
    var showAll by remember { mutableStateOf(false) }
    var menuFor by remember { mutableStateOf<String?>(null) }

    val filtered = models.filter { m ->
        (query.isBlank() || m.name.contains(query, true) || m.id.contains(query, true)) && when (filter) {
            ModelFilter.ALL -> true
            ModelFilter.FREE -> m.free
            ModelFilter.PAID -> !m.free
            ModelFilter.VISION -> m.vision
            ModelFilter.LONG -> (m.contextLength ?: 0) >= 100_000
        }
    }.sortedWith(compareByDescending<AiModel> { ModelRef(it.providerId, it.id) == primary || ModelRef(it.providerId, it.id) == fallback })

    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("${models.size} modelos detectados · ${filter.label}", style = MaterialTheme.typography.labelMedium, color = RA.c.textMuted, modifier = Modifier.weight(1f))
        IconButton(onClick = { vm.saveAndVerify(p.id, null) }) { Icon(Icons.Rounded.Refresh, "Refrescar modelos", tint = RA.c.blueText) }
    }
    RTextField(query, { query = it }, placeholder = "Buscar modelo…", modifier = Modifier.fillMaxWidth(),
        trailing = { Icon(Icons.Rounded.Search, null, tint = RA.c.textMuted) })
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        ModelFilter.entries.forEach { f -> FilterPill(f.label, filter == f) { filter = f } }
    }
    val shown = if (showAll || compact.not() && filtered.size <= 8) filtered else filtered.take(if (compact) 4 else 8)
    shown.forEach { m ->
        val ref = ModelRef(m.providerId, m.id)
        val isPrimary = ref == primary
        val isFallback = ref == fallback
        Box {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                    .background(if (isPrimary) RA.c.greenSoft else RA.c.surfaceAlt)
                    .clickable { menuFor = m.id }
                    .heightIn(min = 52.dp)
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Column(Modifier.weight(1f)) {
                    Text(m.name, style = MaterialTheme.typography.titleSmall, color = RA.c.text, maxLines = 1)
                    Text(modelDetail(m), style = MaterialTheme.typography.labelSmall, color = RA.c.textMuted, maxLines = 1)
                }
                when {
                    isPrimary -> Text("✓ Principal", style = MaterialTheme.typography.labelSmall, color = RA.c.greenText)
                    isFallback -> Text("Respaldo", style = MaterialTheme.typography.labelSmall, color = RA.c.orangeText)
                }
            }
            DropdownMenu(expanded = menuFor == m.id, onDismissRequest = { menuFor = null }) {
                DropdownMenuItem(text = { Text("Usar como principal") }, onClick = { vm.setPrimary(ref); menuFor = null }, leadingIcon = { Icon(Icons.Rounded.Star, null) })
                DropdownMenuItem(
                    text = { Text(if (isFallback) "Quitar como respaldo" else "Usar como respaldo") },
                    onClick = { vm.setFallback(if (isFallback) null else ref); menuFor = null },
                    leadingIcon = { Icon(Icons.Rounded.Shield, null) }, enabled = !isPrimary
                )
                DropdownMenuItem(text = { Text("Probar modelo") }, onClick = { vm.test(ref); menuFor = null }, leadingIcon = { Icon(Icons.Rounded.Bolt, null) })
            }
        }
    }
    if (filtered.size > shown.size) {
        TextButton(onClick = { showAll = true }) { Text("Ver los ${filtered.size} modelos", color = RA.c.blueText) }
    }
    if (filtered.isEmpty()) Text("Ningún modelo coincide con el filtro.", style = MaterialTheme.typography.bodySmall, color = RA.c.textMuted)
}

fun modelDetail(m: AiModel): String = buildList {
    m.contextLength?.let { add("Contexto " + if (it >= 1_000_000) "${it / 1_000_000}M" else "${it / 1000}k") }
    // Estos proveedores son gratis solo hasta el tope de uso de la cuenta
    if (m.free) add(if (m.providerId in setOf("ollama", "groq", "mistral", "gemini", "cerebras")) "Gratis con límite de uso" else "Gratis") else if (m.promptPrice != null) add("$" + "%.2f".format(m.promptPrice) + "/M entrada")
    if (m.vision) add("Visión")
}.joinToString(" · ").ifBlank { m.id }

@Composable
private fun AddProviderDialog(onDismiss: () -> Unit, onAdd: (String, String, String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var key by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = RA.c.surface,
        shape = RoundedCornerShape(24.dp),
        title = { Text("Proveedor personalizado", style = MaterialTheme.typography.titleLarge, color = RA.c.text) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Cualquier servidor compatible con la API de OpenAI: Ollama local, LM Studio, Groq, Together…", style = MaterialTheme.typography.bodySmall, color = RA.c.textMuted)
                RTextField(name, { name = it }, placeholder = "Nombre (p. ej. Groq)", modifier = Modifier.fillMaxWidth())
                RTextField(url, { url = it.trim() }, placeholder = "https://api.groq.com/openai/v1", modifier = Modifier.fillMaxWidth())
                RTextField(key, { key = it.trim() }, placeholder = "API key (opcional)", visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(onClick = { onAdd(name, url, key) }, enabled = url.startsWith("http")) { Text("Añadir y verificar", color = RA.c.primaryStrong) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar", color = RA.c.textMuted) } }
    )
}
