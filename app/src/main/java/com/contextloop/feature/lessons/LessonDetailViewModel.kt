package com.contextloop.feature.lessons

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.contextloop.core.model.AiProvider
import com.contextloop.core.model.AppResult
import com.contextloop.core.model.Lesson
import com.contextloop.core.model.LessonRepository
import com.contextloop.core.model.Sentence
import com.contextloop.core.model.SentenceValidator
import com.contextloop.core.model.SettingsStore
import com.contextloop.core.model.VocabularyItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class LessonDetailUiState(
    val lesson: Lesson? = null,
    val vocabulary: List<VocabularyItem> = emptyList(),
    val sentences: List<Sentence> = emptyList(),
    val isGenerating: Boolean = false,
    val generationProgressText: String = "",
    val aiConfigured: Boolean = false,
    val snackMessage: String? = null
)

class LessonDetailViewModel(
    private val lessonId: String,
    private val repository: LessonRepository,
    private val aiProvider: AiProvider,
    private val validator: SentenceValidator,
    private val settingsStore: SettingsStore
) : ViewModel() {

    private val generating = MutableStateFlow(false)
    private val progressText = MutableStateFlow("")
    private val snack = MutableStateFlow<String?>(null)

    val uiState: StateFlow<LessonDetailUiState> = combine(
        repository.observeLesson(lessonId),
        repository.observeVocabulary(lessonId),
        repository.observeSentences(lessonId),
        generating,
        progressText,
        settingsStore.settings,
        snack
    ) { values ->
        val lesson = values[0] as Lesson?
        @Suppress("UNCHECKED_CAST")
        val vocab = values[1] as List<VocabularyItem>
        @Suppress("UNCHECKED_CAST")
        val sentences = values[2] as List<Sentence>
        val isGen = values[3] as Boolean
        val prog = values[4] as String
        val settings = values[5] as com.contextloop.core.model.AppSettings
        val msg = values[6] as String?
        LessonDetailUiState(
            lesson = lesson,
            vocabulary = vocab,
            sentences = sentences,
            isGenerating = isGen,
            generationProgressText = prog,
            aiConfigured = settings.ai.isConfigured,
            snackMessage = msg
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = LessonDetailUiState()
    )

    fun addVocabulary(term: String, meaning: String) {
        viewModelScope.launch {
            when (val res = repository.addVocabulary(lessonId, term, meaning)) {
                is AppResult.Success -> snack.value = "Added \"${res.data.term}\""
                is AppResult.Failure -> snack.value = res.message
            }
        }
    }

    fun importBulk(rawText: String) {
        viewModelScope.launch {
            val (added, skipped) = repository.importVocabularyBulk(lessonId, rawText)
            snack.value = "Imported $added words ($skipped skipped/duplicates)."
        }
    }

    fun updateVocabulary(item: VocabularyItem, newTerm: String, newMeaning: String) {
        viewModelScope.launch {
            repository.updateVocabulary(item.copy(term = newTerm, optionalMeaning = newMeaning))
            snack.value = "Updated \"$newTerm\""
        }
    }

    fun deleteVocabulary(vocabId: String) {
        viewModelScope.launch {
            repository.deleteVocabulary(vocabId)
            snack.value = "Vocabulary item removed"
        }
    }

    fun moveVocabulary(fromIndex: Int, toIndex: Int) {
        val current = uiState.value.vocabulary.toMutableList()
        if (fromIndex !in current.indices || toIndex !in current.indices) return
        val moved = current.removeAt(fromIndex)
        current.add(toIndex, moved)
        viewModelScope.launch {
            repository.moveVocabulary(lessonId, current.map { it.id })
        }
    }

    fun addManualSentence(vocab: VocabularyItem, english: String, persian: String) {
        viewModelScope.launch {
            when (val res = repository.addManualSentence(lessonId, vocab.id, vocab.term, english, persian)) {
                is AppResult.Success -> snack.value = "Sentence added"
                is AppResult.Failure -> snack.value = res.message
            }
        }
    }

    fun deleteSentence(sentenceId: String) {
        viewModelScope.launch {
            repository.deleteSentence(sentenceId)
        }
    }

    fun resetProgress() {
        viewModelScope.launch {
            repository.resetSentenceProgress(lessonId)
            snack.value = "All sentences marked unused again"
        }
    }

    fun generateForItem(vocab: VocabularyItem, countOverride: Int? = null) {
        if (generating.value) return
        viewModelScope.launch {
            val cfg = settingsStore.settings.value
            if (!cfg.ai.isConfigured) {
                snack.value = "Configure your AI API key in Settings first."
                return@launch
            }
            generating.value = true
            val count = countOverride ?: cfg.content.initialSentencesPerWord
            progressText.value = "Generating $count sentences for \"${vocab.term}\"..."
            val saved = generateSingle(vocab, count)
            generating.value = false
            progressText.value = ""
            snack.value = saved
        }
    }

    fun generateMissingForLesson() {
        if (generating.value) return
        viewModelScope.launch {
            val cfg = settingsStore.settings.value
            if (!cfg.ai.isConfigured) {
                snack.value = "Configure your AI API key in Settings first."
                return@launch
            }
            val vocabs = repository.getVocabulary(lessonId)
            if (vocabs.isEmpty()) {
                snack.value = "Add at least one word first."
                return@launch
            }
            generating.value = true
            var totalSaved = 0
            var totalRejected = 0
            for ((index, vocab) in vocabs.withIndex()) {
                val existing = repository.getExistingEnglishTexts(vocab.id)
                if (existing.size >= cfg.content.initialSentencesPerWord) continue
                val needed = (cfg.content.initialSentencesPerWord - existing.size).coerceAtLeast(10)
                progressText.value = "[${index + 1}/${vocabs.size}] Generating for \"${vocab.term}\"..."
                val res = aiProvider.generateSentences(cfg.ai, vocab.term, vocab.optionalMeaning, needed, existing)
                if (res is AppResult.Success) {
                    val v = validator.validateBatch(vocab.term, res.data, existing)
                    totalSaved += repository.saveGeneratedSentences(lessonId, vocab.id, v.accepted)
                    totalRejected += v.rejectedReasons.size
                } else if (res is AppResult.Failure) {
                    generating.value = false
                    progressText.value = ""
                    snack.value = "Stopped on \"${vocab.term}\": ${res.message}"
                    return@launch
                }
            }
            generating.value = false
            progressText.value = ""
            snack.value = "Saved $totalSaved new sentences ($totalRejected filtered as low-quality/duplicates)."
        }
    }

    private suspend fun generateSingle(vocab: VocabularyItem, count: Int): String {
        val cfg = settingsStore.settings.value
        val existing = repository.getExistingEnglishTexts(vocab.id)
        return when (val res = aiProvider.generateSentences(cfg.ai, vocab.term, vocab.optionalMeaning, count, existing)) {
            is AppResult.Success -> {
                val v = validator.validateBatch(vocab.term, res.data, existing)
                val saved = repository.saveGeneratedSentences(lessonId, vocab.id, v.accepted)
                "Saved $saved sentences for \"${vocab.term}\" (${v.rejectedReasons.size} filtered)."
            }
            is AppResult.Failure -> "Error: ${res.message}"
        }
    }

    fun consumeSnack() {
        snack.value = null
    }

    companion object {
        fun factory(
            lessonId: String,
            repository: LessonRepository,
            aiProvider: AiProvider,
            validator: SentenceValidator,
            settingsStore: SettingsStore
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return LessonDetailViewModel(lessonId, repository, aiProvider, validator, settingsStore) as T
            }
        }
    }
}
