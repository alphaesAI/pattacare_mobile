package com.pattacare.patient.di

import com.pattacare.patient.BuildConfig
import com.pattacare.patient.core.network.NetworkConfig
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    @Provides
    @Singleton
    fun networkConfig(): NetworkConfig = NetworkConfig(BuildConfig.API_BASE_URL)
}
