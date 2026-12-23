package com.jarvis.car.voice

import android.content.Context
import com.jarvis.car.domain.model.Telemetry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.random.Random

/** Selects concise, fresh telemetry observations and schedules them without UI timing logic. */
class ProactiveCommentaryEngine(
    private val telemetry: StateFlow<Telemetry>,
    private val connectionStatus: StateFlow<String>,
    private val voice: JarvisVoiceService,
    context: Context
) {
    private val preferences = context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _settings = MutableStateFlow(
        CommentarySettings(
            enabled = preferences.getBoolean(KEY_ENABLED, true),
            minIntervalSeconds = preferences.getInt(KEY_MIN_INTERVAL, DEFAULT_MIN_INTERVAL_SECONDS),
            maxIntervalSeconds = preferences.getInt(KEY_MAX_INTERVAL, DEFAULT_MAX_INTERVAL_SECONDS)
        )
    )
    val settings: StateFlow<CommentarySettings> = _settings.asStateFlow()
    private val _enabled = MutableStateFlow(_settings.value.enabled)
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    private var loop: Job? = null
    private val recentlySpoken = ArrayDeque<String>()
    private val lastSpokenValues = mutableMapOf<String, Double>()
    private var lastStabilityAnnouncement = 0L

    fun start() {
        if (loop?.isActive == true) return
        loop = scope.launch { commentaryLoop() }
    }

    fun stop() {
        loop?.cancel()
        loop = null
    }

    fun setEnabled(value: Boolean) {
        _enabled.value = value
        _settings.value = _settings.value.copy(enabled = value)
        preferences.edit().putBoolean(KEY_ENABLED, value).apply()
    }

    fun setAnnouncementFrequency(minIntervalSeconds: Int, maxIntervalSeconds: Int) {
        val safeMin = minIntervalSeconds.coerceIn(DEFAULT_MIN_INTERVAL_SECONDS, DEFAULT_MAX_INTERVAL_SECONDS)
        val safeMax = maxIntervalSeconds.coerceIn(safeMin, DEFAULT_MAX_INTERVAL_SECONDS)
        val updated = _settings.value.copy(
            minIntervalSeconds = safeMin,
            maxIntervalSeconds = safeMax
        )
        _settings.value = updated
        preferences.edit()
            .putInt(KEY_MIN_INTERVAL, updated.minIntervalSeconds)
            .putInt(KEY_MAX_INTERVAL, updated.maxIntervalSeconds)
            .apply()
    }

    fun close() {
        stop()
        scope.cancel()
    }

    private suspend fun commentaryLoop() {
        while (scope.isActive) {
            val settings = _settings.value
            delay(Random.nextLong(settings.minIntervalSeconds * 1_000L, settings.maxIntervalSeconds * 1_000L + 1))
            if (!_enabled.value || !voice.ready.value) continue

            val current = telemetry.value
            if (!isFreshlyConnected(current)) continue

            val observation = chooseObservation(current) ?: continue
            if (voice.speak(observation.text)) {
                rememberObservation(observation)
            }
        }
    }

    private fun isFreshlyConnected(value: Telemetry): Boolean {
        if (!connectionStatus.value.startsWith("Connected")) return false
        if (value.isStale || value.lastUpdatedMillis == null) return false
        val age = System.currentTimeMillis() - value.lastUpdatedMillis
        return age in 0..MAX_FRESHNESS_MS
    }

    private fun chooseObservation(value: Telemetry): Observation? {
        val candidates = buildList {
            value.rpm?.toDouble()?.let { add(Observation("rpm", it, "Sir, the engine is currently running at ${it.toInt()} RPM.", 150.0)) }
            value.speedKph?.toDouble()?.let { add(Observation("speed", it, "Sir, vehicle speed is currently ${it.toInt()} kilometres per hour.", 5.0)) }
            value.coolantC?.toDouble()?.let { add(Observation("coolant", it, "Sir, coolant temperature is currently ${it.toInt()} degrees Celsius.", 2.0)) }
            value.throttlePercent?.let { add(Observation("throttle", it, "Sir, throttle position is at ${format(it)} percent.", 5.0)) }
            value.engineLoadPercent?.let { add(Observation("load", it, "Sir, engine load is currently around ${format(it)} percent.", 5.0)) }
            value.intakeAirC?.toDouble()?.let { add(Observation("intake", it, "Sir, intake air temperature is ${it.toInt()} degrees Celsius.", 2.0)) }
            value.adapterVoltage?.let { add(Observation("voltage", it, "Sir, adapter voltage is ${format(it)} volts.", .3)) }
        }.filter { observation ->
            val previous = lastSpokenValues[observation.metric]
            val changedEnough = previous == null || abs(previous - observation.value) >= observation.threshold
            changedEnough && observation.metric !in recentlySpoken
        }

        if (candidates.isNotEmpty()) return candidates.random()

        val now = System.currentTimeMillis()
        val stableDataAvailable = value.rpm != null && value.coolantC != null && value.engineLoadPercent != null
        if (stableDataAvailable && now - lastStabilityAnnouncement >= STABILITY_COOLDOWN_MS && "stability" !in recentlySpoken) {
            return Observation("stability", 0.0, "Sir, the available vehicle telemetry remains steady at the moment.", 0.0)
        }
        return null
    }

    private fun rememberObservation(observation: Observation) {
        if (observation.metric == "stability") lastStabilityAnnouncement = System.currentTimeMillis()
        else lastSpokenValues[observation.metric] = observation.value
        recentlySpoken.addLast(observation.metric)
        while (recentlySpoken.size > RECENT_HISTORY_SIZE) recentlySpoken.removeFirst()
    }

    private fun format(value: Double): String = "%.0f".format(java.util.Locale.US, value)

    private data class Observation(val metric: String, val value: Double, val text: String, val threshold: Double)

    private companion object {
        const val PREFERENCES = "jarvis_voice_preferences"
        const val KEY_ENABLED = "proactive_commentary_enabled"
        const val KEY_MIN_INTERVAL = "commentary_min_interval_seconds"
        const val KEY_MAX_INTERVAL = "commentary_max_interval_seconds"
        const val DEFAULT_MIN_INTERVAL_SECONDS = 30
        const val DEFAULT_MAX_INTERVAL_SECONDS = 60
        const val MAX_FRESHNESS_MS = 8_000L
        const val STABILITY_COOLDOWN_MS = 120_000L
        const val RECENT_HISTORY_SIZE = 3
    }
}
