package com.pattacare.patient.core.data.di

import com.pattacare.patient.core.data.DefaultServerRepository
import com.pattacare.patient.core.data.ServerRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
interface DataModule {
    @Binds
    fun serverRepository(repository: DefaultServerRepository): ServerRepository
}
