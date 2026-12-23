package com.jarvis.car.ai

import com.jarvis.car.BuildConfig
import com.jarvis.car.domain.model.Telemetry
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

data class VehicleIntelligenceRequest(
    val deviceId: String,
    val vehicle: String,
    val timestamp: String,
    val telemetry: Telemetry
)

data class VehicleIntelligenceResponse(
    val status: String?,
    val deviceId: String?,
    val timestamp: String?,
    val analysis: AnalysisDto?,
    val speech: SpeechDto?,
    val rawJson: String,
    val httpStatus: Int = 200
) {
    companion object {
        fun fromJson(rawJson: String): VehicleIntelligenceResponse {
            val root = JSONObject(rawJson)
            val analysisJson = root.optJSONObject("analysis")
            val speechJson = root.optJSONObject("speech")
            return VehicleIntelligenceResponse(
                status = root.optNullableString("status"),
                deviceId = root.optNullableString("device_id"),
                timestamp = root.optNullableString("timestamp"),
                analysis = analysisJson?.let {
                    AnalysisDto(
                        priority = it.optNullableString("priority"),
                        observation = it.optNullableString("observation"),
                        events = it.optStringArray("events")
                    )
                },
                speech = speechJson?.let {
                    SpeechDto(
                        shouldSpeak = it.optBoolean("shouldSpeak", false),
                        text = it.optNullableString("text")
                    )
                },
                rawJson = rawJson
            )
        }
    }
}

data class AnalysisDto(
    val priority: String?,
    val observation: String?,
    val events: List<VehicleEventDto>
)

data class VehicleEventDto(
    val code: String?,
    val severity: String?,
    val message: String?
)

data class SpeechDto(
    val shouldSpeak: Boolean,
    val text: String?
)

class SupabaseHttpException(val httpStatus: Int, message: String) : RuntimeException(message)

/** Small dependency-free HTTP client for the deployed Supabase Edge Function. */
class SupabaseVehicleIntelligenceClient(
    private val endpoint: String = ENDPOINT,
    private val publishableKey: String = BuildConfig.SUPABASE_PUBLISHABLE_KEY,
    private val deviceToken: String = BuildConfig.JARVIS_DEVICE_TOKEN
) {
    fun requestBody(request: VehicleIntelligenceRequest): String = request.toJson().toString(2)

    fun analyze(request: VehicleIntelligenceRequest): VehicleIntelligenceResponse {
        val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 10_000
            readTimeout = 15_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Accept", "application/json")
            // The deployed function currently accepts the same anonymous POST as the
            // working curl request. Add optional headers when configured, but never
            // block the request because a key/token is absent.
            if (publishableKey.isNotBlank()) {
                setRequestProperty("apikey", publishableKey)
                setRequestProperty("Authorization", "Bearer $publishableKey")
            }
            if (deviceToken.isNotBlank()) setRequestProperty("x-jarvis-device-token", deviceToken)
        }

        return try {
            connection.outputStream.bufferedWriter(Charsets.UTF_8).use { it.write(requestBody(request)) }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.let { input -> BufferedReader(InputStreamReader(input, Charsets.UTF_8)).use { it.readText() } }.orEmpty()
            if (status !in 200..299) throw SupabaseHttpException(status, body.ifBlank { "Supabase returned HTTP $status" })
            if (body.isBlank()) throw IllegalStateException("Supabase returned an empty response")
            VehicleIntelligenceResponse.fromJson(body).copy(httpStatus = status)
        } finally {
            connection.disconnect()
        }
    }

    private fun VehicleIntelligenceRequest.toJson(): JSONObject = JSONObject().apply {
        put("device_id", deviceId)
        put("vehicle", vehicle)
        put("timestamp", timestamp)
        put("telemetry", JSONObject().apply {
            put("rpm", telemetry.rpm ?: JSONObject.NULL)
            put("speedKph", telemetry.speedKph ?: JSONObject.NULL)
            put("coolantC", telemetry.coolantC ?: JSONObject.NULL)
            put("throttlePercent", telemetry.throttlePercent ?: JSONObject.NULL)
            put("engineLoadPercent", telemetry.engineLoadPercent ?: JSONObject.NULL)
            put("intakeAirC", telemetry.intakeAirC ?: JSONObject.NULL)
            put("adapterVoltage", telemetry.adapterVoltage ?: JSONObject.NULL)
        })
    }

    companion object {
        const val ENDPOINT = "https://jmyqvrvrguhfujgombqe.supabase.co/functions/v1/vehicle-intelligence"
    }
}

private fun JSONObject.optNullableString(name: String): String? = if (isNull(name)) null else optString(name).takeIf { it.isNotBlank() }

private fun JSONObject.optStringArray(name: String): List<VehicleEventDto> {
    val array: JSONArray = optJSONArray(name) ?: return emptyList()
    return buildList {
        for (index in 0 until array.length()) {
            val event = array.optJSONObject(index)
            if (event != null) add(
                VehicleEventDto(
                    code = event.optNullableString("code"),
                    severity = event.optNullableString("severity"),
                    message = event.optNullableString("message")
                )
            )
        }
    }
}
