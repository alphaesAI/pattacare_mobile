package com.pattacare.patient.core.data.session

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.first
import javax.inject.Inject

/** What the app keeps on the phone between launches. Never the password or the access token. */
interface SessionStore {
    suspend fun refreshToken(): String?

    suspend fun saveRefreshToken(token: String?)

    suspend fun hospitalNumber(): String?

    suspend fun saveHospitalNumber(number: String?)
}

/** Both values are encrypted with [TextCipher] before they are written. */
class EncryptedSessionStore
@Inject
constructor(
    private val dataStore: DataStore<Preferences>,
    private val cipher: TextCipher,
) : SessionStore {
    override suspend fun refreshToken(): String? = read(REFRESH)

    override suspend fun saveRefreshToken(token: String?) = write(REFRESH, token)

    override suspend fun hospitalNumber(): String? = read(NUMBER)

    override suspend fun saveHospitalNumber(number: String?) = write(NUMBER, number)

    private suspend fun read(key: Preferences.Key<String>): String? {
        val saved = dataStore.data.first()[key] ?: return null
        val plain = cipher.decrypt(saved)
        // A value that cannot be decrypted is useless; remove it so the app starts clean.
        if (plain == null) write(key, null)
        return plain
    }

    private suspend fun write(key: Preferences.Key<String>, value: String?) {
        dataStore.edit { prefs ->
            if (value == null) prefs.remove(key) else prefs[key] = cipher.encrypt(value)
        }
    }

    private companion object {
        val REFRESH = stringPreferencesKey("refresh_token")
        val NUMBER = stringPreferencesKey("hospital_number")
    }
}
