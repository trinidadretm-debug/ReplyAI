package com.replyai.domain.model

/** GUIDE: instrucciones de atención que la IA recibe siempre. El resto son datos que se buscan según la pregunta. */
enum class SourceType { PDF, EXCEL, TEXT, GUIDE }

enum class SourceStatus { PROCESSING, INDEXED, ERROR }

data class KnowledgeSource(
    val id: Long,
    val type: SourceType,
    val name: String,
    val sizeBytes: Long,
    val pages: Int?,
    val sheets: Int?,
    val rows: Int?,
    val words: Int?,
    val status: SourceStatus,
    val progress: Int,
    val error: String?,
    val enabled: Boolean,
    val chunkCount: Int,
    val createdAt: Long,
    /** Clave en [BaseLibrary] si la fuente vino con la app. */
    val baseKey: String? = null
) {
    val isEditable: Boolean get() = type == SourceType.TEXT || type == SourceType.GUIDE
}

data class KnowledgeChunk(
    val id: Long,
    val sourceId: Long,
    val sourceName: String,
    val text: String,
    val score: Double
)
