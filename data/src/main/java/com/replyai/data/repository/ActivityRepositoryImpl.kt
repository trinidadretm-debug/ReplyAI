package com.replyai.data.repository

import com.replyai.data.db.*
import com.replyai.domain.model.DashboardStats
import com.replyai.domain.model.Draft
import com.replyai.domain.model.RequestLog
import com.replyai.domain.repository.ActivityRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ActivityRepositoryImpl @Inject constructor(private val db: ReplyDatabase) : ActivityRepository {

    private val dao get() = db.activityDao()

    override fun logs(): Flow<List<RequestLog>> = dao.observeLogs().map { list ->
        list.map {
            RequestLog(
                it.id, it.timestamp, it.chatId, it.chatTitle, it.providerName, it.model,
                it.inputTokens, it.outputTokens, it.latencyMs, it.success, it.error, it.incoming, it.response
            )
        }
    }

    override fun drafts(): Flow<List<Draft>> = dao.observeDrafts().map { list -> list.map { it.toDomain() } }

    override fun stats(): Flow<DashboardStats> {
        val zone = ZoneId.systemDefault()
        val monday = LocalDate.now(zone).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val since = monday.atStartOfDay(zone).toInstant().toEpochMilli()
        return combine(dao.observeAnswersSince(since), dao.observeDraftCount()) { answers, drafts ->
            val today = LocalDate.now(zone)
            val weekly = IntArray(7)
            var todayCount = 0
            answers.forEach {
                val date = Instant.ofEpochMilli(it.timestamp).atZone(zone).toLocalDate()
                weekly[date.dayOfWeek.value - 1]++
                if (date == today) todayCount++
            }
            val todayAnswers = answers.filter { Instant.ofEpochMilli(it.timestamp).atZone(zone).toLocalDate() == today }
            DashboardStats(
                answeredToday = todayCount,
                avgLatencyMs = if (todayAnswers.isEmpty()) 0 else todayAnswers.map { it.latencyMs }.average().toLong(),
                // Estimación: ~1,5 min de una persona por respuesta (leer, escribir y enviar).
                timeSavedMinutes = (todayCount * 3) / 2,
                weekly = weekly.toList(),
                pendingDrafts = drafts
            )
        }
    }

    override suspend fun log(entry: RequestLog) {
        dao.insertLog(
            RequestLogEntity(
                timestamp = entry.timestamp, chatId = entry.chatId, chatTitle = entry.chatTitle,
                providerName = entry.providerName, model = entry.model, inputTokens = entry.inputTokens,
                outputTokens = entry.outputTokens, latencyMs = entry.latencyMs, success = entry.success,
                error = entry.error, incoming = entry.incoming.take(500), response = entry.response.take(1000)
            )
        )
        dao.pruneLogs(System.currentTimeMillis() - 30L * 24 * 3600 * 1000)
    }

    override suspend fun addDraft(chatId: String, chatTitle: String, incoming: String, proposed: String) {
        dao.insertDraft(DraftEntity(chatId = chatId, chatTitle = chatTitle, incomingText = incoming, proposedReply = proposed))
    }

    override suspend fun removeDraft(id: Long) = dao.deleteDraft(id)

    override suspend fun draft(id: Long): Draft? = dao.draft(id)?.toDomain()

    override suspend fun recordAnswered(chatId: String, latencyMs: Long) {
        dao.insertAnswer(AnswerEntity(chatId = chatId, timestamp = System.currentTimeMillis(), latencyMs = latencyMs))
    }

    override suspend fun answeredInLastHour(chatId: String): Int =
        dao.answersSince(chatId, System.currentTimeMillis() - 3_600_000L)

    override suspend fun clearAll() {
        dao.deleteLogs()
        dao.deleteDrafts()
        dao.deleteAnswers()
    }

    private fun DraftEntity.toDomain() = Draft(id, chatId, chatTitle, incomingText, proposedReply, createdAt)
}
