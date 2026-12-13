package com.pattacare.patient.core.data.session

import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

/** The phone's saved values, in memory. */
class MemoryStore(var refresh: String? = null, var number: String? = null) : SessionStore {
    override suspend fun refreshToken() = refresh

    override suspend fun saveRefreshToken(token: String?) {
        refresh = token
    }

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
