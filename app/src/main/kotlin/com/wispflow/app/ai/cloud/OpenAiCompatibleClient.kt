package com.wispflow.app.ai.cloud

import com.wispflow.app.audio.WavCodec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

class OpenAiHttpException(
    val statusCode: Int,
    message: String
) : IOException(message)

/**
 * Zero-dependency OpenAI-compatible HTTP client supporting Groq, OpenAI,
 * Ollama, LM Studio, and custom Whisper/LLM endpoints.
 */
object OpenAiCompatibleClient {
    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val READ_TIMEOUT_MS = 25_000
    private const val MAX_ERROR_BODY_BYTES = 8192

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    suspend fun transcribeSamples(
        baseUrl: String,
        apiKey: String,
        model: String,
        samples: FloatArray,
        sampleRate: Int = 16000,
        language: String = "",
        prompt: String = ""
    ): Result<String> {
        val wavBytes = WavCodec.encodePcm16MonoWav(samples, sampleRate)
        return transcribeWav(
            baseUrl = baseUrl,
            apiKey = apiKey,
            model = model,
            wavBytes = wavBytes,
            language = language,
            prompt = prompt
        )
    }

    suspend fun transcribeWav(
        baseUrl: String,
        apiKey: String,
        model: String,
        wavBytes: ByteArray,
        language: String = "",
        prompt: String = ""
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val endpoint = buildEndpointUrl(baseUrl, "/audio/transcriptions")
            val boundary = "----OpenWispBoundary${UUID.randomUUID().toString().replace("-", "")}"
            val body = buildMultipartWhisperBody(
                boundary = boundary,
                model = model,
                wavBytes = wavBytes,
                language = language,
                prompt = prompt
            )
            val responseText = executePost(
                endpointUrl = endpoint,
                apiKey = apiKey,
                contentType = "multipart/form-data; boundary=$boundary",
                bodyBytes = body
            )
            Result.success(parseTranscriptionJson(responseText))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun polishText(
        baseUrl: String,
        apiKey: String,
        model: String,
        systemPrompt: String,
        userPrompt: String
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val endpoint = buildEndpointUrl(baseUrl, "/chat/completions")
            val payload = buildJsonObject {
                put("model", model.trim())
                put("temperature", 0.2)
                putJsonArray("messages") {
                    addJsonObject {
                        put("role", "system")
                        put("content", systemPrompt)
                    }
                    addJsonObject {
                        put("role", "user")
                        put("content", userPrompt)
                    }
                }
            }.toString()
            val responseText = executePost(
                endpointUrl = endpoint,
                apiKey = apiKey,
                contentType = "application/json; charset=utf-8",
                bodyBytes = payload.toByteArray(Charsets.UTF_8)
            )
            Result.success(parseChatCompletionJson(responseText))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun buildMultipartWhisperBody(
        boundary: String,
        model: String,
        wavBytes: ByteArray,
        language: String = "",
        prompt: String = "",
        filename: String = "audio.wav"
    ): ByteArray {
        val out = ByteArrayOutputStream(wavBytes.size + 1024)

        fun writeField(name: String, value: String) {
            out.writeUtf8("--$boundary\r\n")
            out.writeUtf8("Content-Disposition: form-data; name=\"$name\"\r\n\r\n")
            out.writeUtf8("$value\r\n")
        }

        writeField("model", model.trim())

        val normalizedLang = normalizeWhisperLanguage(language)
        if (normalizedLang != null) {
            writeField("language", normalizedLang)
        }

        val cleanPrompt = prompt.trim()
        if (cleanPrompt.isNotEmpty()) {
            writeField("prompt", cleanPrompt)
        }

        out.writeUtf8("--$boundary\r\n")
        out.writeUtf8("Content-Disposition: form-data; name=\"file\"; filename=\"$filename\"\r\n")
        out.writeUtf8("Content-Type: audio/wav\r\n\r\n")
        out.write(wavBytes)
        out.writeUtf8("\r\n--$boundary--\r\n")
        return out.toByteArray()
    }

    fun parseTranscriptionJson(body: String): String {
        val obj = parseJsonObjectOrThrow(body, "transcription")
        extractApiError(obj)?.let { throw IOException(it) }
        val textPrimitive = obj["text"] as? JsonPrimitive
            ?: throw IOException("Invalid transcription JSON: missing 'text'")
        if (!textPrimitive.isString) {
            throw IOException("Invalid transcription JSON: 'text' must be a string")
        }
        return textPrimitive.content.trim()
    }

    fun parseChatCompletionJson(body: String): String {
        val obj = parseJsonObjectOrThrow(body, "chat completion")
        extractApiError(obj)?.let { throw IOException(it) }
        val choices = obj["choices"] as? JsonArray
            ?: throw IOException("Invalid chat completion JSON: missing 'choices'")
        val firstChoice = choices.firstOrNull() as? JsonObject
            ?: throw IOException("Invalid chat completion JSON: empty 'choices'")
        val message = firstChoice["message"] as? JsonObject
            ?: throw IOException("Invalid chat completion JSON: missing 'message'")
        val contentPrimitive = message["content"] as? JsonPrimitive
            ?: throw IOException("Invalid chat completion JSON: missing 'content'")
        if (!contentPrimitive.isString) {
            throw IOException("Invalid chat completion JSON: 'content' must be a string")
        }
        return contentPrimitive.content.trim()
    }

    internal fun buildEndpointUrl(baseUrl: String, suffix: String): String {
        val trimmed = baseUrl.trim().trimEnd('/')
        if (!trimmed.startsWith("http://", ignoreCase = true) &&
            !trimmed.startsWith("https://", ignoreCase = true)
        ) {
            throw IOException("Cloud endpoint URL must start with http:// or https://")
        }
        return if (trimmed.endsWith(suffix, ignoreCase = true)) {
            trimmed
        } else {
            "$trimmed$suffix"
        }
    }

    private fun executePost(
        endpointUrl: String,
        apiKey: String,
        contentType: String,
        bodyBytes: ByteArray
    ): String {
        val conn = (URL(endpointUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            doInput = true
            doOutput = true
            useCaches = false
            setFixedLengthStreamingMode(bodyBytes.size)
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Content-Type", contentType)
            val trimmedKey = apiKey.trim()
            if (trimmedKey.isNotEmpty()) {
                setRequestProperty("Authorization", "Bearer $trimmedKey")
            }
        }
        return try {
            conn.outputStream.use { os ->
                os.write(bodyBytes)
                os.flush()
            }
            val code = conn.responseCode
            if (code in 200..299) {
                conn.inputStream.use { readTextBounded(it, Int.MAX_VALUE) }
            } else {
                val errBody = conn.errorStream?.use { readTextBounded(it, MAX_ERROR_BODY_BYTES) }.orEmpty()
                val errDetail = runCatching {
                    extractApiError(json.parseToJsonElement(errBody) as? JsonObject)
                }.getOrNull()
                val msg = errDetail ?: errBody.take(240).ifBlank { "HTTP $code" }
                throw OpenAiHttpException(code, "HTTP $code: $msg")
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun parseJsonObjectOrThrow(body: String, label: String): JsonObject {
        val trimmed = body.trim()
        if (trimmed.isEmpty()) {
            throw IOException("Empty $label response")
        }
        return try {
            json.parseToJsonElement(trimmed) as? JsonObject
                ?: throw IOException("Expected JSON object in $label response")
        } catch (e: IOException) {
            throw e
        } catch (e: Exception) {
            throw IOException("Malformed $label JSON response", e)
        }
    }

    private fun extractApiError(obj: JsonObject?): String? {
        if (obj == null) return null
        val errEl = obj["error"] ?: return null
        return when (errEl) {
            is JsonObject -> (errEl["message"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: "API error"
            is JsonPrimitive -> errEl.contentOrNull?.takeIf { it.isNotBlank() }
            else -> "API error"
        }
    }

    private fun normalizeWhisperLanguage(raw: String): String? {
        val clean = raw.trim().lowercase()
        if (clean.isEmpty() || clean == "auto") return null
        val primary = clean.substringBefore('-').substringBefore('_')
        return primary.takeIf { it.length in 2..3 }
    }

    private fun readTextBounded(stream: InputStream, maxBytes: Int): String {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(4096)
        var total = 0
        while (total < maxBytes) {
            val toRead = minOf(buf.size, maxBytes - total)
            val n = stream.read(buf, 0, toRead)
            if (n <= 0) break
            out.write(buf, 0, n)
            total += n
        }
        return String(out.toByteArray(), Charsets.UTF_8)
    }

    private fun ByteArrayOutputStream.writeUtf8(s: String) {
        write(s.toByteArray(Charsets.UTF_8))
    }
}
