package com.pattacare.patient.core.network.di

import com.pattacare.patient.core.network.NetworkConfig
import com.pattacare.patient.core.network.PattacareApi
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.time.Duration
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {
    /** Unknown fields are ignored, so a newer backend never breaks an older app. */
    private val json =
        Json {
            ignoreUnknownKeys = true
            explicitNulls = false
        }

    /**
     * No logging interceptor: request and response bodies hold health data and tokens, and must
     * never reach the phone's log, not even in debug builds.
     */
    @Provides
    @Singleton
    fun okHttpClient(): OkHttpClient = OkHttpClient
        .Builder()
        .connectTimeout(Duration.ofSeconds(15))
        .readTimeout(Duration.ofSeconds(20))
        .writeTimeout(Duration.ofSeconds(20))
        .callTimeout(Duration.ofSeconds(30))
        .build()

    @Provides
    @Singleton
    fun pattacareApi(config: NetworkConfig, client: OkHttpClient): PattacareApi = Retrofit
        .Builder()
        .baseUrl(config.baseUrl)
        .client(client)
        .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
        .build()
        .create(PattacareApi::class.java)
}
