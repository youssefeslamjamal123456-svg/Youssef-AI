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
private const val PRIMARY_GAME_TIMEOUT_MS = 50_000L
private const val FALLBACK_GAME_TIMEOUT_MS = 55_000L

private const val GAME_BUILDER_SYSTEM_PROMPT = """
You are an elite HTML5 game developer creating jaw-dropping, ready-to-play mobile web games (like Claude Artifacts).
Return ONLY a complete, self-contained single HTML file starting with <!DOCTYPE html> and ending with </html> (wrapped in a ```html code block or raw HTML).
Do NOT include explanations before or after the code.

STRICT REQUIREMENTS FOR AN AMAZING GAME:
1. 100% self-contained: NO external CDNs, NO external images, NO external fonts, NO external audio URLs.
2. Full viewport mobile-first layout: html/body margin:0; padding:0; overflow:hidden; width:100vw; height:100vh; touch-action:none; user-select:none;
3. Crisp high-DPI HTML5 <canvas> resized dynamically to window.innerWidth × window.innerHeight using devicePixelRatio.
4. Stunning visuals: dark atmospheric palette with vibrant neon accents, glowing shadows, dynamic backgrounds (stars/grids/gradients), screen shake, floating score popups, particle bursts on hits/collections, smooth 60fps requestAnimationFrame loop with clamped delta time (dt <= 0.05).
5. Dual Controls (MANDATORY): Full responsive touch controls (direct drag/swipe/tap AND/OR sleek translucent on-screen touch buttons positioned cleanly at the bottom) PLUS keyboard controls (Arrow/WASD/Space).
6. Synthesized Sound Effects using Web Audio API (initialized safely on first user gesture) with a neat mute/unmute icon button in the HUD.
7. Polished Arabic/bilingual UI:
   - Clean <title> with a catchy short game name (in the user's language).
   - Start Screen overlay showing the game title, crisp 1-line control hint, best score, and a big glowing Play button ("العب" / "Play").
   - Live minimal HUD during play (Score, Best, Lives/Wave/Level as appropriate, Pause button, Sound toggle).
   - Game Over / Victory overlay showing final score, new best badge, and instant Restart button ("إعادة اللعب").
   - Persist high score with try/catch localStorage.
8. Zero bugs: Keep the code clean, tightly structured, well-balanced, instantly fun within 2 seconds, and around 280–450 lines. Always close every tag cleanly with </html>.
"""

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
        val key = "chat:$modelName:${persona.id}"
        return modelCache.getOrPut(key) {
            Firebase.ai.generativeModel(
                modelName = modelName,
                generationConfig = generationConfig {
                    maxOutputTokens = 16384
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

    private fun getOrCreateGameModel(
        modelName: String,
        thinkingLevel: ThinkingLevel
    ): GenerativeModel {
        val key = "game:$modelName"
        return modelCache.getOrPut(key) {
            Firebase.ai.generativeModel(
                modelName = modelName,
                generationConfig = generationConfig {
                    maxOutputTokens = 16384
                    thinkingConfig = thinkingConfig {
                        this.thinkingLevel = thinkingLevel
                    }
                },
                systemInstruction = content {
                    text(GAME_BUILDER_SYSTEM_PROMPT)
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
        primaryTimeoutMs: Long = PRIMARY_TIMEOUT_MS,
        fallbackTimeoutMs: Long = FALLBACK_TIMEOUT_MS,
        block: suspend (GenerativeModel, String) -> T
    ): T {
        if (!useFallbackOnTransient) {
            return withTimeout(fallbackTimeoutMs) {
                block(primary, ModelMode.FAST.modelName)
            }
        }
        try {
            return withTimeout(primaryTimeoutMs) {
                block(primary, ModelMode.SMART.modelName)
            }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${primaryTimeoutMs}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }
        return withTimeout(fallbackTimeoutMs) {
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
            .takeLast(20)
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

        val isGamePersona = persona == AssistantPersona.GAMEDEV
        return runWithFallback(
            primary = primary,
            fallback = fastModel,
            useFallbackOnTransient = (modelMode == ModelMode.SMART),
            primaryTimeoutMs = if (isGamePersona) PRIMARY_GAME_TIMEOUT_MS else PRIMARY_TIMEOUT_MS,
            fallbackTimeoutMs = if (isGamePersona) FALLBACK_GAME_TIMEOUT_MS else FALLBACK_TIMEOUT_MS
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

    suspend fun streamGameGeneration(
        gamePrompt: String,
        modelMode: ModelMode,
        onProgress: (accumulatedChars: Int, approxLines: Int, modelUsed: String) -> Unit
    ): AiReplyResult {
        val smartGameModel = getOrCreateGameModel(
            modelName = ModelMode.SMART.modelName,
            thinkingLevel = ThinkingLevel.LOW
        )
        val fastGameModel = getOrCreateGameModel(
            modelName = ModelMode.FAST.modelName,
            thinkingLevel = ThinkingLevel.MINIMAL
        )
        val primary = if (modelMode == ModelMode.SMART) smartGameModel else fastGameModel

        val prompt = """
            Build a super fun, polished, ready-to-play HTML5 Canvas game for this idea:
            "$gamePrompt"

            Output the complete standalone <!DOCTYPE html>...</html> file with gorgeous visuals, particle effects, Web Audio SFX, touch + keyboard controls, Arabic/bilingual HUD matching the user's language, Start screen, Pause button, high score persistence, and instant Restart.
        """.trimIndent()

        return runWithFallback(
            primary = primary,
            fallback = fastGameModel,
            useFallbackOnTransient = (modelMode == ModelMode.SMART),
            primaryTimeoutMs = PRIMARY_GAME_TIMEOUT_MS,
            fallbackTimeoutMs = FALLBACK_GAME_TIMEOUT_MS
        ) { model, activeModelName ->
            val accumulated = StringBuilder()
            var lines = 1
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    accumulated.append(delta)
                    lines += delta.count { it == '\n' }
                    onProgress(accumulated.length, lines, activeModelName)
                }
            }
            AiReplyResult(
                text = accumulated.toString(),
                modelUsed = activeModelName
            )
        }
    }

    suspend fun streamGameRemix(
        existingHtml: String,
        modificationRequest: String,
        modelMode: ModelMode,
        onProgress: (accumulatedChars: Int, approxLines: Int, modelUsed: String) -> Unit
    ): AiReplyResult {
        val smartGameModel = getOrCreateGameModel(
            modelName = ModelMode.SMART.modelName,
            thinkingLevel = ThinkingLevel.LOW
        )
        val fastGameModel = getOrCreateGameModel(
            modelName = ModelMode.FAST.modelName,
            thinkingLevel = ThinkingLevel.MINIMAL
        )
        val primary = if (modelMode == ModelMode.SMART) smartGameModel else fastGameModel

        val prompt = """
            Upgrade and modify the existing playable HTML5 game below according to the user's request.
            User modification request: "$modificationRequest"

            Keep all existing working mechanics, touch controls, sound effects, and responsiveness, and apply the requested enhancements cleanly.
            Return ONLY the complete updated <!DOCTYPE html>...</html> file.

            EXISTING GAME HTML:
            ```html
            ${existingHtml.take(100000)}
            ```
        """.trimIndent()

        return runWithFallback(
            primary = primary,
            fallback = fastGameModel,
            useFallbackOnTransient = (modelMode == ModelMode.SMART),
            primaryTimeoutMs = PRIMARY_GAME_TIMEOUT_MS,
            fallbackTimeoutMs = FALLBACK_GAME_TIMEOUT_MS
        ) { model, activeModelName ->
            val accumulated = StringBuilder()
            var lines = 1
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    accumulated.append(delta)
                    lines += delta.count { it == '\n' }
                    onProgress(accumulated.length, lines, activeModelName)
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
