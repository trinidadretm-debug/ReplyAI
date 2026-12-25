package com.replyai.aiagent.di

import com.replyai.aiagent.provider.AiHttpApi
import com.replyai.aiagent.provider.ProviderRepositoryImpl
import com.replyai.domain.repository.ProviderRepository
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class AiBindings {
    @Binds abstract fun providers(impl: ProviderRepositoryImpl): ProviderRepository
}

@Module
@InstallIn(SingletonComponent::class)
object AiProviders {
    @Provides
    @Singleton
    fun okHttp(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    /** Las peticiones van directas al proveedor elegido: no hay servidores intermedios. */
    @Provides
    @Singleton
    fun api(client: OkHttpClient): AiHttpApi = Retrofit.Builder()
        .baseUrl("https://api.invalid/")
        .client(client)
        .addConverterFactory(Json { ignoreUnknownKeys = true; explicitNulls = false }.asConverterFactory("application/json".toMediaType()))
        .build()
        .create(AiHttpApi::class.java)
}
