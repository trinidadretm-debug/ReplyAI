package com.replyai.data.db

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [
        ChatEntity::class,
        ContactEntity::class,
        MessageEntity::class,
        KnowledgeSourceEntity::class,
        KnowledgeChunkEntity::class,
        KnowledgeChunkFts::class,
        ProviderEntity::class,
        ModelEntity::class,
        RequestLogEntity::class,
        DraftEntity::class,
        AnswerEntity::class
    ],
    version = 4,
    exportSchema = false
)
abstract class ReplyDatabase : RoomDatabase() {
    abstract fun chatDao(): ChatDao
    abstract fun contactDao(): ContactDao
    abstract fun messageDao(): MessageDao
    abstract fun knowledgeDao(): KnowledgeDao
    abstract fun providerDao(): ProviderDao
    abstract fun activityDao(): ActivityDao

    companion object {
        const val NAME = "replyai.db"
    }
}
