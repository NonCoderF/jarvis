package com.jarvis.car.voice

import android.content.Context
import android.media.AudioAttributes
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import kotlin.math.sqrt

/** Owns the single TextToSpeech instance used by J.A.R.V.I.S. */
class JarvisVoiceService(context: Context) : TextToSpeech.OnInitListener {
    private val appContext = context.applicationContext
    private val _ready = MutableStateFlow(false)
    val ready: StateFlow<Boolean> = _ready.asStateFlow()
    private val _voiceLabel = MutableStateFlow("Voice engine starting")
    val voiceLabel: StateFlow<String> = _voiceLabel.asStateFlow()
    private val _speaking = MutableStateFlow(false)
    val speaking: StateFlow<Boolean> = _speaking.asStateFlow()
    private val _speechAmplitude = MutableStateFlow(0f)
    val speechAmplitude: StateFlow<Float> = _speechAmplitude.asStateFlow()
    private val _audioAmplitudeAvailable = MutableStateFlow(false)
    val audioAmplitudeAvailable: StateFlow<Boolean> = _audioAmplitudeAvailable.asStateFlow()

    private var tts: TextToSpeech? = TextToSpeech(appContext, this)

    override fun onInit(status: Int) {
        val engine = tts ?: return
        if (status != TextToSpeech.SUCCESS) {
            _voiceLabel.value = "Voice engine unavailable"
            return
        }

        engine.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
        )
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                _speaking.value = true
                _speechAmplitude.value = FALLBACK_SPEECH_AMPLITUDE
                _audioAmplitudeAvailable.value = false
            }

            override fun onAudioAvailable(utteranceId: String?, audio: ByteArray?) {
                if (audio == null || audio.isEmpty()) return
                _audioAmplitudeAvailable.value = true
                _speechAmplitude.value = calculateNormalizedRms(audio)
            }

            override fun onDone(utteranceId: String?) {
                _speaking.value = false
                _speechAmplitude.value = 0f
                _audioAmplitudeAvailable.value = false
            }

            override fun onError(utteranceId: String?) {
                _speaking.value = false
                _speechAmplitude.value = 0f
                _audioAmplitudeAvailable.value = false
            }
        })

        val selected = chooseVoice(engine.voices.orEmpty())
        if (selected != null) {
            engine.voice = selected
            _voiceLabel.value = formatVoiceLabel(selected)
        } else {
            _voiceLabel.value = "Default installed voice"
        }
        _ready.value = true
    }

    fun speak(text: String, flush: Boolean = false): Boolean {
        val engine = tts ?: return false
        if (!_ready.value || text.isBlank()) return false
        return runCatching {
            // Normal announcements are queued behind current speech; test announcements
            // explicitly use flush=true so the user can hear them immediately.
            val queueMode = if (flush) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            engine.speak(text, queueMode, null, "jarvis-${System.nanoTime()}") == TextToSpeech.SUCCESS
        }.getOrDefault(false)
    }

    fun testVoice() {
        speak("Voice link test. JARVIS is ready, Sir.", flush = true)
    }

    fun close() {
        _ready.value = false
        _speaking.value = false
        _speechAmplitude.value = 0f
        tts?.stop()
        tts?.shutdown()
        tts = null
    }

    private fun chooseVoice(voices: Set<Voice>): Voice? {
        val english = voices.filter { it.locale.language == Locale.ENGLISH.language }
        val candidates = if (english.isNotEmpty()) english else voices.toList()
        return candidates.maxByOrNull { voice ->
            val name = voice.name.lowercase(Locale.ROOT)
            val features = voice.features.orEmpty().joinToString(" ").lowercase(Locale.ROOT)
            var score = 0
            if (voice.locale.country.equals("IN", ignoreCase = true)) score += 100
            if (name.contains("en-in")) score += 35
            if (name.contains("male") || name.contains("man")) score += 60
            if (features.contains("gender=male") || features.contains("gender:male")) score += 80
            if (voice.locale.country.equals("US", ignoreCase = true)) score += 10
            score
        }
    }

    private fun formatVoiceLabel(voice: Voice): String {
        val language = voice.locale.toLanguageTag().replace('-', '_')
        return "$language / ${voice.name}"
    }

    private fun calculateNormalizedRms(audio: ByteArray): Float {
        if (audio.size < 2) return FALLBACK_SPEECH_AMPLITUDE
        var sumSquares = 0.0
        var samples = 0
        var index = 0
        while (index + 1 < audio.size) {
            val unsignedSample = (audio[index].toInt() and 0xFF) or ((audio[index + 1].toInt() and 0xFF) shl 8)
            val sample = if (unsignedSample > Short.MAX_VALUE) unsignedSample - (1 shl 16) else unsignedSample
            sumSquares += sample.toDouble() * sample.toDouble()
            samples++
            index += 2
        }
        if (samples == 0) return FALLBACK_SPEECH_AMPLITUDE
        val rms = sqrt(sumSquares / samples) / Short.MAX_VALUE
        return (rms * RMS_VISUAL_GAIN).toFloat().coerceIn(0f, 1f)
    }

    private companion object {
        const val FALLBACK_SPEECH_AMPLITUDE = .32f
        const val RMS_VISUAL_GAIN = 2.4
    }
}
