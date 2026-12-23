package com.jarvis.car.domain.model

data class Telemetry(
    val rpm: Int? = null,
    val speedKph: Int? = null,
    val coolantC: Int? = null,
    val throttlePercent: Double? = null,
    val engineLoadPercent: Double? = null,
    val intakeAirC: Int? = null,
    val adapterVoltage: Double? = null,
    val lastUpdatedMillis: Long? = null,
    val isStale: Boolean = false
)

data class BluetoothDeviceInfo(val address: String, val name: String)
