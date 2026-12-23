package com.jarvis.car.data.obd

import com.jarvis.car.core.bluetooth.BluetoothTransport
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout

class Elm327Client(private val transport: BluetoothTransport) {
    private val lock = Any()
    suspend fun initialize() {
        listOf("ATZ", "ATE0", "ATL0", "ATS0", "ATH0", "ATSP0").forEach { command(it) }
        val response = command("0100")
        if (response.contains("UNABLE", true) || response.contains("ERROR", true)) error("ECU did not respond")
    }

    suspend fun readPid(command: String): Double? = Elm327CommandParser.parsePid(command, command(command))
    suspend fun readVoltage(): Double? = Elm327CommandParser.parseVoltage(command("ATRV"))

    private suspend fun command(value: String): String {
        synchronized(lock) { }
        transport.write("$value\r")
        return try { withTimeout(3_000) { transport.responses().first { it.contains(">") }.substringBefore(">") } }
        catch (_: TimeoutCancellationException) { throw IllegalStateException("Timed out waiting for ELM327 response to $value") }
    }
}
