package com.pattacare.patient.core.data.checkin

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.time.Instant
import javax.inject.Inject

/** What the patient decided about wound photos. */
data class PhotoSharing(
    /** Null: not asked yet, or the patient never agreed. */
    val agreedAt: Instant? = null,
    /** Turned off in Profile: the check-in does not ask for a photo. */
    val on: Boolean = true,
) {
    val agreed: Boolean get() = on && agreedAt != null
}

interface PhotoSharingStore {
    val sharing: Flow<PhotoSharing>

    suspend fun save(sharing: PhotoSharing)
}

class DataStorePhotoSharing
@Inject
constructor(private val dataStore: DataStore<Preferences>) : PhotoSharingStore {
    override val sharing: Flow<PhotoSharing> =
        dataStore.data
            .map { PhotoSharing(it[AGREED]?.let(Instant::ofEpochMilli), it[ON] ?: true) }
            .distinctUntilChanged()

    override suspend fun save(sharing: PhotoSharing) {
        dataStore.edit { prefs ->
            val agreedAt = sharing.agreedAt
            if (agreedAt == null) prefs.remove(AGREED) else prefs[AGREED] = agreedAt.toEpochMilli()
            prefs[ON] = sharing.on
        }
    }

    private companion object {
        val AGREED = longPreferencesKey("photo_agreed_at")
        val ON = booleanPreferencesKey("photo_sharing_on")
    }
}
