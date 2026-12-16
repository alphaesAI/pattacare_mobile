package com.pattacare.patient.core.data.session

import kotlinx.coroutines.flow.MutableStateFlow
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

/** The phone's saved values, in memory. */
class MemoryStore(var refresh: String? = null, var number: String? = null) : SessionStore {
    override suspend fun refreshToken() = refresh

    var ended = false

    override suspend fun saveRefreshToken(token: String?, ended: Boolean) {
        refresh = token
        this.ended = ended
    }

    override suspend fun ended() = ended

    override suspend fun hospitalNumber() = number

    override suspend fun saveHospitalNumber(number: String?) {
        this.number = number
    }
}

/** A clock the test moves by hand. */
class TestClock(var now: Instant = Instant.parse("2026-12-13T10:00:00Z")) : Clock() {
    override fun getZone(): ZoneId = ZoneOffset.UTC

    override fun withZone(zone: ZoneId?): Clock = this

    override fun instant(): Instant = now
}

/** Stands in for the Keystore, which Robolectric and the JVM do not have. Reversible on purpose. */
class ReversingCipher : TextCipher {
    override fun encrypt(plain: String) = "enc:" + plain.reversed()

    override fun decrypt(encrypted: String) =
        if (encrypted.startsWith("enc:")) encrypted.removePrefix("enc:").reversed() else null
}

/** Counts what is removed from the phone. */
class FakePhoneData : PhoneData {
    override val unsent = MutableStateFlow(false)
    var cleared = 0
    var keptUnsent = 0

    /** Runs while everything is being removed. */
    var whileClearing: () -> Unit = {}

    override suspend fun clear() {
        whileClearing()
        cleared++
    }

    override suspend fun keepOnlyUnsent() {
        keptUnsent++
    }
}
