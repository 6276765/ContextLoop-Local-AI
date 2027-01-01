package com.contextloop.feature.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.contextloop.core.model.LessonRepository
import com.contextloop.core.model.LessonSummary
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class DashboardUiState(
    val lessons: List<LessonSummary> = emptyList(),
    val lastActiveLessonId: String? = null,
    val totalListeningMs: Long = 0L,
    val snackMessage: String? = null
)

class DashboardViewModel(
    private val repository: LessonRepository
) : ViewModel() {

    private val snack = MutableStateFlow<String?>(null)

    val uiState: StateFlow<DashboardUiState> = combine(
        repository.observeLessonSummaries(),
        repository.observeLastActiveLessonId(),
        repository.observeTotalListeningMs(),
        snack
    ) { lessons, lastId, totalMs, msg ->
        DashboardUiState(
            lessons = lessons,
            lastActiveLessonId = lastId,
            totalListeningMs = totalMs,
            snackMessage = msg
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = DashboardUiState()
    )

    fun createLesson(name: String, onCreated: (String) -> Unit) {
        viewModelScope.launch {
            val lesson = repository.createLesson(name)
            onCreated(lesson.id)
        }
    }

    fun renameLesson(lessonId: String, newName: String) {
        viewModelScope.launch {
            repository.renameLesson(lessonId, newName)
            snack.value = "Lesson renamed"
        }
    }

    fun duplicateLesson(lessonId: String) {
        viewModelScope.launch {
            val copy = repository.duplicateLesson(lessonId)
            snack.value = if (copy != null) "Created \"${copy.name}\"" else "Could not duplicate lesson"
        }
    }

    fun deleteLesson(lessonId: String) {
        viewModelScope.launch {
            repository.deleteLesson(lessonId)
            snack.value = "Lesson deleted"
        }
    }

    fun loadSampleLesson() {
        viewModelScope.launch {
            repository.seedSampleLesson()
            snack.value = "Sample lesson added! Tap Play to hear offline TTS."
        }
    }

    fun consumeSnack() {
        snack.value = null
    }

    companion object {
        fun factory(repository: LessonRepository): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return DashboardViewModel(repository) as T
                }
            }
    }
}
