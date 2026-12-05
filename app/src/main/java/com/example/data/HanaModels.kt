package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class HanaMood(val label: String) {
    IDLE("Poised"),
    THINKING("Thinking"),
    LISTENING("Listening"),
    SPEAKING("Speaking"),
    HAPPY("Playful & Warm"),
    SAD("Empathetic");

    companion object {
        fun fromRaw(raw: String?): HanaMood =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: IDLE
    }
}

enum class PreferredLanguage(val code: String, val label: String) {
    BILINGUAL("bilingual", "Indonesian & English"),
    INDONESIAN("id", "Bahasa Indonesia"),
    ENGLISH("en", "English");

    companion object {
        fun fromCode(code: String?): PreferredLanguage =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: BILINGUAL
    }
}

enum class ThemeMode(val code: String, val label: String) {
    SYSTEM("system", "System Default"),
    DARK("dark", "Midnight Velvet"),
    LIGHT("light", "Warm Pearl");

    companion object {
        fun fromCode(code: String?): ThemeMode =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: DARK
    }
}

@Keep
@IgnoreExtraProperties
data class UserProfile(
    val userId: String = "",
    val displayName: String = "Friend",
    val preferredLanguage: String = PreferredLanguage.BILINGUAL.code,
    val themeMode: String = ThemeMode.DARK.code,
    val voiceSpeed: Double = 1.0,
    val voiceVolume: Double = 0.95,
    val autoSpeakReplies: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ChatSession(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "New Conversation",
    val lastMessagePreview: String = "",
    val messageCount: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ChatMessage(
    @DocumentId val id: String = "",
    val userId: String = "",
    val sessionId: String = "",
    val role: String = "user",
    val content: String = "",
    val mood: String = HanaMood.IDLE.name,
    val hasImageAttachment: Boolean = false,
    val hasGeneratedImage: Boolean = false,
    val localImagePath: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class MemoryFact(
    @DocumentId val id: String = "",
    val userId: String = "",
    val fact: String = "",
    val category: String = "general",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)
