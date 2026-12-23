package com.jarvis.car.data.obd

import com.jarvis.car.domain.repository.ObdRepository
import com.jarvis.car.domain.model.Telemetry
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

class ObdRepositoryImpl(private val client: Elm327Client) : ObdRepository {
    override suspend fun initialize() = client.initialize()
    override fun telemetry(): Flow<Telemetry> = flow {
        var last = Telemetry()
        while (true) {
            var successfulReads = 0
            var next = last
            runCatching { client.readPid("010C")?.toInt()?.let { next = next.copy(rpm = it); successfulReads++ } }
            runCatching { client.readPid("010D")?.toInt()?.let { next = next.copy(speedKph = it); successfulReads++ } }
            runCatching { client.readPid("0105")?.toInt()?.let { next = next.copy(coolantC = it); successfulReads++ } }
            runCatching { client.readPid("0104")?.let { next = next.copy(engineLoadPercent = it); successfulReads++ } }
            runCatching { client.readPid("0111")?.let { next = next.copy(throttlePercent = it); successfulReads++ } }
            runCatching { client.readPid("010F")?.toInt()?.let { next = next.copy(intakeAirC = it); successfulReads++ } }
            runCatching { client.readVoltage()?.let { next = next.copy(adapterVoltage = it); successfulReads++ } }
            last = next.copy(
                lastUpdatedMillis = if (successfulReads > 0) System.currentTimeMillis() else last.lastUpdatedMillis,
                isStale = successfulReads == 0
            )
            emit(last); delay(1_000)
        }
    }
    override suspend fun disconnect() = Unit
}
