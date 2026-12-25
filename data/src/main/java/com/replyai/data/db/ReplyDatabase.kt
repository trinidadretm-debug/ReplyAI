package com.replyai.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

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
        AnswerEntity::class,
        AppointmentEntity::class
    ],
    version = 5,
    exportSchema = true
)
abstract class ReplyDatabase : RoomDatabase() {
    abstract fun chatDao(): ChatDao
    abstract fun contactDao(): ContactDao
    abstract fun messageDao(): MessageDao
    abstract fun knowledgeDao(): KnowledgeDao
    abstract fun providerDao(): ProviderDao
    abstract fun activityDao(): ActivityDao
    abstract fun appointmentDao(): AppointmentDao

    companion object {
        const val NAME = "replyai.db"

        /** v5: citas y fuentes predefinidas de la biblioteca. */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `knowledge_sources` ADD COLUMN `baseKey` TEXT")
                db.execSQL("CREATE TABLE IF NOT EXISTS `appointments` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `chatId` TEXT NOT NULL, `clientName` TEXT NOT NULL, `phone` TEXT, `service` TEXT NOT NULL, `notes` TEXT NOT NULL, `startsAt` INTEGER NOT NULL, `minutes` INTEGER NOT NULL, `status` TEXT NOT NULL, `forwarded` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_appointments_startsAt` ON `appointments` (`startsAt`)")
            }
        }
    }
}
