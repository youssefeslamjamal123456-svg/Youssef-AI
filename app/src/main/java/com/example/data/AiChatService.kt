package com.example.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import com.example.model.AssistantPersona
import com.example.model.ChatMessage
import com.example.model.ModelMode
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.util.concurrent.ConcurrentHashMap

private const val TAG = "AiChatService"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

data class AiReplyResult(
    val text: String,
    val modelUsed: String
)

class AiChatService {
    // Lazy cache so Firebase.ai is only evaluated on first inference, never at construction time.
    private val modelCache: ConcurrentHashMap<String, GenerativeModel> by lazy {
        ConcurrentHashMap()
    }

    private fun getOrCreateModel(
        modelName: String,
        thinkingLevel: ThinkingLevel,
        persona: AssistantPersona
    ): GenerativeModel {
        val key = "$modelName:${persona.id}"
        return modelCache.getOrPut(key) {
            Firebase.ai.generativeModel(
                modelName = modelName,
                generationConfig = generationConfig {
                    thinkingConfig = thinkingConfig {
                        this.thinkingLevel = thinkingLevel
                    }
                },
                systemInstruction = content {
                    text(persona.systemPrompt)
                }
            )
        }
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        useFallbackOnTransient: Boolean,
        block: suspend (GenerativeModel, String) -> T
    ): T {
        if (!useFallbackOnTransient) {
            return withTimeout(FALLBACK_TIMEOUT_MS) {
                block(primary, ModelMode.FAST.modelName)
            }
        }
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) {
                block(primary, ModelMode.SMART.modelName)
            }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) {
            block(fallback, ModelMode.FAST.modelName)
        }
    }

    suspend fun streamChatReply(
        history: List<ChatMessage>,
        userPrompt: String,
        attachedBitmap: Bitmap?,
        modelMode: ModelMode,
        persona: AssistantPersona,
        onStreamChunk: (accumulatedText: String, modelUsed: String) -> Unit
    ): AiReplyResult {
        // gemini-4-hydrogen requires ThinkingLevel.LOW (MINIMAL throws HTTP 400).
        val smartModel = getOrCreateModel(
            modelName = ModelMode.SMART.modelName,
            thinkingLevel = ThinkingLevel.LOW,
            persona = persona
        )
        val fastModel = getOrCreateModel(
            modelName = ModelMode.FAST.modelName,
            thinkingLevel = ThinkingLevel.MINIMAL,
            persona = persona
        )

        val primary = if (modelMode == ModelMode.SMART) smartModel else fastModel
        val sdkHistory: List<Content> = history
            .filter { it.text.isNotBlank() }
            .takeLast(24)
            .map { msg ->
                val role = if (msg.role == "model") "model" else "user"
                content(role) { text(msg.text) }
            }

        val promptContent: Content = content("user") {
            if (attachedBitmap != null) {
                image(attachedBitmap)
            }
            text(userPrompt.ifBlank { "حلل هذه الصورة واشرح محتواها بالتفصيل." })
        }

        return runWithFallback(
            primary = primary,
            fallback = fastModel,
            useFallbackOnTransient = (modelMode == ModelMode.SMART)
        ) { model, activeModelName ->
            val chat = model.startChat(history = sdkHistory)
            val accumulated = StringBuilder()
            chat.sendMessageStream(promptContent).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    accumulated.append(delta)
                    onStreamChunk(accumulated.toString(), activeModelName)
                }
            }
            AiReplyResult(
                text = accumulated.toString(),
                modelUsed = activeModelName
            )
        }
    }

    suspend fun decodeResizedBitmap(context: Context, uri: Uri, maxDimension: Int = 1280): Bitmap? =
        withContext(Dispatchers.IO) {
            try {
                val resolver = context.contentResolver
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                resolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, bounds)
                }
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext null

                var sampleSize = 1
                var w = bounds.outWidth
                var h = bounds.outHeight
                while (w / 2 >= maxDimension || h / 2 >= maxDimension) {
                    w /= 2
                    h /= 2
                    sampleSize *= 2
                }

                val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
                val decoded = resolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, decodeOpts)
                } ?: return@withContext null

                val scale = minOf(
                    maxDimension.toFloat() / decoded.width,
                    maxDimension.toFloat() / decoded.height,
                    1f
                )
                if (scale < 1f) {
                    val targetW = (decoded.width * scale).toInt().coerceAtLeast(1)
                    val targetH = (decoded.height * scale).toInt().coerceAtLeast(1)
                    Bitmap.createScaledBitmap(decoded, targetW, targetH, true).also {
                        if (it !== decoded) decoded.recycle()
                    }
                } else {
                    decoded
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed to decode bitmap from uri", e)
                null
            }
        }
}
