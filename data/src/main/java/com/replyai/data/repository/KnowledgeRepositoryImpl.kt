package com.replyai.data.repository

import android.content.Context
import android.net.Uri
import androidx.work.*
import com.replyai.data.db.KnowledgeSourceEntity
import com.replyai.data.db.ReplyDatabase
import com.replyai.data.knowledge.Bm25
import com.replyai.data.knowledge.KnowledgeIndexWorker
import com.replyai.domain.model.*
import com.replyai.domain.repository.KnowledgeRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class KnowledgeRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val db: ReplyDatabase
) : KnowledgeRepository {

    private val dao get() = db.knowledgeDao()
    private val dir: File get() = File(context.filesDir, "knowledge").apply { mkdirs() }

    override fun sources(): Flow<List<KnowledgeSource>> = dao.observeSources().map { list ->
        list.map {
            KnowledgeSource(
                id = it.id, type = SourceType.valueOf(it.type), name = it.name, sizeBytes = it.sizeBytes,
                pages = it.pages, sheets = it.sheets, rows = it.rows, words = it.words,
                status = SourceStatus.valueOf(it.status), progress = it.progress, error = it.error,
                enabled = it.enabled, chunkCount = it.chunkCount, createdAt = it.createdAt
            )
        }
    }

    /** Copia el documento al almacenamiento privado de la app y lo indexa con WorkManager. */
    override suspend fun addDocument(uri: String, displayName: String, type: SourceType, sizeBytes: Long) = withContext(Dispatchers.IO) {
        val id = dao.insertSource(
            KnowledgeSourceEntity(type = type.name, name = displayName, sizeBytes = sizeBytes, status = SourceStatus.PROCESSING.name)
        )
        try {
            val ext = displayName.substringAfterLast('.', if (type == SourceType.PDF) "pdf" else "xlsx")
            val target = File(dir, "$id.$ext")
            context.contentResolver.openInputStream(Uri.parse(uri))!!.use { input -> target.outputStream().use { input.copyTo(it) } }
            dao.source(id)?.let { dao.updateSource(it.copy(uri = target.absolutePath, sizeBytes = target.length())) }
            enqueue(id)
        } catch (t: Throwable) {
            dao.setStatus(id, SourceStatus.ERROR.name, 0, "No se pudo leer el archivo: ${t.message}")
        }
    }

    override suspend fun addText(title: String, text: String) {
        val id = dao.insertSource(
            KnowledgeSourceEntity(
                type = SourceType.TEXT.name, name = title.ifBlank { "Texto " + java.text.SimpleDateFormat("dd/MM HH:mm").format(java.util.Date()) },
                rawText = text, sizeBytes = text.toByteArray().size.toLong(), status = SourceStatus.PROCESSING.name
            )
        )
        enqueue(id)
    }

    override suspend fun reindex(sourceId: Long) {
        dao.setStatus(sourceId, SourceStatus.PROCESSING.name, 0, null)
        enqueue(sourceId)
    }

    override suspend fun setEnabled(sourceId: Long, enabled: Boolean) = dao.setEnabled(sourceId, enabled)

    override suspend fun delete(sourceId: Long) = withContext(Dispatchers.IO) {
        WorkManager.getInstance(context).cancelUniqueWork(workName(sourceId))
        dao.source(sourceId)?.uri?.let { File(it).delete() }
        dao.deleteChunks(sourceId)
        dao.deleteSource(sourceId)
    }

    override suspend fun preview(sourceId: Long): String {
        val texts = dao.chunkTexts(sourceId, 3)
        return if (texts.isEmpty()) dao.source(sourceId)?.rawText?.take(2000) ?: "" else texts.joinToString("\n\n…\n\n").take(3000)
    }

    override suspend fun search(query: String, limit: Int): List<KnowledgeChunk> = withContext(Dispatchers.IO) {
        val terms = Bm25.terms(query)
        if (terms.isEmpty()) return@withContext emptyList()
        val rows = runCatching { dao.match(Bm25.matchExpression(terms)) }.getOrElse { emptyList() }
        rows.map { KnowledgeChunk(it.id, it.sourceId, it.sourceName, it.text, Bm25.score(it.info)) }
            .filter { it.score > 0.0 }
            .sortedByDescending { it.score }
            .take(limit)
    }

    override suspend fun hasIndexedContent(): Boolean = dao.activeChunkCount() > 0

    override suspend fun clearAll() = withContext(Dispatchers.IO) {
        dao.deleteAllChunks()
        dao.deleteAllSources()
        dir.listFiles()?.forEach { it.delete() }
        Unit
    }

    private fun enqueue(id: Long) {
        val request = OneTimeWorkRequestBuilder<KnowledgeIndexWorker>()
            .setInputData(workDataOf(KnowledgeIndexWorker.KEY_SOURCE_ID to id))
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(workName(id), ExistingWorkPolicy.REPLACE, request)
    }

    private fun workName(id: Long) = "knowledge_index_$id"
}
