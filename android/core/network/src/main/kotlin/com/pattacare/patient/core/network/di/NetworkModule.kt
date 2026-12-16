package com.pattacare.patient.core.network.di

import com.pattacare.patient.core.network.AccessTokens
import com.pattacare.patient.core.network.AuthApi
import com.pattacare.patient.core.network.AuthInterceptor
import com.pattacare.patient.core.network.CheckInApi
import com.pattacare.patient.core.network.MedicinesApi
import com.pattacare.patient.core.network.NetworkConfig
import com.pattacare.patient.core.network.PattacareApi
import com.pattacare.patient.core.network.PhotoApi
import com.pattacare.patient.core.network.ReadableReplies
import com.pattacare.patient.core.network.ReadingsApi
import com.pattacare.patient.core.network.TokenAuthenticator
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
import javax.inject.Qualifier
import javax.inject.Singleton

/** The client without the patient's token, used for the sign-in calls themselves. */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class PlainClient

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
    @PlainClient
    fun okHttpClient(): OkHttpClient = OkHttpClient
        .Builder()
        .connectTimeout(Duration.ofSeconds(15))
        .readTimeout(Duration.ofSeconds(20))
        .writeTimeout(Duration.ofSeconds(20))
        .callTimeout(Duration.ofSeconds(30))
        .build()

    /** The same client, plus the patient's token on every call and renewal on 401. */
    @Provides
    @Singleton
    fun authorisedClient(@PlainClient plain: OkHttpClient, tokens: AccessTokens): OkHttpClient = plain
        .newBuilder()
        .addInterceptor(AuthInterceptor(tokens))
        .authenticator(TokenAuthenticator(tokens))
        .build()

    @Provides
    @Singleton
    fun pattacareApi(config: NetworkConfig, client: OkHttpClient): PattacareApi =
        retrofit(config, client).create(PattacareApi::class.java)

    @Provides
    @Singleton
    fun medicinesApi(config: NetworkConfig, client: OkHttpClient): MedicinesApi =
        retrofit(config, client).create(MedicinesApi::class.java)

    @Provides
    @Singleton
    fun readingsApi(config: NetworkConfig, client: OkHttpClient): ReadingsApi =
        retrofit(config, client).create(ReadingsApi::class.java)

    @Provides
    @Singleton
    fun checkInApi(config: NetworkConfig, client: OkHttpClient): CheckInApi =
        retrofit(config, client).create(CheckInApi::class.java)

    /** A photo may take long on a slow connection. It goes on as long as anything still moves. */
    @Provides
    @Singleton
    fun photoApi(config: NetworkConfig, client: OkHttpClient): PhotoApi =
        retrofit(config, client.newBuilder().callTimeout(Duration.ofMinutes(5)).build()).create(PhotoApi::class.java)

    @Provides
    @Singleton
    fun authApi(config: NetworkConfig, @PlainClient client: OkHttpClient): AuthApi =
        retrofit(config, client).create(AuthApi::class.java)

    private fun retrofit(config: NetworkConfig, client: OkHttpClient): Retrofit = Retrofit
        .Builder()
        .baseUrl(config.baseUrl)
        .client(client)
        .addConverterFactory(ReadableReplies(json.asConverterFactory("application/json".toMediaType())))
        .build()
}
