package com.pattacare.patient.core.data.session

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class EncryptedSessionStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var file: File

    private fun TestScope.dataStore() = PreferenceDataStoreFactory.create(scope = backgroundScope) {
        folder.newFile("session.preferences_pb").also { file = it }.also { it.delete() }
    }

    @Test
    fun `values are saved encrypted and read back`() = runTest {
        val store = EncryptedSessionStore(dataStore(), ReversingCipher())

        store.saveRefreshToken("my-refresh-token")
        store.saveHospitalNumber("TEST-0001")

        assertEquals("my-refresh-token", store.refreshToken())
        assertEquals("TEST-0001", store.hospitalNumber())
        val onDisk = file.readBytes().toString(Charsets.ISO_8859_1)
        assertFalse("my-refresh-token" in onDisk)
        assertFalse("TEST-0001" in onDisk)
    }

    @Test
    fun `a value that cannot be decrypted is removed`() = runTest {
        val data = dataStore()
        data.edit { it[stringPreferencesKey("refresh_token")] = "not encrypted by us" }
        val store = EncryptedSessionStore(data, ReversingCipher())

        assertNull(store.refreshToken())
        assertNull(store.refreshToken())
    }

    @Test
    fun `saving nothing removes the value`() = runTest {
        val store = EncryptedSessionStore(dataStore(), ReversingCipher())
        store.saveRefreshToken("x")

        store.saveRefreshToken(null)

        assertNull(store.refreshToken())
    }

    @Test
    fun `why there is no sign-in is kept until the next one`() = runTest {
        val store = EncryptedSessionStore(dataStore(), ReversingCipher())
        store.saveRefreshToken("x")
        assertFalse(store.ended())

        store.saveRefreshToken(null, ended = true)
        assertNull(store.refreshToken())
        assertTrue(store.ended())

        store.saveRefreshToken("y")
        assertFalse(store.ended())
        store.saveRefreshToken(null)
        assertFalse(store.ended())
    }
}
