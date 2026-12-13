package com.pattacare.patient.core.data

import com.pattacare.patient.core.model.ServerStatus
import com.pattacare.patient.core.network.PattacareApi
import kotlinx.coroutines.CancellationException
import java.io.IOException
import javax.inject.Inject

interface ServerRepository {
    suspend fun status(): ServerStatus
}

class DefaultServerRepository
@Inject
constructor(private val api: PattacareApi) : ServerRepository {
    override suspend fun status(): ServerStatus = try {
        val health = api.health()
        if (health.status == "ok") ServerStatus.Online(health.version) else ServerStatus.Offline
    } catch (e: CancellationException) {
        throw e
    } catch (_: IOException) {
        ServerStatus.Offline
    } catch (_: retrofit2.HttpException) {
        ServerStatus.Offline
    }
}
