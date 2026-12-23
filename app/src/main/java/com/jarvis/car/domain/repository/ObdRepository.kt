package com.jarvis.car.domain.repository

import com.jarvis.car.domain.model.Telemetry
import kotlinx.coroutines.flow.Flow

interface ObdRepository {
    suspend fun initialize()
    fun telemetry(): Flow<Telemetry>
    suspend fun disconnect()
}
