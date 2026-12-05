package com.example.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.util.Log
import com.example.data.PreferredLanguage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.UUID

private const val TAG = "HanaVoiceManager"

data class VoiceUiState(
    val isTtsReady: Boolean = false,
    val isSpeaking: Boolean = false,
    val isListening: Boolean = false,
    val micLevel: Float = 0f,
    val partialTranscript: String = "",
    val activeVoiceName: String = "Initializing...",
    val voiceError: String? = null
)

class HanaVoiceManager(private val context: Context) {

    private val _state = MutableStateFlow(VoiceUiState())
    val state: StateFlow<VoiceUiState> = _state.asStateFlow()

    private var tts: TextToSpeech? = null
    private var speechRecognizer: SpeechRecognizer? = null
    private var currentSpeed: Float = 1.0f
    private var currentVolume: Float = 0.95f
    private var currentLang: PreferredLanguage = PreferredLanguage.BILINGUAL

    private var onFinalTranscriptCallback: ((String) -> Unit)? = null
    private var onSpeechFinishedCallback: (() -> Unit)? = null

    init {
        initTts()
    }

    private fun initTts() {
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                configureBestFemaleVoice(currentLang)
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        _state.value = _state.value.copy(isSpeaking = true, voiceError = null)
                    }

                    override fun onDone(utteranceId: String?) {
                        _state.value = _state.value.copy(isSpeaking = false)
                        onSpeechFinishedCallback?.invoke()
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        _state.value = _state.value.copy(isSpeaking = false)
                    }

                    override fun onError(utteranceId: String?, errorCode: Int) {
                        Log.w(TAG, "TTS utterance error: $errorCode")
                        _state.value = _state.value.copy(isSpeaking = false)
                    }
                })
                _state.value = _state.value.copy(isTtsReady = true)
            } else {
                Log.e(TAG, "TextToSpeech init failed with status=$status")
                _state.value = _state.value.copy(
                    isTtsReady = false,
                    voiceError = "Text-to-speech engine unavailable on this device."
                )
            }
        }
    }

    fun updateSettings(
        language: PreferredLanguage,
        speed: Float,
        volume: Float
    ) {
        currentLang = language
        currentSpeed = speed.coerceIn(0.5f, 2.0f)
        currentVolume = volume.coerceIn(0f, 1f)
        if (_state.value.isTtsReady) {
            configureBestFemaleVoice(language)
        }
    }

    private fun configureBestFemaleVoice(language: PreferredLanguage, textHint: String? = null) {
        val engine = tts ?: return
        val useIndonesian = when (language) {
            PreferredLanguage.INDONESIAN -> true
            PreferredLanguage.ENGLISH -> false
            PreferredLanguage.BILINGUAL -> detectLikelyIndonesian(textHint.orEmpty())
        }
        val targetLocale = if (useIndonesian) Locale("id", "ID") else Locale.US
        engine.language = targetLocale

        // Warm natural pitch for a mature adult female voice (slightly smooth, never squeaky)
        engine.setPitch(0.98f)
        engine.setSpeechRate((currentSpeed * 0.96f).coerceIn(0.5f, 2.0f))

        val availableVoices = runCatching { engine.voices }.getOrNull().orEmpty()
        val matchingVoices = availableVoices.filter { voice ->
            voice.locale.language.equals(targetLocale.language, ignoreCase = true)
        }

        val preferredFemale = matchingVoices
            .sortedWith(
                compareByDescending<Voice> { v ->
                    val name = v.name.lowercase()
                    var score = 0
                    if ("female" in name || "idc" in name || "idd" in name || "sfg" in name || "tpf" in name || "woman" in name) {
                        score += 50
                    }
                    if ("male" in name && "female" !in name) score -= 40
                    if (v.quality >= Voice.QUALITY_HIGH) score += 20
                    if (!v.isNetworkConnectionRequired) score += 5
                    score
                }.thenByDescending { it.quality }
            )
            .firstOrNull()

        if (preferredFemale != null) {
            engine.voice = preferredFemale
            _state.value = _state.value.copy(
                activeVoiceName = "${targetLocale.displayLanguage} (${preferredFemale.name.takeLast(12)})"
            )
        } else {
            _state.value = _state.value.copy(
                activeVoiceName = "${targetLocale.displayLanguage} Default"
            )
        }
    }

    private fun detectLikelyIndonesian(text: String): Boolean {
        if (text.isBlank()) return true
        val lower = " ${text.lowercase()} "
        val indoMarkers = listOf(
            " aku ", " kamu ", " yang ", " dan ", " nggak ", " gak ", " tidak ",
            " ya ", " sih ", " deh ", " dong ", " lagi ", " udah ", " sudah ",
            " mau ", " bisa ", " sama ", " buat ", " kalau ", " kalo ", " banget ",
            " sayang ", " malam ", " pagi ", " cerita ", " apa ", " kenapa ", " kok "
        )
        val hits = indoMarkers.count { it in lower }
        return hits >= 1
    }

    fun speak(
        rawText: String,
        onFinished: (() -> Unit)? = null
    ) {
        val engine = tts ?: return
        if (!_state.value.isTtsReady) {
            onFinished?.invoke()
            return
        }
        val cleanText = sanitizeForSpeech(rawText)
        if (cleanText.isBlank()) {
            onFinished?.invoke()
            return
        }

        onSpeechFinishedCallback = onFinished
        configureBestFemaleVoice(currentLang, cleanText)

        val params = Bundle().apply {
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, currentVolume)
        }
        engine.speak(cleanText, TextToSpeech.QUEUE_FLUSH, params, UUID.randomUUID().toString())
    }

    fun stopSpeaking() {
        onSpeechFinishedCallback = null
        tts?.stop()
        _state.value = _state.value.copy(isSpeaking = false)
    }

    fun startListening(
        language: PreferredLanguage = currentLang,
        onResult: (String) -> Unit
    ) {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            _state.value = _state.value.copy(
                voiceError = "Speech recognition service is not available on this device."
            )
            return
        }
        // Interrupt HANA immediately when user speaks
        stopSpeaking()
        onFinalTranscriptCallback = onResult

        speechRecognizer?.destroy()
        val recognizer = SpeechRecognizer.createSpeechRecognizer(context)
        speechRecognizer = recognizer

        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                _state.value = _state.value.copy(
                    isListening = true,
                    partialTranscript = "",
                    voiceError = null
                )
            }

            override fun onBeginningOfSpeech() {}

            override fun onRmsChanged(rmsdB: Float) {
                val normalized = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                _state.value = _state.value.copy(micLevel = normalized)
            }

            override fun onBufferReceived(buffer: ByteArray?) {}

            override fun onEndOfSpeech() {
                _state.value = _state.value.copy(micLevel = 0f)
            }

            override fun onError(error: Int) {
                val msg = when (error) {
                    SpeechRecognizer.ERROR_AUDIO -> "Audio recording error."
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission is required."
                    SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                        "Network unavailable for speech recognition."
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> null
                    else -> "Speech recognition error ($error)."
                }
                _state.value = _state.value.copy(
                    isListening = false,
                    micLevel = 0f,
                    voiceError = msg
                )
            }

            override fun onResults(results: Bundle?) {
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                val finalText = matches?.firstOrNull().orEmpty().trim()
                _state.value = _state.value.copy(
                    isListening = false,
                    micLevel = 0f,
                    partialTranscript = ""
                )
                if (finalText.isNotEmpty()) {
                    onFinalTranscriptCallback?.invoke(finalText)
                }
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val partial = partialResults
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    .orEmpty()
                _state.value = _state.value.copy(partialTranscript = partial)
            }

            override fun onEvent(eventType: Int, params: Bundle?) {}
        })

        val localeTag = when (language) {
            PreferredLanguage.INDONESIAN -> "id-ID"
            PreferredLanguage.ENGLISH -> "en-US"
            PreferredLanguage.BILINGUAL -> "id-ID"
        }

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, localeTag)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, localeTag)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        recognizer.startListening(intent)
    }

    fun stopListening() {
        speechRecognizer?.stopListening()
        _state.value = _state.value.copy(isListening = false, micLevel = 0f)
    }

    fun clearError() {
        _state.value = _state.value.copy(voiceError = null)
    }

    fun release() {
        stopSpeaking()
        tts?.shutdown()
        tts = null
        speechRecognizer?.destroy()
        speechRecognizer = null
    }

    private fun sanitizeForSpeech(text: String): String {
        return text
            .replace(Regex("```[\\s\\S]*?```"), " (code block omitted) ")
            .replace(Regex("`([^`]*)`"), "$1")
            .replace(Regex("[*_~#>]"), "")
            .replace(Regex("\\[([^\\]]+)\\]\\([^)]+\\)"), "$1")
            .replace(Regex("\\s+"), " ")
            .trim()
    }
}
