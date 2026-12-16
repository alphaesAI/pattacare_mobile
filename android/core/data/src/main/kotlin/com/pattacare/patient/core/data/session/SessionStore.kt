package com.pattacare.patient.core.data.session

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.first
import javax.inject.Inject

/** What the app keeps on the phone between launches. Never the password or the access token. */
interface SessionStore {
    suspend fun refreshToken(): String?

    /** [ended]: the token is removed because the sign-in ended by itself, not by signing out. */
    suspend fun saveRefreshToken(token: String?, ended: Boolean = false)

    /** True when the last sign-in ended by itself. */
    suspend fun ended(): Boolean

    suspend fun hospitalNumber(): String?

    suspend fun saveHospitalNumber(number: String?)
}

/** The token and the number are encrypted with [TextCipher] before they are written. */
class EncryptedSessionStore
@Inject
constructor(
    private val dataStore: DataStore<Preferences>,
    private val cipher: TextCipher,
) : SessionStore {
    override suspend fun refreshToken(): String? = read(REFRESH)

    /** Both in one step, so a phone that stops in between still knows why there is no sign-in. */
    override suspend fun saveRefreshToken(token: String?, ended: Boolean) {
        dataStore.edit { prefs ->
            if (token == null) prefs.remove(REFRESH) else prefs[REFRESH] = cipher.encrypt(token)
            if (ended) prefs[ENDED] = true else prefs.remove(ENDED)
        }
    }

    override suspend fun ended(): Boolean = dataStore.data.first()[ENDED] == true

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
        val ENDED = booleanPreferencesKey("sign_in_ended")
    }
}
