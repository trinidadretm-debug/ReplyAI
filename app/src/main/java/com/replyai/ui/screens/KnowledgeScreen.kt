package com.replyai.ui.screens

import androidx.compose.runtime.saveable.rememberSaveable
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.replyai.domain.model.KnowledgeSource
import com.replyai.domain.model.SourceStatus
import com.replyai.domain.model.SourceType
import com.replyai.domain.repository.KnowledgeRepository
import com.replyai.domain.repository.SettingsRepository
import com.replyai.ui.components.*
import com.replyai.ui.theme.RA
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class KnowledgeViewModel @Inject constructor(
    private val repo: KnowledgeRepository,
    settings: SettingsRepository
) : ViewModel() {
    val sources = repo.sources().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val useKnowledge = settings.agentSettings.map { it.useKnowledge }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)
    val preview = MutableStateFlow<Pair<String, String>?>(null)

    fun add(uri: String, name: String, type: SourceType, size: Long) = viewModelScope.launch { repo.addDocument(uri, name, type, size) }
    fun addText(title: String, text: String) = viewModelScope.launch { repo.addText(title, text) }
    fun toggle(s: KnowledgeSource) = viewModelScope.launch { repo.setEnabled(s.id, !s.enabled) }
    fun reindex(s: KnowledgeSource) = viewModelScope.launch { repo.reindex(s.id) }
    fun delete(s: KnowledgeSource) = viewModelScope.launch { repo.delete(s.id) }
    fun showPreview(s: KnowledgeSource) = viewModelScope.launch { preview.value = s.name to repo.preview(s.id).ifBlank { "Aún no hay texto indexado." } }
}

@Composable
fun KnowledgeScreen(onBack: () -> Unit, vm: KnowledgeViewModel = hiltViewModel()) {
    val sources by vm.sources.collectAsStateWithLifecycle()
    val useKnowledge by vm.useKnowledge.collectAsStateWithLifecycle()
    val preview by vm.preview.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var title by rememberSaveable { mutableStateOf("") }
    var text by rememberSaveable { mutableStateOf("") }
    var confirmDelete by remember { mutableStateOf<KnowledgeSource?>(null) }
    var textDialog by remember { mutableStateOf(false) }

    fun picked(uri: Uri?, type: SourceType) {
        uri ?: return
        var name = "Documento"
        var size = 0L
        context.contentResolver.query(uri, null, null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                c.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 }?.let { name = c.getString(it) ?: name }
                c.getColumnIndex(OpenableColumns.SIZE).takeIf { it >= 0 }?.let { size = c.getLong(it) }
            }
        }
        vm.add(uri.toString(), name, type, size)
    }
    val pdfPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { picked(it, SourceType.PDF) }
    val excelPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { picked(it, SourceType.EXCEL) }

    ScrollPage {
        ScreenHeader("Biblioteca de conocimiento", "El agente la consulta antes de responder a tus clientes.", onBack = onBack)
        if (!useKnowledge) StatusChip("Desactivada en Agente: el agente no la está consultando", ChipKind.ORANGE)
        else StatusChip("El agente consulta esta biblioteca antes de responder", ChipKind.GREEN)

        val dashColor = RA.c.primary
        Column(
            Modifier.fillMaxWidth()
                .drawBehind {
                    drawRoundRect(
                        dashColor, style = Stroke(2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f))),
                        cornerRadius = CornerRadius(22.dp.toPx())
                    )
                }
                .clip(RoundedCornerShape(22.dp))
                .background(RA.c.blueSoft.copy(alpha = if (RA.c.isDark) 0.5f else 0.7f))
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Añadir conocimiento", style = MaterialTheme.typography.titleSmall, color = RA.c.text)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f)) { PrimaryButton("PDF", onClick = { pdfPicker.launch(arrayOf("application/pdf")) }, height = 44.dp) }
                Box(Modifier.weight(1f)) {
                    PrimaryButton("Excel", color = RA.c.green, height = 44.dp, onClick = {
                        excelPicker.launch(arrayOf("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "application/vnd.ms-excel"))
                    })
                }
                Box(Modifier.weight(1f)) { PrimaryButton("Texto", color = RA.c.primary, height = 44.dp, onClick = { textDialog = true }) }
            }
        }

        when {
            sources == null -> repeat(3) { ShimmerBlock(height = 66.dp) }
            sources!!.isEmpty() -> RCard(Modifier.fillMaxWidth()) {
                Text("Todavía no hay fuentes. Sube tu catálogo, lista de precios, horarios o preguntas frecuentes.", style = MaterialTheme.typography.bodyMedium, color = RA.c.textMuted)
            }
            else -> sources!!.forEach { s ->
                SourceRow(s, onToggle = { vm.toggle(s) }, onPreview = { vm.showPreview(s) }, onReindex = { vm.reindex(s) }, onDelete = { confirmDelete = s })
            }
        }

        RCard(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionLabel("Pegar texto o prompt")
                RTextField(title, { title = it }, placeholder = "Título (p. ej. Horarios y políticas)", modifier = Modifier.fillMaxWidth())
                RTextField(text, { text = it }, placeholder = "Horarios, preguntas frecuentes, políticas…", minLines = 3, maxLines = 10, modifier = Modifier.fillMaxWidth())
                PrimaryButton("Guardar en la biblioteca", height = 42.dp, enabled = text.isNotBlank(), onClick = {
                    vm.addText(title.trim(), text.trim()); title = ""; text = ""
                })
            }
        }
    }

    if (textDialog) {
        var dTitle by remember { mutableStateOf("") }
        var dText by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { textDialog = false }, containerColor = RA.c.surface, shape = RoundedCornerShape(24.dp),
            title = { Text("Añadir texto", style = MaterialTheme.typography.titleLarge, color = RA.c.text) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    RTextField(dTitle, { dTitle = it }, placeholder = "Título", modifier = Modifier.fillMaxWidth())
                    RTextField(dText, { dText = it }, placeholder = "Pega aquí horarios, FAQ, políticas…", minLines = 5, maxLines = 12, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                TextButton(onClick = { vm.addText(dTitle.trim(), dText.trim()); textDialog = false }, enabled = dText.isNotBlank()) {
                    Text("Guardar en la biblioteca", color = RA.c.primaryStrong)
                }
            },
            dismissButton = { TextButton({ textDialog = false }) { Text("Cancelar", color = RA.c.textMuted) } }
        )
    }
    confirmDelete?.let { s ->
        ConfirmDialog("Eliminar fuente", "Se borrará «${s.name}» y su índice del dispositivo.", "Eliminar", onConfirm = { vm.delete(s) }, onDismiss = { confirmDelete = null }, danger = true)
    }
    preview?.let { (name, body) ->
        AlertDialog(
            onDismissRequest = { vm.preview.value = null }, containerColor = RA.c.surface, shape = RoundedCornerShape(24.dp),
            title = { Text(name, style = MaterialTheme.typography.titleLarge, color = RA.c.text) },
            text = { Text(body, style = MaterialTheme.typography.bodySmall, color = RA.c.text, modifier = Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) },
            confirmButton = { TextButton({ vm.preview.value = null }) { Text("Cerrar", color = RA.c.primaryStrong) } }
        )
    }
}

@Composable
private fun SourceRow(s: KnowledgeSource, onToggle: () -> Unit, onPreview: () -> Unit, onReindex: () -> Unit, onDelete: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val (label, bg, fg) = when (s.type) {
        SourceType.PDF -> Triple("PDF", RA.c.orangeSoft, RA.c.orangeText)
        SourceType.EXCEL -> Triple("XLS", RA.c.greenSoft, RA.c.greenText)
        SourceType.TEXT -> Triple("TXT", RA.c.blueSoft, RA.c.blueText)
    }
    RCard(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)).background(bg), contentAlignment = Alignment.Center) {
                Text(label, style = MaterialTheme.typography.labelMedium, color = fg)
            }
            Column(Modifier.weight(1f)) {
                Text(s.name, style = MaterialTheme.typography.titleSmall, color = if (s.enabled) RA.c.text else RA.c.textMuted, maxLines = 1)
                val detail = when {
                    s.status == SourceStatus.PROCESSING -> "Procesando…"
                    s.status == SourceStatus.ERROR -> s.error ?: "Error"
                    s.type == SourceType.PDF -> "${s.pages ?: 0} páginas · ${formatSize(s.sizeBytes)}"
                    s.type == SourceType.EXCEL -> "${s.sheets ?: 0} hojas · ${s.rows ?: 0} filas"
                    else -> "Texto · ${formatWords(s.words ?: 0)}"
                } + if (!s.enabled) " · desactivada" else ""
                Text(detail, style = MaterialTheme.typography.labelSmall, color = if (s.status == SourceStatus.ERROR) RA.c.danger else RA.c.textMuted, maxLines = 2)
                if (s.status == SourceStatus.PROCESSING) {
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { s.progress / 100f }, color = RA.c.orange, trackColor = RA.c.blueSoft,
                        modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(9.dp))
                    )
                }
            }
            when (s.status) {
                SourceStatus.INDEXED -> StatusChip("Indexado", ChipKind.GREEN)
                SourceStatus.PROCESSING -> StatusChip("${s.progress}%", ChipKind.ORANGE)
                SourceStatus.ERROR -> StatusChip("Error", ChipKind.RED)
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreHoriz, "Opciones de ${s.name}", tint = RA.c.textMuted) }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem({ Text(if (s.enabled) "Desactivar" else "Activar") }, { menu = false; onToggle() }, leadingIcon = { Icon(if (s.enabled) Icons.Rounded.ToggleOff else Icons.Rounded.ToggleOn, null) })
                    DropdownMenuItem({ Text("Previsualizar") }, { menu = false; onPreview() }, leadingIcon = { Icon(Icons.Rounded.Visibility, null) })
                    DropdownMenuItem({ Text(if (s.status == SourceStatus.ERROR) "Reintentar" else "Reindexar") }, { menu = false; onReindex() }, leadingIcon = { Icon(Icons.Rounded.Refresh, null) })
                    DropdownMenuItem({ Text("Eliminar", color = RA.c.danger) }, { menu = false; onDelete() }, leadingIcon = { Icon(Icons.Rounded.Delete, null, tint = RA.c.danger) })
                }
            }
        }
    }
}

private fun formatSize(b: Long): String = when {
    b >= 1_000_000 -> "%.1f MB".format(b / 1_000_000.0)
    b >= 1000 -> "${b / 1000} KB"
    else -> "$b B"
}

private fun formatWords(w: Int): String = if (w >= 1000) "%.1fk palabras".format(w / 1000.0) else "$w palabras"
