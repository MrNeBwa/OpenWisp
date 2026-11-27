package com.wispflow.app.ai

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

class AndroidSpeechFallback(private val context: Context) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var isListening = false
    private var lastPartial: String = ""
    private var resultCallback: ((String?, String?) -> Unit)? = null

    private val _amplitude = MutableStateFlow(0f)
    val amplitude: StateFlow<Float> = _amplitude.asStateFlow()

    fun isAvailable(): Boolean = SpeechRecognizer.isRecognitionAvailable(context)

    fun start(
        language: String,
        onPartial: (String) -> Unit,
        onFinished: (text: String?, error: String?) -> Unit
    ) {
        mainHandler.post {
            stopInternal()
            if (!SpeechRecognizer.isRecognitionAvailable(context)) {
                onFinished(null, "Скачай локальную модель Whisper во вкладке «Модели»")
                return@post
            }

            resultCallback = onFinished
            lastPartial = ""
            isListening = true

            val sr = SpeechRecognizer.createSpeechRecognizer(context)
            recognizer = sr
            sr.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {
                    val norm = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                    _amplitude.value = norm
                }

                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {
                    _amplitude.value = 0f
                }

                override fun onError(error: Int) {
                    _amplitude.value = 0f
                    isListening = false
                    val cb = resultCallback
                    resultCallback = null
                    val partial = lastPartial.trim()
                    if (partial.isNotEmpty()) {
                        cb?.invoke(partial, null)
                    } else {
                        val msg = when (error) {
                            SpeechRecognizer.ERROR_NO_MATCH,
                            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Речь не распознана"
                            SpeechRecognizer.ERROR_AUDIO -> "Ошибка микрофона"
                            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Нет разрешения на микрофон"
                            else -> "Системный STT недоступен ($error). Скачай локальный Whisper в «Модели»."
                        }
                        cb?.invoke(null, msg)
                    }
                    destroyInternal()
                }

                override fun onResults(results: Bundle?) {
                    _amplitude.value = 0f
                    isListening = false
                    val list = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val best = list?.firstOrNull()?.trim().orEmpty().ifEmpty { lastPartial.trim() }
                    val cb = resultCallback
                    resultCallback = null
                    cb?.invoke(best.ifEmpty { null }, if (best.isEmpty()) "Пустая расшифровка" else null)
                    destroyInternal()
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val text = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        ?.trim()
                        .orEmpty()
                    if (text.isNotEmpty()) {
                        lastPartial = text
                        onPartial(text)
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) {}
            })

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                val tag = when (language) {
                    "ru" -> "ru-RU"
                    "en" -> "en-US"
                    else -> "ru-RU"
                }
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, tag)
            }
            sr.startListening(intent)
        }
    }

    fun stopAndFinish() {
        mainHandler.post {
            if (isListening) {
                try {
                    recognizer?.stopListening()
                } catch (_: Exception) {
                }
            }
        }
    }

    fun cancel() {
        mainHandler.post {
            resultCallback = null
            stopInternal()
        }
    }

    private fun stopInternal() {
        isListening = false
        _amplitude.value = 0f
        try {
            recognizer?.cancel()
        } catch (_: Exception) {
        }
        destroyInternal()
    }

    private fun destroyInternal() {
        try {
            recognizer?.destroy()
        } catch (_: Exception) {
        }
        recognizer = null
    }
}
