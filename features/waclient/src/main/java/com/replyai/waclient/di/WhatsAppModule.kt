package com.replyai.waclient.di

import com.replyai.domain.repository.WhatsAppRepository
import com.replyai.waclient.WhatsAppRepositoryImpl
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class WhatsAppModule {
    @Binds abstract fun whatsApp(impl: WhatsAppRepositoryImpl): WhatsAppRepository
}
