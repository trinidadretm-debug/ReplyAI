package com.replyai.data.db

import androidx.room.*
import kotlinx.coroutines.flow.Flow

data class ChatWithContact(
    @Embedded val chat: ChatEntity,
    @ColumnInfo(name = "c_agenda") val agendaName: String?,
    @ColumnInfo(name = "c_push") val pushName: String?,
    @ColumnInfo(name = "c_phone") val phone: String?,
    @ColumnInfo(name = "c_photo") val photoUrl: String?
)

@Dao
interface ChatDao {
    @Query(
        """SELECT chats.*, contacts.agendaName AS c_agenda, contacts.pushName AS c_push,
           contacts.phone AS c_phone, contacts.photoUrl AS c_photo
           FROM chats LEFT JOIN contacts ON contacts.jid = chats.chatId
           WHERE chats.chatId != 'status@broadcast'
           ORDER BY chats.lastTimestamp DESC"""
    )
    fun observeAll(): Flow<List<ChatWithContact>>

    @Query(
        """SELECT chats.*, contacts.agendaName AS c_agenda, contacts.pushName AS c_push,
           contacts.phone AS c_phone, contacts.photoUrl AS c_photo
           FROM chats LEFT JOIN contacts ON contacts.jid = chats.chatId WHERE chats.chatId = :chatId"""
    )
    fun observe(chatId: String): Flow<ChatWithContact?>

    @Query("SELECT * FROM chats WHERE chatId = :chatId")
    suspend fun get(chatId: String): ChatEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(chat: ChatEntity): Long

    @Update
    suspend fun update(chat: ChatEntity)

    @Query("UPDATE chats SET lastMessage = :text, lastTimestamp = :ts, unreadCount = unreadCount + :unreadDelta WHERE chatId = :chatId AND lastTimestamp <= :ts")
    suspend fun touch(chatId: String, text: String, ts: Long, unreadDelta: Int)

    @Query("UPDATE chats SET unreadCount = 0 WHERE chatId = :chatId")
    suspend fun clearUnread(chatId: String)

    @Query("UPDATE chats SET aiPaused = :paused, pausedReason = :reason, pausedUntil = :until WHERE chatId = :chatId")
    suspend fun setPaused(chatId: String, paused: Boolean, reason: String?, until: Long?)

    @Query("UPDATE chats SET selected = :selected WHERE chatId = :chatId")
    suspend fun setSelected(chatId: String, selected: Boolean)

    @Query(
        """SELECT EXISTS(SELECT 1 FROM chats WHERE selected = 1 AND (chatId = :chatId OR chatId IN
           (SELECT o.jid FROM contacts o JOIN contacts me ON me.phone = o.phone WHERE me.jid = :chatId AND me.phone != '')))"""
    )
    suspend fun isSelected(chatId: String): Boolean

    @Query("SELECT COUNT(*) FROM chats")
    suspend fun count(): Int

    @Query("DELETE FROM chats")
    suspend fun deleteAll()
}

@Dao
interface ContactDao {
    @Query("SELECT * FROM contacts ORDER BY COALESCE(agendaName, pushName, phone) COLLATE NOCASE")
    fun observeAll(): Flow<List<ContactEntity>>

    @Query("SELECT * FROM contacts WHERE jid = :jid")
    suspend fun get(jid: String): ContactEntity?

    @Upsert
    suspend fun upsert(contact: ContactEntity)

    @Upsert
    suspend fun upsertAll(contacts: List<ContactEntity>)

    @Query("SELECT COUNT(*) FROM contacts WHERE isGroup = 0")
    suspend fun count(): Int

    @Query("DELETE FROM contacts")
    suspend fun deleteAll()
}

@Dao
interface MessageDao {
    @Query("SELECT * FROM messages WHERE chatId = :chatId ORDER BY timestamp ASC")
    fun observe(chatId: String): Flow<List<MessageEntity>>

    @Query("SELECT * FROM (SELECT * FROM messages WHERE chatId = :chatId ORDER BY timestamp DESC LIMIT :limit) ORDER BY timestamp ASC")
    suspend fun recent(chatId: String, limit: Int): List<MessageEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(messages: List<MessageEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(message: MessageEntity)

    @Query("SELECT COUNT(*) FROM messages")
    suspend fun count(): Int

    @Query("DELETE FROM messages")
    suspend fun deleteAll()
}

@Dao
interface KnowledgeDao {
    @Query("SELECT * FROM knowledge_sources ORDER BY createdAt DESC")
    fun observeSources(): Flow<List<KnowledgeSourceEntity>>

    @Query("SELECT * FROM knowledge_sources WHERE id = :id")
    suspend fun source(id: Long): KnowledgeSourceEntity?

    @Insert
    suspend fun insertSource(source: KnowledgeSourceEntity): Long

    @Update
    suspend fun updateSource(source: KnowledgeSourceEntity)

    @Query("UPDATE knowledge_sources SET status = :status, progress = :progress, error = :error WHERE id = :id")
    suspend fun setStatus(id: Long, status: String, progress: Int, error: String?)

    @Query("UPDATE knowledge_sources SET enabled = :enabled WHERE id = :id")
    suspend fun setEnabled(id: Long, enabled: Boolean)

    @Query("SELECT rawText FROM knowledge_sources WHERE type = 'GUIDE' AND enabled = 1 ORDER BY id")
    suspend fun activeGuides(): List<String?>

    @Query("SELECT * FROM knowledge_sources WHERE baseKey = :key LIMIT 1")
    suspend fun byBaseKey(key: String): KnowledgeSourceEntity?

    @Query("DELETE FROM knowledge_sources WHERE id = :id")
    suspend fun deleteSource(id: Long)

    @Insert
    suspend fun insertChunks(chunks: List<KnowledgeChunkEntity>)

    @Query("DELETE FROM knowledge_chunks WHERE sourceId = :sourceId")
    suspend fun deleteChunks(sourceId: Long)

    @Query("SELECT text FROM knowledge_chunks WHERE sourceId = :sourceId ORDER BY position LIMIT :limit")
    suspend fun chunkTexts(sourceId: Long, limit: Int): List<String>

    @Query(
        """SELECT knowledge_chunks.id AS id, knowledge_chunks.sourceId AS sourceId, knowledge_chunks.text AS text,
           knowledge_sources.name AS sourceName, matchinfo(knowledge_chunks_fts, 'pcnalx') AS info
           FROM knowledge_chunks_fts
           JOIN knowledge_chunks ON knowledge_chunks.id = knowledge_chunks_fts.rowid
           JOIN knowledge_sources ON knowledge_sources.id = knowledge_chunks.sourceId
           WHERE knowledge_chunks_fts MATCH :match AND knowledge_sources.enabled = 1 AND knowledge_sources.status = 'INDEXED'
           LIMIT 200"""
    )
    suspend fun match(match: String): List<ChunkMatch>

    @Query("SELECT COUNT(*) FROM knowledge_chunks JOIN knowledge_sources ON knowledge_sources.id = knowledge_chunks.sourceId WHERE knowledge_sources.enabled = 1 AND knowledge_sources.status = 'INDEXED'")
    suspend fun activeChunkCount(): Int

    @Query("DELETE FROM knowledge_chunks")
    suspend fun deleteAllChunks()

    @Query("DELETE FROM knowledge_sources")
    suspend fun deleteAllSources()
}

data class ChunkMatch(
    val id: Long,
    val sourceId: Long,
    val text: String,
    val sourceName: String,
    val info: ByteArray
)

@Dao
interface ProviderDao {
    @Query("SELECT * FROM providers ORDER BY sortOrder, name")
    fun observeAll(): Flow<List<ProviderEntity>>

    @Query("SELECT * FROM providers WHERE id = :id")
    suspend fun get(id: String): ProviderEntity?

    @Query("SELECT * FROM providers")
    suspend fun all(): List<ProviderEntity>

    @Upsert
    suspend fun upsert(provider: ProviderEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(providers: List<ProviderEntity>)

    @Query("UPDATE providers SET status = :status, statusMessage = :message WHERE id = :id")
    suspend fun setStatus(id: String, status: String, message: String?)

    @Query("UPDATE providers SET baseUrl = :baseUrl WHERE id = :id")
    suspend fun setBaseUrl(id: String, baseUrl: String)

    @Query("DELETE FROM providers WHERE id = :id")
    suspend fun delete(id: String)

    @Query("SELECT * FROM models WHERE providerId = :providerId ORDER BY free DESC, name COLLATE NOCASE")
    fun observeModels(providerId: String): Flow<List<ModelEntity>>

    @Query("SELECT * FROM models ORDER BY name COLLATE NOCASE")
    fun observeAllModels(): Flow<List<ModelEntity>>

    @Query("SELECT * FROM models WHERE providerId = :providerId AND id = :id")
    suspend fun model(providerId: String, id: String): ModelEntity?

    @Query("SELECT COUNT(*) FROM models WHERE providerId = :providerId")
    fun observeModelCount(providerId: String): Flow<Int>

    @Query("DELETE FROM models WHERE providerId = :providerId")
    suspend fun deleteModels(providerId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertModels(models: List<ModelEntity>)

    @Transaction
    suspend fun replaceModels(providerId: String, models: List<ModelEntity>) {
        deleteModels(providerId)
        insertModels(models)
    }
}

@Dao
interface AppointmentDao {
    @Query("SELECT * FROM appointments ORDER BY startsAt")
    fun observeAll(): Flow<List<AppointmentEntity>>

    @Query("SELECT * FROM appointments WHERE id = :id")
    suspend fun get(id: Long): AppointmentEntity?

    @Query("SELECT * FROM appointments WHERE status = 'SCHEDULED' AND startsAt + minutes * 60000 > :now ORDER BY startsAt")
    suspend fun scheduledEndingAfter(now: Long): List<AppointmentEntity>

    @Insert
    suspend fun insert(appointment: AppointmentEntity): Long

    @Query("UPDATE appointments SET status = :status WHERE id = :id")
    suspend fun setStatus(id: Long, status: String)

    @Query("UPDATE appointments SET forwarded = 1 WHERE id = :id")
    suspend fun setForwarded(id: Long)

    @Query("DELETE FROM appointments WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM appointments")
    suspend fun deleteAll()
}

data class DayCount(val day: String, val total: Int)

@Dao
interface ActivityDao {
    @Query("SELECT * FROM request_logs ORDER BY timestamp DESC LIMIT 500")
    fun observeLogs(): Flow<List<RequestLogEntity>>

    @Insert
    suspend fun insertLog(log: RequestLogEntity)

    @Query("DELETE FROM request_logs WHERE timestamp < :before")
    suspend fun pruneLogs(before: Long)

    @Query("SELECT * FROM drafts ORDER BY createdAt DESC")
    fun observeDrafts(): Flow<List<DraftEntity>>

    @Query("SELECT COUNT(*) FROM drafts")
    fun observeDraftCount(): Flow<Int>

    @Query("SELECT * FROM drafts WHERE id = :id")
    suspend fun draft(id: Long): DraftEntity?

    @Insert
    suspend fun insertDraft(draft: DraftEntity): Long

    @Query("DELETE FROM drafts WHERE id = :id")
    suspend fun deleteDraft(id: Long)

    @Insert
    suspend fun insertAnswer(answer: AnswerEntity)

    @Query("SELECT COUNT(*) FROM answers WHERE chatId = :chatId AND timestamp >= :since")
    suspend fun answersSince(chatId: String, since: Long): Int

    @Query("SELECT * FROM answers WHERE timestamp >= :since")
    fun observeAnswersSince(since: Long): Flow<List<AnswerEntity>>

    @Query("DELETE FROM request_logs")
    suspend fun deleteLogs()

    @Query("DELETE FROM drafts")
    suspend fun deleteDrafts()

    @Query("DELETE FROM answers")
    suspend fun deleteAnswers()
}
