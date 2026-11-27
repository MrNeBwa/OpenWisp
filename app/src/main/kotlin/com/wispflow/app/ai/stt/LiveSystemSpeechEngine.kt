package com.wispflow.app.ai.stt

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

/**
 * Gboard-style continuous system SpeechRecognizer wrapper:
 * - Online streaming enabled (EXTRA_PREFER_OFFLINE = false)
 * - Proper BCP-47 locale tag mapping (en-US, de-DE, ru-RU, pl-PL, or device default for "auto")
 * - Multi-pause continuity across brief OS silence timeouts (committedSegments + livePartial)
 */
class LiveSystemSpeechEngine(private val context: Context) {
    companion object {
        private const val RESTART_DELAY_MS = 60L
        private const val FINISH_TIMEOUT_MS = 1800L
        private const val MAX_CONSECUTIVE_EMPTY_TIMEOUTS = 12

        fun mapLanguageTag(
            lang: String,
            defaultTag: String = Locale.getDefault().toLanguageTag().ifBlank { "en-US" }
        ): String {
            val trimmed = lang.trim()
            if (trimmed.isEmpty() || trimmed.equals("auto", ignoreCase = true)) {
                return defaultTag
            }
            val normalized = trimmed.replace('_', '-')
            if (normalized.contains('-')) {
                val parts = normalized.split('-', limit = 2)
                return "${parts[0].lowercase(Locale.ROOT)}-${parts[1].uppercase(Locale.ROOT)}"
            }
            return when (normalized.lowercase(Locale.ROOT)) {
                "en" -> "en-US"
                "de" -> "de-DE"
                "ru" -> "ru-RU"
                "pl" -> "pl-PL"
                "es" -> "es-ES"
                "fr" -> "fr-FR"
                "it" -> "it-IT"
                "pt" -> "pt-PT"
                "nl" -> "nl-NL"
                "uk" -> "uk-UA"
                else -> defaultTag
            }
        }

        fun stitchTranscript(committedSegments: List<String>, livePartial: String): String {
            val parts = buildList {
                for (segment in committedSegments) {
                    val trimmed = segment.trim()
                    if (trimmed.isNotEmpty()) add(trimmed)
                }
                val partialTrimmed = livePartial.trim()
                if (partialTrimmed.isNotEmpty()) add(partialTrimmed)
            }
            return parts.joinToString(" ")
        }
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var isSessionActive = false
    private var finishRequested = false
    private var activeLanguageTag = "en-US"
    private var consecutiveEmptyTimeouts = 0

    private val committedSegments = mutableListOf<String>()
    private var livePartial = ""

    private var onPartialCallback: ((String) -> Unit)? = null
    private var onFinishedCallback: ((String?, String?) -> Unit)? = null
    private var restartRunnable: Runnable? = null
    private var finishTimeoutRunnable: Runnable? = null
    private var sessionStartMs = 0L

    private val _amplitude = MutableStateFlow(0f)
    val amplitude: StateFlow<Float> = _amplitude.asStateFlow()

    private val _elapsedMs = MutableStateFlow(0L)
    val elapsedMs: StateFlow<Long> = _elapsedMs.asStateFlow()

    fun isAvailable(): Boolean = SpeechRecognizer.isRecognitionAvailable(context)

    fun start(
        language: String,
        onPartial: (String) -> Unit,
        onFinished: (text: String?, error: String?) -> Unit
    ) {
        mainHandler.post {
            stopInternal(clearCallbacks = true)
            if (!SpeechRecognizer.isRecognitionAvailable(context)) {
                onFinished(null, "System speech recognition is unavailable on this device")
                return@post
            }

            activeLanguageTag = mapLanguageTag(language)
            committedSegments.clear()
            livePartial = ""
            consecutiveEmptyTimeouts = 0
            finishRequested = false
            isSessionActive = true
            sessionStartMs = System.currentTimeMillis()
            _elapsedMs.value = 0L
            onPartialCallback = onPartial
            onFinishedCallback = onFinished

            startListeningCycle()
        }
    }

    fun stopAndFinish() {
        mainHandler.post {
            if (!isSessionActive) return@post
            finishRequested = true
            cancelPendingRestart()

            val activeRecognizer = recognizer
            if (activeRecognizer == null) {
                deliverFinalResult(errorIfEmpty = "No speech detected")
                return@post
            }

            scheduleFinishTimeout()
            try {
                activeRecognizer.stopListening()
            } catch (_: Exception) {
                deliverFinalResult(errorIfEmpty = "No speech detected")
            }
        }
    }

    fun updateLanguage(language: String) {
        mainHandler.post {
            if (!isSessionActive || finishRequested) return@post
            val nextTag = mapLanguageTag(language)
            if (nextTag == activeLanguageTag) return@post
            activeLanguageTag = nextTag
            if (livePartial.isNotBlank()) {
                committedSegments.add(livePartial.trim())
                livePartial = ""
                onPartialCallback?.invoke(stitchTranscript(committedSegments, ""))
            }
            consecutiveEmptyTimeouts = 0
            cancelPendingRestart()
            val oldRecognizer = recognizer
            recognizer = null
            try {
                oldRecognizer?.cancel()
            } catch (_: Exception) {
            }
            try {
                oldRecognizer?.destroy()
            } catch (_: Exception) {
            }
            scheduleNextCycle(RESTART_DELAY_MS)
        }
    }

    fun cancel() {
        mainHandler.post {
            stopInternal(clearCallbacks = true)
        }
    }

    private fun startListeningCycle() {
        if (!isSessionActive || finishRequested) return
        destroyRecognizer()

        val sr = try {
            SpeechRecognizer.createSpeechRecognizer(context)
        } catch (e: Exception) {
            deliverFinalResult(errorIfEmpty = e.message ?: "Failed to create speech recognizer")
            return
        }
        recognizer = sr

        sr.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}

            override fun onBeginningOfSpeech() {
                if (recognizer !== sr) return
                consecutiveEmptyTimeouts = 0
            }

            override fun onRmsChanged(rmsdB: Float) {
                if (!isSessionActive || recognizer !== sr) return
                val norm = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                _amplitude.value = norm
                if (sessionStartMs > 0L) {
                    _elapsedMs.value = System.currentTimeMillis() - sessionStartMs
                }
            }

            override fun onBufferReceived(buffer: ByteArray?) {}

            override fun onEndOfSpeech() {
                if (recognizer !== sr) return
                _amplitude.value = 0f
            }

            override fun onPartialResults(partialResults: Bundle?) {
                if (!isSessionActive || recognizer !== sr) return
                val text = partialResults
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    ?.trim()
                    .orEmpty()
                if (text.isNotEmpty()) {
                    consecutiveEmptyTimeouts = 0
                    livePartial = text
                    onPartialCallback?.invoke(stitchTranscript(committedSegments, livePartial))
                }
            }

            override fun onResults(results: Bundle?) {
                if (!isSessionActive || recognizer !== sr) return
                _amplitude.value = 0f
                val best = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    ?.trim()
                    .orEmpty()
                    .ifEmpty { livePartial.trim() }
                livePartial = ""
                if (best.isNotEmpty()) {
                    consecutiveEmptyTimeouts = 0
                    committedSegments.add(best)
                    onPartialCallback?.invoke(stitchTranscript(committedSegments, ""))
                }
                destroyRecognizer()

                if (finishRequested) {
                    deliverFinalResult(errorIfEmpty = "No speech detected")
                } else {
                    scheduleNextCycle(RESTART_DELAY_MS)
                }
            }

            override fun onError(error: Int) {
                if (!isSessionActive || recognizer !== sr) return
                _amplitude.value = 0f
                if (livePartial.isNotBlank()) {
                    committedSegments.add(livePartial.trim())
                    livePartial = ""
                    onPartialCallback?.invoke(stitchTranscript(committedSegments, ""))
                }
                destroyRecognizer()

                if (finishRequested) {
                    deliverFinalResult(errorIfEmpty = errorToMessage(error))
                    return
                }

                val isPauseTimeout = error == SpeechRecognizer.ERROR_NO_MATCH ||
                    error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                if (isPauseTimeout && consecutiveEmptyTimeouts < MAX_CONSECUTIVE_EMPTY_TIMEOUTS) {
                    consecutiveEmptyTimeouts++
                    scheduleNextCycle(RESTART_DELAY_MS)
                    return
                }
                if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY && consecutiveEmptyTimeouts < 3) {
                    consecutiveEmptyTimeouts++
                    scheduleNextCycle(200L)
                    return
                }

                deliverFinalResult(errorIfEmpty = errorToMessage(error))
            }

            override fun onEvent(eventType: Int, params: Bundle?) {}
        })

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, false)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, activeLanguageTag)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2000L)
        }
        try {
            sr.startListening(intent)
        } catch (e: Exception) {
            destroyRecognizer()
            deliverFinalResult(errorIfEmpty = e.message ?: "Speech recognizer failed to start")
        }
    }

    private fun scheduleNextCycle(delayMs: Long) {
        cancelPendingRestart()
        val runnable = Runnable {
            restartRunnable = null
            startListeningCycle()
        }
        restartRunnable = runnable
        mainHandler.postDelayed(runnable, delayMs)
    }

    private fun scheduleFinishTimeout() {
        cancelFinishTimeout()
        val runnable = Runnable {
            finishTimeoutRunnable = null
            if (isSessionActive && finishRequested) {
                deliverFinalResult(errorIfEmpty = "No speech detected")
            }
        }
        finishTimeoutRunnable = runnable
        mainHandler.postDelayed(runnable, FINISH_TIMEOUT_MS)
    }

    private fun deliverFinalResult(errorIfEmpty: String) {
        cancelPendingRestart()
        cancelFinishTimeout()
        val finalText = stitchTranscript(committedSegments, livePartial)
        val cb = onFinishedCallback
        isSessionActive = false
        finishRequested = false
        livePartial = ""
        committedSegments.clear()
        onPartialCallback = null
        onFinishedCallback = null
        _amplitude.value = 0f
        _elapsedMs.value = 0L
        destroyRecognizer()

        if (finalText.isNotBlank()) {
            cb?.invoke(finalText, null)
        } else {
            cb?.invoke(null, errorIfEmpty)
        }
    }

    private fun stopInternal(clearCallbacks: Boolean) {
        cancelPendingRestart()
        cancelFinishTimeout()
        isSessionActive = false
        finishRequested = false
        livePartial = ""
        committedSegments.clear()
        _amplitude.value = 0f
        _elapsedMs.value = 0L
        if (clearCallbacks) {
            onPartialCallback = null
            onFinishedCallback = null
        }
        try {
            recognizer?.cancel()
        } catch (_: Exception) {
        }
        destroyRecognizer()
    }

    private fun destroyRecognizer() {
        try {
            recognizer?.destroy()
        } catch (_: Exception) {
        }
        recognizer = null
    }

    private fun cancelPendingRestart() {
        restartRunnable?.let { mainHandler.removeCallbacks(it) }
        restartRunnable = null
    }

    private fun cancelFinishTimeout() {
        finishTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        finishTimeoutRunnable = null
    }

    private fun errorToMessage(error: Int): String = when (error) {
        SpeechRecognizer.ERROR_NO_MATCH,
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No speech detected"
        SpeechRecognizer.ERROR_AUDIO -> "Microphone audio error"
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission required"
        SpeechRecognizer.ERROR_NETWORK,
        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Network error during Live speech recognition"
        else -> "Live speech recognition unavailable (code $error)"
    }
}
