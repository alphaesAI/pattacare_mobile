package com.pattacare.patient.core.data.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStoreFile
import com.pattacare.patient.core.data.DefaultServerRepository
import com.pattacare.patient.core.data.ServerRepository
import com.pattacare.patient.core.data.checkin.CheckInRepository
import com.pattacare.patient.core.data.checkin.DataStorePhotoSharing
import com.pattacare.patient.core.data.checkin.DefaultCheckInRepository
import com.pattacare.patient.core.data.checkin.DefaultWoundPhotos
import com.pattacare.patient.core.data.checkin.PhotoFile
import com.pattacare.patient.core.data.checkin.PhotoSharingStore
import com.pattacare.patient.core.data.checkin.PrivatePhotoFile
import com.pattacare.patient.core.data.checkin.WoundPhotos
import com.pattacare.patient.core.data.medicines.DefaultMedicineRepository
import com.pattacare.patient.core.data.medicines.MedicineRepository
import com.pattacare.patient.core.data.readings.DefaultReadingRepository
import com.pattacare.patient.core.data.readings.ReadingRepository
import com.pattacare.patient.core.data.session.ApplicationScope
import com.pattacare.patient.core.data.session.DefaultPhoneData
import com.pattacare.patient.core.data.session.DefaultSessionRepository
import com.pattacare.patient.core.data.session.EncryptedSessionStore
import com.pattacare.patient.core.data.session.KeystoreTextCipher
import com.pattacare.patient.core.data.session.PhoneData
import com.pattacare.patient.core.data.session.SessionRepository
import com.pattacare.patient.core.data.session.SessionStore
import com.pattacare.patient.core.data.session.TextCipher
import com.pattacare.patient.core.network.AccessTokens
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.time.Clock
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
interface DataModule {
    @Binds
    fun serverRepository(repository: DefaultServerRepository): ServerRepository

    @Binds
    fun sessionRepository(repository: DefaultSessionRepository): SessionRepository

    @Binds
    fun accessTokens(repository: DefaultSessionRepository): AccessTokens

    @Binds
    fun medicineRepository(repository: DefaultMedicineRepository): MedicineRepository

    @Binds
    fun readingRepository(repository: DefaultReadingRepository): ReadingRepository

    @Binds
    fun checkInRepository(repository: DefaultCheckInRepository): CheckInRepository

    @Binds
    fun woundPhotos(photos: DefaultWoundPhotos): WoundPhotos

    @Binds
    fun photoFile(file: PrivatePhotoFile): PhotoFile

    @Binds
    fun photoSharing(store: DataStorePhotoSharing): PhotoSharingStore

    @Binds
    fun sessionStore(store: EncryptedSessionStore): SessionStore

    @Binds
    fun phoneData(data: DefaultPhoneData): PhoneData

    @Binds
    fun textCipher(cipher: KeystoreTextCipher): TextCipher

    companion object {
        @Provides
        @Singleton
        fun dataStore(@ApplicationContext context: Context): DataStore<Preferences> =
            PreferenceDataStoreFactory.create { context.preferencesDataStoreFile("session") }

        @Provides
        @Singleton
        @ApplicationScope
        fun applicationScope(): CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

        @Provides
        fun clock(): Clock = Clock.systemUTC()
    }
}
