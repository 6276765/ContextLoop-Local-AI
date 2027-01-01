package com.contextloop.core.model

enum class Difficulty(val label: String) {
    EASY("Easy"),
    MEDIUM("Medium"),
    HARD("Hard")
}

enum class PlaybackMode(val label: String, val description: String) {
    SMART_SHUFFLE("Smart Shuffle", "Avoids repeating the same word or context consecutively"),
    ORIGINAL("Original Order", "Plays in creation order"),
    ALPHABETICAL("Alphabetical", "Sorted by target word A-Z"),
    LENGTH("Short to Long", "Shortest sentences first"),
    RANDOM_CYCLE("Random Cycle", "Random pass through all unused sentences"),
    DIFFICULTY("Difficulty", "Easy, Medium, then Hard"),
    USAGE_DIVERSITY("Usage Diversity", "Cycles through distinct usage categories")
}

data class Lesson(
    val id: String,
    val name: String,
    val createdAt: Long,
    val lastActivityAt: Long,
    val sortOrder: Int = 0
)

data class LessonSummary(
    val lesson: Lesson,
    val vocabCount: Int,
    val sentenceCount: Int,
    val unusedCount: Int,
    val totalListeningMs: Long
)

data class VocabularyItem(
    val id: String,
    val lessonId: String,
    val term: String,
    val normalizedTerm: String,
    val optionalMeaning: String = "",
    val sortOrder: Int = 0,
    val createdAt: Long = System.currentTimeMillis()
)

data class Sentence(
    val id: String,
    val lessonId: String,
    val vocabularyId: String,
    val targetTerm: String,
    val englishText: String,
    val persianTranslation: String,
    val usageCategory: String,
    val difficulty: Difficulty,
    val grammarStructure: String,
    val source: String = "AI",
    val shownCount: Int = 0,
    val lastPlayedAt: Long? = null,
    val createdAt: Long = System.currentTimeMillis()
)

data class GeneratedSentenceDraft(
    val targetTerm: String,
    val englishText: String,
    val persianTranslation: String,
    val usageCategory: String,
    val difficulty: Difficulty,
    val grammarStructure: String
)

data class ValidationResult(
    val accepted: List<GeneratedSentenceDraft>,
    val rejectedReasons: List<String>
)

data class VoiceInfo(
    val name: String,
    val label: String,
    val localeTag: String
)

data class AiProviderConfig(
    val baseUrl: String = "https://api.openai.com/v1",
    val apiKey: String = "",
    val model: String = "gpt-4o-mini",
    // Local on-device AI is the default: no API key or subscription required.
    val useLocalModel: Boolean = true
) {
    val isConfigured: Boolean
        get() = if (useLocalModel) true else
            baseUrl.isNotBlank() && apiKey.isNotBlank() && model.isNotBlank()
}

data class AudioSettings(
    val speechRate: Float = 0.95f,
    val pitch: Float = 1.0f,
    val pauseBetweenSentencesMs: Long = 2000L,
    val voiceName: String = ""
)

data class ContentPolicy(
    val initialSentencesPerWord: Int = 30,
    val replenishThreshold: Int = 8,
    val replenishBatchSize: Int = 15,
    val autoReplenishEnabled: Boolean = true
)

data class AppSettings(
    val ai: AiProviderConfig = AiProviderConfig(),
    val audio: AudioSettings = AudioSettings(),
    val content: ContentPolicy = ContentPolicy(),
    val defaultPlaybackMode: PlaybackMode = PlaybackMode.SMART_SHUFFLE
)

data class PlaybackState(
    val activeLessonId: String? = null,
    val activeLessonName: String = "",
    val currentSentence: Sentence? = null,
    val queue: List<Sentence> = emptyList(),
    val currentIndex: Int = 0,
    val isPlaying: Boolean = false,
    val isPreparing: Boolean = false,
    val isPausedBetweenSentences: Boolean = false,
    val playbackMode: PlaybackMode = PlaybackMode.SMART_SHUFFLE,
    val statusMessage: String? = null,
    val errorMessage: String? = null
)

data class GenerationReport(
    val term: String,
    val requested: Int,
    val saved: Int,
    val rejected: Int,
    val error: String? = null
)

sealed interface AppResult<out T> {
    data class Success<T>(val data: T) : AppResult<T>
    data class Failure(val message: String, val cause: Throwable? = null) : AppResult<Nothing>
}
