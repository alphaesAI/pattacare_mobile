package com.pattacare.patient.core.data

import com.pattacare.patient.core.model.ServerStatus
import com.pattacare.patient.core.network.HealthResponse
import com.pattacare.patient.core.network.PattacareApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import retrofit2.Response
import java.io.IOException

class ServerRepositoryTest {
    private fun repository(answer: suspend () -> HealthResponse) = DefaultServerRepository(
        object : PattacareApi {
            override suspend fun health() = Response.success(answer())

            override suspend fun me() = throw UnsupportedOperationException()
        },
    )

    @Test
    fun `online with the version when the backend answers ok`() = runTest {
        assertEquals(ServerStatus.Online("0.1.0"), repository { HealthResponse("ok", "0.1.0") }.status())
    }

    @Test
    fun `offline when the backend cannot be reached`() = runTest {
        assertEquals(ServerStatus.Offline, repository { throw IOException("no network") }.status())
    }

    @Test
    fun `offline when the backend is not ok`() = runTest {
        assertEquals(ServerStatus.Offline, repository { HealthResponse("starting", "0.1.0") }.status())
    }
}
