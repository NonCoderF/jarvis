package com.jarvis.car.ai

import android.util.Log
import com.jarvis.car.domain.model.Telemetry
import com.jarvis.car.voice.JarvisVoiceService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant

enum class JarvisPowerState { OFF, POWERING_UP, ONLINE, POWERING_DOWN }

data class ConversationMessage(
    val id: Long,
    val text: String,
    val timestampMillis: Long,
    val priority: String?
)

data class IntelligenceDiagnostics(
    val connectionStatus: String = "Stopped",
    val lastApiRequest: String? = null,
    val lastApiRequestBody: String? = null,
    val lastSuccessfulResponse: String? = null,
    val nextRequestAtMillis: Long? = null,
    val lastHttpStatus: Int? = null,
    val lastObservation: String? = null,
    val lastSpokenTalkback: String? = null,
    val consecutiveApiFailures: Int = 0,
    val lastError: String? = null
)

/** Single owner of the JARVIS power session, polling loop and AI talkback history. */
class JarvisIntelligenceManager(
    private val telemetry: StateFlow<Telemetry>,
    private val connectionStatus: StateFlow<String>,
    private val commentaryEnabled: StateFlow<Boolean>,
    private val voice: JarvisVoiceService,
    private val client: SupabaseVehicleIntelligenceClient = SupabaseVehicleIntelligenceClient()
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _powerState = MutableStateFlow(JarvisPowerState.OFF)
    val powerState: StateFlow<JarvisPowerState> = _powerState.asStateFlow()
    private val _conversation = MutableStateFlow<List<ConversationMessage>>(emptyList())
    val conversation: StateFlow<List<ConversationMessage>> = _conversation.asStateFlow()
    private val _diagnostics = MutableStateFlow(IntelligenceDiagnostics())
    val diagnostics: StateFlow<IntelligenceDiagnostics> = _diagnostics.asStateFlow()
    private var activationJob: Job? = null
    private var pollingJob: Job? = null
    private var fixtureJob: Job? = null
    private val requestMutex = Mutex()
    private var requestGeneration = 0L
    private var lastTalkback: String? = null
    private var lastTalkbackAtMillis = 0L
    private var nextMessageId = 0L

    fun powerUp() {
        if (_powerState.value != JarvisPowerState.OFF) return
        _powerState.value = JarvisPowerState.POWERING_UP
        activationJob = scope.launch {
            delay(1_450L)
            if (!currentCoroutineContext().isActive || _powerState.value != JarvisPowerState.POWERING_UP) return@launch
            _powerState.value = JarvisPowerState.ONLINE
            var waitedForVoice = 0
            while (!voice.ready.value && waitedForVoice < 3_000 && currentCoroutineContext().isActive) {
                delay(100L)
                waitedForVoice += 100
            }
            voice.speak("Good evening, Sir. JARVIS is online.", flush = false)
            startPolling()
        }
    }

    fun powerDown() {
        if (_powerState.value == JarvisPowerState.OFF || _powerState.value == JarvisPowerState.POWERING_DOWN) return
        _powerState.value = JarvisPowerState.POWERING_DOWN
        requestGeneration++
        activationJob?.cancel()
        pollingJob?.cancel()
        activationJob = null
        pollingJob = null
        _diagnostics.value = _diagnostics.value.copy(connectionStatus = "Stopped", nextRequestAtMillis = null)
        voice.speak("Standing by, Sir.")
        scope.launch {
            delay(650L)
            if (_powerState.value == JarvisPowerState.POWERING_DOWN) _powerState.value = JarvisPowerState.OFF
        }
    }

    fun togglePower() {
        when (_powerState.value) {
            JarvisPowerState.OFF -> powerUp()
            JarvisPowerState.ONLINE -> powerDown()
            JarvisPowerState.POWERING_UP, JarvisPowerState.POWERING_DOWN -> Unit
        }
    }

    /** Debug-only backend test using app/src/debug/assets/obd_api_test_payload.json. */
    fun runFixtureRequest() {
        if (fixtureJob?.isActive == true) return
        fixtureJob = scope.launch {
            val request = VehicleIntelligenceRequest(
                deviceId = DEVICE_ID,
                vehicle = VEHICLE_NAME,
                timestamp = FIXTURE_TIMESTAMP,
                telemetry = Telemetry(
                    rpm = 1850,
                    speedKph = 350,
                    coolantC = 45,
                    throttlePercent = 18.4,
                    engineLoadPercent = 89.8,
                    intakeAirC = 34,
                    adapterVoltage = 13.8,
                    lastUpdatedMillis = System.currentTimeMillis(),
                    isStale = false
                )
            )
            requestMutex.withLock { performRequest(request, generation = null) }
        }
    }

    private fun startPolling() {
        if (pollingJob?.isActive == true || _powerState.value != JarvisPowerState.ONLINE) return
        val generation = ++requestGeneration
        pollingJob = scope.launch { pollingLoop(generation) }
    }

    private suspend fun pollingLoop(generation: Long) {
        var connectionPromptGiven = false
        var diagnosisAnnouncementGiven = false
        while (currentCoroutineContext().isActive && generation == requestGeneration && _powerState.value == JarvisPowerState.ONLINE) {
            if (!connectionStatus.value.startsWith("Connected")) {
                if (!connectionPromptGiven) {
                    speakSessionLine("Please connect to your car, Sir, so I can provide a diagnostic.")
                    connectionPromptGiven = true
                }
                _diagnostics.value = _diagnostics.value.copy(connectionStatus = "Waiting for vehicle", nextRequestAtMillis = null)
                delay(CONNECTION_CHECK_INTERVAL_MS)
                continue
            }
            if (!isFresh(telemetry.value)) {
                _diagnostics.value = _diagnostics.value.copy(connectionStatus = "Waiting for fresh telemetry", nextRequestAtMillis = null)
                delay(CONNECTION_CHECK_INTERVAL_MS)
                continue
            }
            connectionPromptGiven = false
            if (!diagnosisAnnouncementGiven) {
                speakSessionLine("I am diagnosing your vehicle now, Sir.")
                diagnosisAnnouncementGiven = true
            }
            val nextRequest = System.currentTimeMillis() + REQUEST_INTERVAL_MS
            runCycle(generation)
            if (!currentCoroutineContext().isActive || generation != requestGeneration || _powerState.value != JarvisPowerState.ONLINE) break
            _diagnostics.value = _diagnostics.value.copy(connectionStatus = "Scheduled", nextRequestAtMillis = nextRequest)
            delay(REQUEST_INTERVAL_MS)
        }
    }

    private fun speakSessionLine(text: String) {
        if (commentaryEnabled.value) voice.speak(text)
    }

    private suspend fun runCycle(generation: Long) {
        val current = telemetry.value
        if (!connectionStatus.value.startsWith("Connected")) {
            recordSkip("Vehicle connection unavailable")
            return
        }
        if (!isFresh(current)) {
            recordSkip("Fresh telemetry unavailable")
            return
        }
        val request = VehicleIntelligenceRequest(DEVICE_ID, VEHICLE_NAME, Instant.now().toString(), current)
        requestMutex.withLock { performRequest(request, generation) }
    }

    private suspend fun performRequest(request: VehicleIntelligenceRequest, generation: Long?) {
        _diagnostics.value = _diagnostics.value.copy(
            lastApiRequest = request.timestamp,
            lastApiRequestBody = client.requestBody(request),
            connectionStatus = "Requesting"
        )
        Log.d(TAG, "Requesting vehicle intelligence at ${request.timestamp}")
        try {
            val response = client.analyze(request)
            if (generation != null && (generation != requestGeneration || _powerState.value != JarvisPowerState.ONLINE)) return
            _diagnostics.value = _diagnostics.value.copy(
                connectionStatus = if (generation == null) "Test complete" else "Connected",
                lastSuccessfulResponse = response.rawJson,
                lastHttpStatus = response.httpStatus,
                lastObservation = response.analysis?.observation,
                consecutiveApiFailures = 0,
                lastError = null
            )
            val speech = response.speech
            val text = speech?.text?.trim()
            if (speech?.shouldSpeak == true && !text.isNullOrBlank()) {
                addConversation(text, response.analysis?.priority)
                if (commentaryEnabled.value && shouldSpeak(text) && voice.speak(text)) {
                    lastTalkback = text
                    lastTalkbackAtMillis = System.currentTimeMillis()
                    _diagnostics.value = _diagnostics.value.copy(lastSpokenTalkback = text)
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            if (generation != null && (generation != requestGeneration || _powerState.value != JarvisPowerState.ONLINE)) return
            val failures = _diagnostics.value.consecutiveApiFailures + 1
            _diagnostics.value = _diagnostics.value.copy(
                connectionStatus = "Error",
                lastHttpStatus = (error as? SupabaseHttpException)?.httpStatus,
                consecutiveApiFailures = failures,
                lastError = error.message ?: error::class.java.simpleName
            )
            Log.w(TAG, "Vehicle intelligence cycle failed: ${error.message}")
        }
    }

    private fun addConversation(text: String, priority: String?) {
        nextMessageId++
        _conversation.value = (_conversation.value + ConversationMessage(nextMessageId, text, System.currentTimeMillis(), priority)).takeLast(MAX_HISTORY)
    }

    private fun isFresh(value: Telemetry): Boolean {
        // The ViewModel discards stale repository emissions and retains the last
        // confirmed real-time snapshot. Reuse that snapshot between API cycles.
        return !value.isStale && value.lastUpdatedMillis != null
    }

    private fun shouldSpeak(text: String): Boolean {
        val now = System.currentTimeMillis()
        return text != lastTalkback || now - lastTalkbackAtMillis >= DUPLICATE_TALKBACK_COOLDOWN_MS
    }

    private fun recordSkip(reason: String) {
        _diagnostics.value = _diagnostics.value.copy(connectionStatus = "Paused", lastError = reason)
    }

    fun close() {
        requestGeneration++
        activationJob?.cancel()
        pollingJob?.cancel()
        fixtureJob?.cancel()
        scope.cancel()
    }

    private companion object {
        const val DEVICE_ID = "jarvis-car-01"
        const val VEHICLE_NAME = "Hyundai Eon"
        const val REQUEST_INTERVAL_MS = 15_000L
        const val CONNECTION_CHECK_INTERVAL_MS = 1_000L
        const val DUPLICATE_TALKBACK_COOLDOWN_MS = 300_000L
        const val MAX_HISTORY = 8
        const val TAG = "JarvisIntelligence"
        const val FIXTURE_TIMESTAMP = "2026-12-23T17:22:00Z"
    }
}
