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
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.replyai.domain.model.BaseLibrary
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
    val editor = MutableStateFlow<EditorState?>(null)

    fun newText(type: SourceType) { editor.value = EditorState(null, type, "", "") }
    fun edit(s: KnowledgeSource) = viewModelScope.launch { editor.value = EditorState(s.id, s.type, s.name, repo.content(s.id)) }
    fun save(e: EditorState, title: String, text: String) = viewModelScope.launch {
        if (e.id == null) repo.addText(title, text, e.type) else repo.updateText(e.id, title, text)
        editor.value = null
    }
    fun restoreBase() = viewModelScope.launch { repo.restoreBase() }
    fun toggle(s: KnowledgeSource) = viewModelScope.launch { repo.setEnabled(s.id, !s.enabled) }
    fun reindex(s: KnowledgeSource) = viewModelScope.launch { repo.reindex(s.id) }
    fun delete(s: KnowledgeSource) = viewModelScope.launch { repo.delete(s.id) }
    fun showPreview(s: KnowledgeSource) = viewModelScope.launch { preview.value = s.name to repo.preview(s.id).ifBlank { "Aún no hay texto indexado." } }
}

/** Texto o guía que se está escribiendo. id nulo = nuevo. */
data class EditorState(val id: Long?, val type: SourceType, val title: String, val text: String)

@Composable
fun KnowledgeScreen(onBack: () -> Unit, vm: KnowledgeViewModel = hiltViewModel()) {
    val sources by vm.sources.collectAsStateWithLifecycle()
    val useKnowledge by vm.useKnowledge.collectAsStateWithLifecycle()
    val preview by vm.preview.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val editor by vm.editor.collectAsStateWithLifecycle()
    var confirmRestore by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<KnowledgeSource?>(null) }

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
            Text("Añadir información del negocio", style = MaterialTheme.typography.titleSmall, color = RA.c.text)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f)) { PrimaryButton("PDF", onClick = { pdfPicker.launch(arrayOf("application/pdf")) }, height = 44.dp) }
                Box(Modifier.weight(1f)) {
                    PrimaryButton("Excel", color = RA.c.green, height = 44.dp, onClick = {
                        excelPicker.launch(arrayOf("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "application/vnd.ms-excel"))
                    })
                }
                Box(Modifier.weight(1f)) { PrimaryButton("Texto", color = RA.c.primary, height = 44.dp, onClick = { vm.newText(SourceType.TEXT) }) }
            }
        }

        when {
            sources == null -> repeat(3) { ShimmerBlock(height = 66.dp) }
            else -> {
                val (guides, documents) = sources!!.partition { it.type == SourceType.GUIDE }
                @Composable
                fun row(s: KnowledgeSource) = SourceRow(
                    s, onToggle = { vm.toggle(s) }, onEdit = { vm.edit(s) }, onPreview = { vm.showPreview(s) },
                    onReindex = { vm.reindex(s) }, onDelete = { confirmDelete = s }
                )

                SectionLabel("Información del negocio")
                Text("La IA busca aquí los datos que necesita para cada pregunta.", style = MaterialTheme.typography.bodySmall, color = RA.c.textMuted)
                if (documents.isEmpty()) RCard(Modifier.fillMaxWidth()) {
                    Text("Todavía no hay fuentes. Sube tu catálogo, lista de precios, horarios o preguntas frecuentes.", style = MaterialTheme.typography.bodyMedium, color = RA.c.textMuted)
                }
                documents.forEach { row(it) }

                SectionLabel("Guías de atención al cliente")
                Text("Instrucciones que la IA sigue en todas las conversaciones. Toca una para editarla.", style = MaterialTheme.typography.bodySmall, color = RA.c.textMuted)
                guides.sortedBy { it.id }.forEach { row(it) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.weight(1f)) { OutlineButton("Nueva guía", onClick = { vm.newText(SourceType.GUIDE) }) }
                    Box(Modifier.weight(1f)) { OutlineButton("Restaurar base", onClick = { confirmRestore = true }) }
                }
            }
        }
    }

    editor?.let { e -> TextEditorDialog(e, onDismiss = { vm.editor.value = null }, onSave = { t, b -> vm.save(e, t, b) }) }
    if (confirmRestore) ConfirmDialog(
        "Restaurar guías predefinidas", "Las guías que vinieron con la app vuelven a su texto original y reaparecen las que borraste. Las tuyas y los datos de tu negocio no cambian.",
        "Restaurar", onConfirm = { vm.restoreBase() }, onDismiss = { confirmRestore = false }
    )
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
private fun TextEditorDialog(e: EditorState, onDismiss: () -> Unit, onSave: (String, String) -> Unit) {
    var title by rememberSaveable(e.id) { mutableStateOf(e.title) }
    var text by rememberSaveable(e.id) { mutableStateOf(e.text) }
    val guide = e.type == SourceType.GUIDE
    AlertDialog(
        // Tocar fuera no cierra: se perdería lo escrito.
        onDismissRequest = onDismiss, properties = DialogProperties(dismissOnClickOutside = false),
        containerColor = RA.c.surface, shape = RoundedCornerShape(24.dp),
        title = {
            Text(
                (if (e.id == null) "Añadir " else "Editar ") + (if (guide) "guía" else "texto"),
                style = MaterialTheme.typography.titleLarge, color = RA.c.text
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                RTextField(title, { title = it }, placeholder = "Título", modifier = Modifier.fillMaxWidth())
                RTextField(
                    text, { text = it }, minLines = 6, maxLines = 14, modifier = Modifier.fillMaxWidth(),
                    placeholder = if (guide) "Cómo debe actuar la IA ante una situación…" else "Pega aquí horarios, precios, políticas…"
                )
                if (BaseLibrary.PLACEHOLDER in text) Text(
                    "Sustituye ${BaseLibrary.PLACEHOLDER} por tus datos. Las líneas sin completar no se usan.",
                    style = MaterialTheme.typography.labelSmall, color = RA.c.textMuted
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(title.trim(), text.trim()) }, enabled = text.isNotBlank()) { Text("Guardar", color = RA.c.primaryStrong) }
        },
        dismissButton = { TextButton(onDismiss) { Text("Cancelar", color = RA.c.textMuted) } }
    )
}

@Composable
private fun SourceRow(s: KnowledgeSource, onToggle: () -> Unit, onEdit: () -> Unit, onPreview: () -> Unit, onReindex: () -> Unit, onDelete: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val (label, bg, fg) = when (s.type) {
        SourceType.PDF -> Triple("PDF", RA.c.orangeSoft, RA.c.orangeText)
        SourceType.EXCEL -> Triple("XLS", RA.c.greenSoft, RA.c.greenText)
        SourceType.TEXT -> Triple("TXT", RA.c.blueSoft, RA.c.blueText)
        SourceType.GUIDE -> Triple("GUÍA", RA.c.orangeSoft, RA.c.orangeText)
    }
    RCard(Modifier.fillMaxWidth(), onClick = if (s.isEditable) onEdit else null, padding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)).background(bg), contentAlignment = Alignment.Center) {
                Text(label, style = MaterialTheme.typography.labelMedium, color = fg)
            }
            Column(Modifier.weight(1f)) {
                Text(s.name, style = MaterialTheme.typography.titleSmall, color = if (s.enabled) RA.c.text else RA.c.textMuted, maxLines = 2)
                val detail = when {
                    s.status == SourceStatus.PROCESSING -> "Procesando…"
                    s.status == SourceStatus.ERROR -> s.error ?: "Error"
                    s.type == SourceType.PDF -> "${s.pages ?: 0} páginas · ${formatSize(s.sizeBytes)}"
                    s.type == SourceType.EXCEL -> "${s.sheets ?: 0} hojas · ${s.rows ?: 0} filas"
                    s.type == SourceType.GUIDE -> formatWords(s.words ?: 0)
                    s.chunkCount == 0 -> "Toca para completar tus datos"
                    else -> "Texto · ${formatWords(s.words ?: 0)}"
                }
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
                SourceStatus.INDEXED -> when {
                    !s.enabled -> StatusChip("Apagada", ChipKind.NEUTRAL)
                    s.type == SourceType.GUIDE -> StatusChip("En uso", ChipKind.GREEN)
                    else -> StatusChip("Indexado", ChipKind.GREEN)
                }
                SourceStatus.PROCESSING -> StatusChip("${s.progress}%", ChipKind.ORANGE)
                SourceStatus.ERROR -> StatusChip("Error", ChipKind.RED)
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreHoriz, "Opciones de ${s.name}", tint = RA.c.textMuted) }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem({ Text(if (s.enabled) "Desactivar" else "Activar") }, { menu = false; onToggle() }, leadingIcon = { Icon(if (s.enabled) Icons.Rounded.ToggleOff else Icons.Rounded.ToggleOn, null) })
                    if (s.isEditable) DropdownMenuItem({ Text("Editar") }, { menu = false; onEdit() }, leadingIcon = { Icon(Icons.Rounded.Edit, null) })
                    if (s.type != SourceType.GUIDE) {
                        DropdownMenuItem({ Text("Previsualizar") }, { menu = false; onPreview() }, leadingIcon = { Icon(Icons.Rounded.Visibility, null) })
                        DropdownMenuItem({ Text(if (s.status == SourceStatus.ERROR) "Reintentar" else "Reindexar") }, { menu = false; onReindex() }, leadingIcon = { Icon(Icons.Rounded.Refresh, null) })
                    }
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
