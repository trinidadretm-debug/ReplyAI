package com.replyai.data.knowledge

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.replyai.data.db.KnowledgeChunkEntity
import com.replyai.data.db.ReplyDatabase
import com.replyai.domain.model.BaseLibrary
import com.replyai.domain.model.SourceStatus
import com.replyai.domain.model.SourceType
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Indexa una fuente en segundo plano: extrae el texto, lo divide en fragmentos con solapamiento
 * y los guarda en Room (las tablas FTS4 se actualizan por triggers). Estados: PROCESSING → INDEXED | ERROR.
 */
@HiltWorker
class KnowledgeIndexWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val db: ReplyDatabase
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val id = inputData.getLong(KEY_SOURCE_ID, -1)
        val dao = db.knowledgeDao()
        val source = dao.source(id) ?: return@withContext Result.success()
        try {
            dao.setStatus(id, SourceStatus.PROCESSING.name, 5, null)
            val extractor = DocumentExtractor(applicationContext)
            val progress: (Int) -> Unit = { p -> runBlocking { dao.setStatus(id, SourceStatus.PROCESSING.name, 5 + p * 75 / 100, null) } }
            val extracted = when (SourceType.valueOf(source.type)) {
                SourceType.TEXT -> Extracted(source.rawText.orEmpty().lines().filterNot { BaseLibrary.PLACEHOLDER in it }.joinToString("\n"))
                SourceType.GUIDE -> return@withContext Result.success() // se envía completa: no se indexa
                SourceType.PDF -> extractor.extractPdf(File(source.uri!!), progress)
                SourceType.EXCEL -> extractor.extractExcel(File(source.uri!!), progress)
            }
            val chunks = Chunker.chunk(extracted.text)
            if (chunks.isEmpty()) throw IllegalStateException(
                if (BaseLibrary.PLACEHOLDER in source.rawText.orEmpty()) "Completa la plantilla: sustituye ${BaseLibrary.PLACEHOLDER} por tus datos"
                else "No se encontró texto para indexar"
            )
            dao.deleteChunks(id)
            dao.setStatus(id, SourceStatus.PROCESSING.name, 85, null)
            chunks.chunked(50).forEachIndexed { batch, list ->
                dao.insertChunks(list.mapIndexed { i, text -> KnowledgeChunkEntity(sourceId = id, position = batch * 50 + i, text = text) })
            }
            val fresh = dao.source(id) ?: return@withContext Result.success()
            dao.updateSource(
                fresh.copy(
                    status = SourceStatus.INDEXED.name, progress = 100, error = null, chunkCount = chunks.size,
                    pages = extracted.pages, sheets = extracted.sheets, rows = extracted.rows, words = extracted.words
                )
            )
            Result.success()
        } catch (t: Throwable) {
            dao.setStatus(id, SourceStatus.ERROR.name, 0, t.message ?: t.javaClass.simpleName)
            Result.failure()
        }
    }

    companion object {
        const val KEY_SOURCE_ID = "source_id"
    }
}
