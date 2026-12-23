package com.jarvis.car.core.bluetooth

import com.jarvis.car.domain.model.BluetoothDeviceInfo
import kotlinx.coroutines.flow.Flow

interface BluetoothTransport {
    fun pairedDevices(): List<BluetoothDeviceInfo>
    suspend fun connect(device: BluetoothDeviceInfo)
    suspend fun write(command: String)
    fun responses(): Flow<String>
    suspend fun disconnect()
}
