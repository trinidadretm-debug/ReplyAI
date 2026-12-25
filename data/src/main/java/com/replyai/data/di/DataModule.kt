package com.replyai.data.di

import android.content.Context
import androidx.room.Room
import com.replyai.data.db.ReplyDatabase
import com.replyai.data.repository.ActivityRepositoryImpl
import com.replyai.data.repository.AppointmentRepositoryImpl
import com.replyai.data.repository.ChatRepositoryImpl
import com.replyai.data.repository.KnowledgeRepositoryImpl
import com.replyai.data.repository.SettingsRepositoryImpl
import com.replyai.domain.repository.ActivityRepository
import com.replyai.domain.repository.AppointmentRepository
import com.replyai.domain.repository.ChatRepository
import com.replyai.domain.repository.KnowledgeRepository
import com.replyai.domain.repository.SettingsRepository
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class DataBindings {
    @Binds abstract fun chats(impl: ChatRepositoryImpl): ChatRepository
    @Binds abstract fun settings(impl: SettingsRepositoryImpl): SettingsRepository
    @Binds abstract fun knowledge(impl: KnowledgeRepositoryImpl): KnowledgeRepository
    @Binds abstract fun appointments(impl: AppointmentRepositoryImpl): AppointmentRepository
    @Binds abstract fun activity(impl: ActivityRepositoryImpl): ActivityRepository
}

@Module
@InstallIn(SingletonComponent::class)
object DataProviders {
    @Provides
    @Singleton
    fun database(@ApplicationContext context: Context): ReplyDatabase =
        Room.databaseBuilder(context, ReplyDatabase::class.java, ReplyDatabase.NAME)
            // Solo las versiones 1-3 (datos de demostración) se pueden descartar. A partir de la 4 hay datos reales:
            // cada cambio de esquema necesita una Migration (o AutoMigration con los esquemas de data/schemas).
            .fallbackToDestructiveMigrationFrom(1, 2, 3)
            .addMigrations(ReplyDatabase.MIGRATION_4_5)
            .build()
}
