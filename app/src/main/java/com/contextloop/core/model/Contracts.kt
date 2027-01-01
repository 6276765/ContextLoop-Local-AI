package com.contextloop.core.model

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

interface LessonRepository {
    fun observeLessonSummaries(): Flow<List<LessonSummary>>
    fun observeLesson(lessonId: String): Flow<Lesson?>
    fun observeVocabulary(lessonId: String): Flow<List<VocabularyItem>>
    fun observeSentences(lessonId: String): Flow<List<Sentence>>
    fun observeSentenceCountForVocab(vocabId: String): Flow<Int>
    fun observeLastActiveLessonId(): Flow<String?>
    fun observeTotalListeningMs(): Flow<Long>

    suspend fun getLesson(lessonId: String): Lesson?
    suspend fun getVocabulary(lessonId: String): List<VocabularyItem>
    suspend fun getSentences(lessonId: String): List<Sentence>
    suspend fun getUnusedCountForVocab(vocabId: String): Int
    suspend fun getExistingEnglishTexts(vocabId: String): List<String>

    suspend fun createLesson(name: String): Lesson
    suspend fun renameLesson(lessonId: String, newName: String)
    suspend fun duplicateLesson(lessonId: String): Lesson?
    suspend fun deleteLesson(lessonId: String)
    suspend fun touchLessonActivity(lessonId: String)

    suspend fun addVocabulary(lessonId: String, term: String, optionalMeaning: String = ""): AppResult<VocabularyItem>
    suspend fun importVocabularyBulk(lessonId: String, rawText: String): Pair<Int, Int>
    suspend fun updateVocabulary(item: VocabularyItem)
    suspend fun deleteVocabulary(vocabId: String)
    suspend fun moveVocabulary(lessonId: String, orderedIds: List<String>)

    suspend fun addManualSentence(
        lessonId: String,
        vocabId: String,
        targetTerm: String,
        englishText: String,
        persianTranslation: String
    ): AppResult<Sentence>
    suspend fun saveGeneratedSentences(lessonId: String, vocabId: String, drafts: List<GeneratedSentenceDraft>): Int
    suspend fun deleteSentence(sentenceId: String)
    suspend fun markSentencePlayed(sentenceId: String, lessonId: String)
    suspend fun resetSentenceProgress(lessonId: String)
    suspend fun recordListeningTime(lessonId: String, durationMs: Long)
    suspend fun seedSampleLesson(): Lesson
}

interface SettingsStore {
    val settings: StateFlow<AppSettings>
    fun updateAiConfig(config: AiProviderConfig)
    fun updateAudioSettings(audio: AudioSettings)
    fun updateContentPolicy(policy: ContentPolicy)
    fun updateDefaultPlaybackMode(mode: PlaybackMode)
}

interface AiProvider {
    suspend fun testConnection(config: AiProviderConfig): AppResult<String>
    suspend fun generateSentences(
        config: AiProviderConfig,
        term: String,
        optionalMeaning: String,
        count: Int,
        existingSamples: List<String>
    ): AppResult<List<GeneratedSentenceDraft>>
}

interface SentenceValidator {
    fun validateBatch(
        term: String,
        drafts: List<GeneratedSentenceDraft>,
        existingEnglishTexts: List<String>
    ): ValidationResult
}

interface PlaybackScheduler {
    fun buildQueue(sentences: List<Sentence>, mode: PlaybackMode): List<Sentence>
}

interface AudioEngine {
    suspend fun ensureReady(): Boolean
    fun getEnglishVoices(): List<VoiceInfo>
    suspend fun speak(text: String, settings: AudioSettings): Boolean
    fun stop()
    fun shutdown()
}

interface PlaybackController {
    val state: StateFlow<PlaybackState>
    fun startLesson(lessonId: String, mode: PlaybackMode? = null)
    fun togglePlayPause()
    fun next()
    fun previous()
    fun setMode(mode: PlaybackMode)
    fun stop()
    fun clearError()
}
