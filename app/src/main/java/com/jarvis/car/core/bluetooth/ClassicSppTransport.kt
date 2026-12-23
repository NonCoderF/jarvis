package com.jarvis.car.core.bluetooth

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import com.jarvis.car.domain.model.BluetoothDeviceInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.UUID

class ClassicSppTransport(private val adapter: BluetoothAdapter?) : BluetoothTransport {
    private var socket: BluetoothSocket? = null
    private var device: BluetoothDevice? = null
    private val sppUuid = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")

    @SuppressLint("MissingPermission")
    override fun pairedDevices(): List<BluetoothDeviceInfo> = adapter?.bondedDevices.orEmpty()
        .map { BluetoothDeviceInfo(it.address, it.name ?: "Unknown device") }
        .sortedByDescending { it.name.contains("ELM", true) || it.name.contains("OBD", true) }

    @SuppressLint("MissingPermission")
    override suspend fun connect(device: BluetoothDeviceInfo) = withContext(Dispatchers.IO) {
        val remote = adapter?.getRemoteDevice(device.address) ?: error("Bluetooth adapter unavailable")
        adapter.cancelDiscovery()
        socket = remote.createRfcommSocketToServiceRecord(sppUuid)
        try { socket!!.connect() } catch (e: IOException) { socket?.close(); socket = null; throw IOException("Could not connect to ${device.name}", e) }
        this@ClassicSppTransport.device = remote
    }

    override suspend fun write(command: String) = withContext(Dispatchers.IO) {
        val output = socket?.outputStream ?: error("Bluetooth is not connected")
        output.write(command.toByteArray(Charsets.US_ASCII)); output.flush()
    }

    override fun responses(): Flow<String> = flow {
        val input = socket?.inputStream ?: return@flow
        val buffer = ByteArray(256)
        while (true) {
            val count = withContext(Dispatchers.IO) { input.read(buffer) }
            if (count < 0) break
            if (count > 0) emit(String(buffer, 0, count, Charsets.US_ASCII))
        }
    }

    override suspend fun disconnect() = withContext(Dispatchers.IO) { socket?.close(); socket = null; device = null }
}
