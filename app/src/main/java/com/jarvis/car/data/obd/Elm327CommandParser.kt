package com.jarvis.car.data.obd

object Elm327CommandParser {
    fun parsePid(command: String, response: String): Double? {
        val clean = response.uppercase()
        if (clean.contains("NO DATA") || clean.contains("ERROR") || clean.contains("STOPPED")) return null
        val pid = command.trim().replace(" ", "").takeLast(2).toIntOrNull(16) ?: return null
        val marker = "41${pid.toString(16).padStart(2, '0')}"
        val hexResponse = clean.filter { it in "0123456789ABCDEF" }
        val responseStart = hexResponse.indexOf(marker, ignoreCase = true)
        if (responseStart < 0) return null

        // ELM327 returns either "41 0C 1A F8" or, with ATS0, "410C1AF8".
        val data = hexResponse.substring(responseStart + marker.length)
            .chunked(2)
            .mapNotNull { it.toIntOrNull(16) }
        return value(pid, data)
    }

    private fun value(pid: Int, data: List<Int>): Double? = when (pid) {
        0x04, 0x11 -> data.firstOrNull()?.times(100.0 / 255.0)
        0x05, 0x0F -> data.firstOrNull()?.minus(40.0)
        0x0C -> if (data.size >= 2) (data[0] * 256 + data[1]) / 4.0 else null
        0x0D -> data.firstOrNull()?.toDouble()
        else -> null
    }

    fun parseVoltage(response: String): Double? = response.trim().uppercase().removeSuffix("V").trim().toDoubleOrNull()
}
