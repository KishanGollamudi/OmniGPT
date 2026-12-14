package com.example.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Manages two-way voice I/O for Arthur AI:
 * - Android SpeechRecognizer with live RMS amplitude & partial transcripts
 * - British English (Locale.UK) TextToSpeech with calm pitch and natural cadence
 */
class ArthurVoiceController(
    context: Context,
    private val onFinalTranscript: (String) -> Unit,
    private val onVoiceError: (String) -> Unit
) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())

    private var speechRecognizer: SpeechRecognizer? = null
    private var textToSpeech: TextToSpeech? = null
    private var isTtsReady = false
    private val pendingSpeechQueue = mutableListOf<String>()
    private val activeUtterances = AtomicInteger(0)

    private val _isListening = MutableStateFlow(false)
    val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _micAmplitude = MutableStateFlow(0f)
    val micAmplitude: StateFlow<Float> = _micAmplitude.asStateFlow()

    private val _partialTranscript = MutableStateFlow("")
    val partialTranscript: StateFlow<String> = _partialTranscript.asStateFlow()

    init {
        initTextToSpeech()
    }

    private fun initTextToSpeech() {
        runOnMain {
            textToSpeech = TextToSpeech(appContext) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    val tts = textToSpeech ?: return@TextToSpeech
                    configureBritishVoice(tts)
                    tts.setPitch(0.95f)
                    tts.setSpeechRate(1.02f)
                    tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {
                            _isSpeaking.value = true
                        }

                        override fun onDone(utteranceId: String?) {
                            if (activeUtterances.decrementAndGet() <= 0) {
                                activeUtterances.set(0)
                                _isSpeaking.value = false
                            }
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            if (activeUtterances.decrementAndGet() <= 0) {
                                activeUtterances.set(0)
                                _isSpeaking.value = false
                            }
                        }

                        override fun onError(utteranceId: String?, errorCode: Int) {
                            if (activeUtterances.decrementAndGet() <= 0) {
                                activeUtterances.set(0)
                                _isSpeaking.value = false
                            }
                        }
                    })
                    isTtsReady = true
                    if (pendingSpeechQueue.isNotEmpty()) {
                        val toSpeak = pendingSpeechQueue.toList()
                        pendingSpeechQueue.clear()
                        toSpeak.forEach { enqueueUtterance(it) }
                    }
                }
            }
        }
    }

    private fun configureBritishVoice(tts: TextToSpeech) {
        val ukResult = tts.setLanguage(Locale.UK)
        if (ukResult == TextToSpeech.LANG_MISSING_DATA || ukResult == TextToSpeech.LANG_NOT_SUPPORTED) {
            tts.setLanguage(Locale.ENGLISH)
            return
        }
        // Prefer an installed high-quality en-GB voice when available
        try {
            val ukVoices = tts.voices
                ?.filter { voice ->
                    voice.locale?.language == "en" &&
                        voice.locale?.country.equals("GB", ignoreCase = true) &&
                        !voice.isNetworkConnectionRequired
                }
                .orEmpty()
            val preferred = ukVoices.maxByOrNull { it.quality }
            if (preferred != null) {
                tts.voice = preferred
            }
        } catch (_: Exception) {
            // Fall back cleanly to default Locale.UK voice
        }
    }

    fun startListening() {
        runOnMain {
            if (!SpeechRecognizer.isRecognitionAvailable(appContext)) {
                onVoiceError("Speech recognition is not available on this device.")
                return@runOnMain
            }

            // Interrupt any ongoing TTS playback before listening
            stopSpeakingInternal()

            val recognizer = ensureSpeechRecognizer()
            _partialTranscript.value = ""
            _micAmplitude.value = 0f
            _isListening.value = true

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                )
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-GB")
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, appContext.packageName)
            }

            try {
                recognizer.startListening(intent)
            } catch (e: Exception) {
                _isListening.value = false
                _micAmplitude.value = 0f
                onVoiceError(e.localizedMessage ?: "Unable to start speech recognition.")
            }
        }
    }

    fun stopListening() {
        runOnMain {
            if (_isListening.value) {
                try {
                    speechRecognizer?.stopListening()
                } catch (_: Exception) {
                    speechRecognizer?.cancel()
                }
                _isListening.value = false
                _micAmplitude.value = 0f
            }
        }
    }

    fun cancelListening() {
        runOnMain {
            try {
                speechRecognizer?.cancel()
            } catch (_: Exception) {
                // Ignore cleanup exceptions
            }
            _isListening.value = false
            _micAmplitude.value = 0f
            _partialTranscript.value = ""
        }
    }

    fun speakSentence(sentence: String) {
        val clean = sentence.trim()
        if (clean.isEmpty()) return
        runOnMain {
            if (!isTtsReady) {
                pendingSpeechQueue.add(clean)
                return@runOnMain
            }
            enqueueUtterance(clean)
        }
    }

    fun stopSpeaking() {
        runOnMain {
            stopSpeakingInternal()
        }
    }

    private fun stopSpeakingInternal() {
        pendingSpeechQueue.clear()
        activeUtterances.set(0)
        try {
            textToSpeech?.stop()
        } catch (_: Exception) {
            // Ignore TTS stop errors
        }
        _isSpeaking.value = false
    }

    private fun enqueueUtterance(text: String) {
        val tts = textToSpeech ?: return
        val id = "arthur_${UUID.randomUUID()}"
        activeUtterances.incrementAndGet()
        _isSpeaking.value = true
        val res = tts.speak(text, TextToSpeech.QUEUE_ADD, null, id)
        if (res == TextToSpeech.ERROR) {
            if (activeUtterances.decrementAndGet() <= 0) {
                activeUtterances.set(0)
                _isSpeaking.value = false
            }
        }
    }

    private fun ensureSpeechRecognizer(): SpeechRecognizer {
        speechRecognizer?.let { return it }
        val created = SpeechRecognizer.createSpeechRecognizer(appContext)
        created.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                _isListening.value = true
            }

            override fun onBeginningOfSpeech() {
                _isListening.value = true
            }

            override fun onRmsChanged(rmsdB: Float) {
                // Normalize typical Android SpeechRecognizer rmsDb range (-2 dB .. 10 dB) to 0..1
                val normalized = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                _micAmplitude.value = normalized
            }

            override fun onBufferReceived(buffer: ByteArray?) = Unit

            override fun onEndOfSpeech() {
                _micAmplitude.value = 0f
            }

            override fun onError(error: Int) {
                _isListening.value = false
                _micAmplitude.value = 0f
                val fallbackPartial = _partialTranscript.value.trim()
                _partialTranscript.value = ""

                when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH,
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                        if (fallbackPartial.isNotEmpty()) {
                            onFinalTranscript(fallbackPartial)
                        }
                    }
                    SpeechRecognizer.ERROR_CLIENT -> Unit
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                        onVoiceError("Microphone permission is required for voice conversations.")
                    }
                    SpeechRecognizer.ERROR_AUDIO -> {
                        onVoiceError("Could not capture microphone audio.")
                    }
                    SpeechRecognizer.ERROR_NETWORK,
                    SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> {
                        onVoiceError("Speech recognition network unavailable.")
                    }
                    else -> {
                        onVoiceError("Voice recognition paused (code $error).")
                    }
                }
            }

            override fun onResults(results: Bundle?) {
                _isListening.value = false
                _micAmplitude.value = 0f
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                val transcript = matches?.firstOrNull()?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?: _partialTranscript.value.trim()
                _partialTranscript.value = ""
                if (transcript.isNotEmpty()) {
                    onFinalTranscript(transcript)
                }
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                val partial = matches?.firstOrNull()?.trim().orEmpty()
                if (partial.isNotEmpty()) {
                    _partialTranscript.value = partial
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        })
        speechRecognizer = created
        return created
    }

    fun release() {
        runOnMain {
            stopSpeakingInternal()
            try {
                speechRecognizer?.destroy()
            } catch (_: Exception) {
                // Ignore destroy exceptions
            }
            speechRecognizer = null
            try {
                textToSpeech?.shutdown()
            } catch (_: Exception) {
                // Ignore TTS shutdown exceptions
            }
            textToSpeech = null
            isTtsReady = false
        }
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }
}
