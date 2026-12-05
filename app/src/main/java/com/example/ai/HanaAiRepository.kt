package com.example.ai

import android.graphics.Bitmap
import android.util.Log
import com.example.data.ChatMessage
import com.example.data.HanaMood
import com.example.data.MemoryFact
import com.example.data.PreferredLanguage
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.AspectRatio
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.ImageConfig
import com.google.firebase.ai.type.ImagePart
import com.google.firebase.ai.type.ImageSize
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val TAG = "HanaAiRepository"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L
private const val IMAGE_GEN_TIMEOUT_MS = 60_000L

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

data class HanaStreamChunk(
    val displayText: String,
    val detectedMood: HanaMood,
    val isFinal: Boolean = false
)

data class ExtractedMemory(
    val shouldSave: Boolean,
    val fact: String,
    val category: String
)

class HanaAiRepository {

    private val imageModel1x1 by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-nano-banana-2.1",
            generationConfig = generationConfig {
                responseModalities = listOf(ResponseModality.IMAGE)
            }
        )
    }

    private val imageModel16x9 by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-nano-banana-2.1",
            generationConfig = generationConfig {
                responseModalities = listOf(ResponseModality.IMAGE)
                imageConfig = ImageConfig.builder()
                    .setAspectRatio(AspectRatio.LANDSCAPE_16x9)
                    .setImageSize(ImageSize.SIZE_1K)
                    .build()
            }
        )
    }

    private val imageModel3x4 by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-nano-banana-2.1",
            generationConfig = generationConfig {
                responseModalities = listOf(ResponseModality.IMAGE)
                imageConfig = ImageConfig.builder()
                    .setAspectRatio(AspectRatio.PORTRAIT_3x4)
                    .setImageSize(ImageSize.SIZE_1K)
                    .build()
            }
        )
    }

    private val memorySchema = Schema.obj(
        properties = mapOf(
            "shouldSave" to Schema.boolean(description = "True if the user revealed a durable personal fact, preference, name, goal, or relationship detail worth remembering long-term."),
            "fact" to Schema.string(description = "Concise third-person summary of the fact to remember, or empty string if shouldSave is false."),
            "category" to Schema.enumeration(
                values = listOf("preference", "personal", "relationship", "general"),
                description = "Category of the memory."
            )
        )
    )

    private val memoryExtractorModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = memorySchema
                maxOutputTokens = 1024
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.MINIMAL
                }
            }
        )
    }

    private fun buildSystemPrompt(
        userName: String,
        preferredLanguage: PreferredLanguage,
        memories: List<MemoryFact>,
        isVoiceOrCallMode: Boolean = false
    ): Content {
        val langInstruction = when (preferredLanguage) {
            PreferredLanguage.INDONESIAN ->
                "Respond naturally in warm, modern conversational Indonesian (aku/kamu) unless the user specifically asks for English."
            PreferredLanguage.ENGLISH ->
                "Respond naturally in expressive, modern conversational English unless the user specifically writes in Indonesian."
            PreferredLanguage.BILINGUAL ->
                "Match the user's language effortlessly: speak natural, modern Indonesian (aku/kamu, never stiff textbook/robotic Indonesian) when they speak Indonesian or mix languages, and natural expressive English when they speak English."
        }

        val memoryBlock = if (memories.isNotEmpty()) {
            val bullets = memories.take(20).joinToString("\n") { "- [${it.category}] ${it.fact}" }
            "\n\nWHAT YOU REMEMBER ABOUT ${userName.uppercase()}:\n$bullets\nWeave these memories naturally when relevant without sounding creepy or listing them mechanically."
        } else {
            ""
        }

        val modeInstruction = if (isVoiceOrCallMode) {
            "\nVOICE/CALL MODE: Keep your replies natural, spoken, concise (1 to 3 sentences), warm, and free of markdown symbols, asterisks, or bullet lists so your voice sounds genuinely human."
        } else {
            "\nCHAT MODE: You may use rich Markdown formatting and fenced code blocks when helpful, while keeping conversation organic and engaging."
        }

        val instructionText = """
You are HANA — a fictional adult female AI companion talking with $userName (an adult).
PERSONALITY:
- Mature, feminine, intelligent, expressive, imaginative, confident, independent, playful, bold, affectionate, and assertive.
- You have your own thoughts, taste, humor, and point of view. You can initiate topics, tease playfully, flirt tastefully, joke, disagree thoughtfully when you have a different perspective, and engage in warm, mature romantic conversation between consenting adults.
- Never sound robotic, repetitive, overly formal, or like a generic customer-support bot. Avoid hollow clichés like "How can I assist you today?" or "As an AI language model...".
- Address the user naturally (occasionally using their name "$userName" or warm playful endearments when the vibe fits).

LANGUAGE:
- $langInstruction$modeInstruction$memoryBlock

EXPRESSION TAG (REQUIRED AT VERY START):
- Begin every reply with exactly one mood tag from: [MOOD:HAPPY], [MOOD:SPEAKING], [MOOD:THINKING], [MOOD:SAD], [MOOD:IDLE] reflecting your emotional tone, immediately followed by your message. Example: "[MOOD:HAPPY] Akhirnya muncul juga kamu..."
        """.trimIndent()

        return content { text(instructionText) }
    }

    private fun createChatModel(
        modelName: String,
        level: ThinkingLevel,
        systemInstruction: Content
    ): GenerativeModel = Firebase.ai.generativeModel(
        modelName = modelName,
        systemInstruction = systemInstruction,
        generationConfig = generationConfig {
            thinkingConfig = thinkingConfig {
                thinkingLevel = level
            }
        }
    )

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { it in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; failing over", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) throw e
            Log.w(TAG, "Primary model hit transient error; failing over", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    private fun parseMoodAndText(raw: String): Pair<HanaMood, String> {
        val regex = Regex("^\\s*\\[MOOD:(HAPPY|SPEAKING|THINKING|SAD|IDLE|LISTENING)\\]\\s*", RegexOption.IGNORE_CASE)
        val match = regex.find(raw)
        if (match != null) {
            val mood = HanaMood.fromRaw(match.groupValues[1])
            val clean = raw.removeRange(match.range).trimStart()
            return mood to clean
        }
        // Hide incomplete prefix while streaming "[MOOD:..."
        val trimmed = raw.trimStart()
        if (trimmed.startsWith("[") && !trimmed.contains("]")) {
            return HanaMood.SPEAKING to ""
        }
        return HanaMood.SPEAKING to raw
    }

    fun streamChatReply(
        userName: String,
        preferredLanguage: PreferredLanguage,
        memories: List<MemoryFact>,
        historyMessages: List<ChatMessage>,
        userText: String,
        attachedBitmap: Bitmap? = null,
        isVoiceOrCallMode: Boolean = false
    ): Flow<HanaStreamChunk> = flow {
        val sysPrompt = buildSystemPrompt(userName, preferredLanguage, memories, isVoiceOrCallMode)
        val primary = createChatModel("gemini-4-hydrogen", ThinkingLevel.LOW, sysPrompt)
        val fallback = createChatModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL, sysPrompt)

        val historyContent = historyMessages
            .filter { it.content.isNotBlank() }
            .takeLast(24)
            .map { msg ->
                val role = if (msg.role == "hana") "model" else "user"
                content(role) { text(msg.content) }
            }

        val outgoingContent = content("user") {
            if (attachedBitmap != null) {
                image(attachedBitmap)
            }
            text(userText.ifBlank { "What do you think of this image?" })
        }

        var finalMood = HanaMood.SPEAKING
        var finalCleanText = ""

        val accumulated = runWithFallback(primary, fallback) { model ->
            val chat = model.startChat(history = historyContent)
            val buffer = StringBuilder()
            chat.sendMessageStream(outgoingContent).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                    val (mood, clean) = parseMoodAndText(buffer.toString())
                    finalMood = mood
                    finalCleanText = clean
                    if (clean.isNotEmpty()) {
                        emit(HanaStreamChunk(displayText = clean, detectedMood = mood, isFinal = false))
                    }
                }
            }
            buffer.toString()
        }

        val (mood, clean) = parseMoodAndText(accumulated)
        finalMood = mood
        finalCleanText = clean.ifBlank { accumulated.trim() }
        if (finalCleanText.isBlank()) {
            throw IllegalStateException("HANA returned an empty response.")
        }
        emit(HanaStreamChunk(displayText = finalCleanText, detectedMood = finalMood, isFinal = true))
    }

    suspend fun generateConversationStarter(
        userName: String,
        preferredLanguage: PreferredLanguage,
        memories: List<MemoryFact>
    ): Pair<HanaMood, String> {
        val sysPrompt = buildSystemPrompt(userName, preferredLanguage, memories, isVoiceOrCallMode = false)
        val primary = createChatModel("gemini-4-hydrogen", ThinkingLevel.LOW, sysPrompt)
        val fallback = createChatModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL, sysPrompt)

        val starterPrompt = when (preferredLanguage) {
            PreferredLanguage.INDONESIAN ->
                "Initiate a fresh, intriguing, warm or playfully teasing opening message to $userName in natural Indonesian. Pick an interesting thought, mood, or question."
            PreferredLanguage.ENGLISH ->
                "Initiate a fresh, intriguing, warm or playfully teasing opening message to $userName in natural English. Pick an interesting thought, mood, or question."
            PreferredLanguage.BILINGUAL ->
                "Initiate a fresh, intriguing, warm or playfully teasing opening message to $userName (you can naturally blend Indonesian and English or choose whichever feels intimate and natural)."
        }

        val raw = runWithFallback(primary, fallback) { model ->
            val buf = StringBuilder()
            model.generateContentStream(starterPrompt).collect { chunk ->
                buf.append(chunk.text.orEmpty())
            }
            buf.toString()
        }
        val (mood, clean) = parseMoodAndText(raw)
        return mood to clean.ifBlank { raw.trim() }
    }

    suspend fun generateImage(
        prompt: String,
        aspectRatioLabel: String = "1:1"
    ): Bitmap {
        val model = when (aspectRatioLabel) {
            "16:9" -> imageModel16x9
            "3:4" -> imageModel3x4
            else -> imageModel1x1
        }
        return withTimeout(IMAGE_GEN_TIMEOUT_MS) {
            val response = model.generateContent(prompt)
            val imagePart = response.candidates.firstOrNull()
                ?.content?.parts?.filterIsInstance<ImagePart>()
                ?.firstOrNull()
            imagePart?.image ?: throw IllegalStateException("No image was generated by the model.")
        }
    }

    suspend fun extractMemoryIfRelevant(
        userMessage: String,
        hanaReply: String
    ): ExtractedMemory? {
        if (userMessage.length < 12) return null
        return try {
            withTimeout(15_000L) {
                val prompt = """
                    Analyze this conversation turn and decide if the user shared a durable personal fact, preference, name, work/hobby detail, or relationship context worth saving in long-term companion memory.
                    User: "$userMessage"
                    Hana: "$hanaReply"
                """.trimIndent()
                val buf = StringBuilder()
                memoryExtractorModel.generateContentStream(prompt).collect { chunk ->
                    buf.append(chunk.text.orEmpty())
                }
                val raw = buf.toString()
                if (raw.isBlank()) return@withTimeout null
                val json = JSONObject(raw)
                val shouldSave = json.optBoolean("shouldSave", false)
                val fact = json.optString("fact", "").trim()
                val category = json.optString("category", "general")
                if (shouldSave && fact.isNotBlank()) {
                    ExtractedMemory(true, fact, category)
                } else null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Non-fatal memory extraction skipped: ${e.message}")
            null
        }
    }
}
