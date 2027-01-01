package com.contextloop.feature.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.contextloop.core.model.AudioSettings
import com.contextloop.core.model.PlaybackController
import com.contextloop.core.model.PlaybackMode
import com.contextloop.core.model.PlaybackState
import com.contextloop.core.model.SettingsStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

data class PlayerUiState(
    val playback: PlaybackState = PlaybackState(),
    val audio: AudioSettings = AudioSettings(),
    val revealedSentenceId: String? = null
) {
    val isTranslationVisible: Boolean
        get() = playback.currentSentence != null && revealedSentenceId == playback.currentSentence.id
}

class PlayerViewModel(
    private val lessonId: String,
    private val playbackController: PlaybackController,
    private val settingsStore: SettingsStore
) : ViewModel() {

    private val revealedId = MutableStateFlow<String?>(null)

    val uiState: StateFlow<PlayerUiState> = combine(
        playbackController.state,
        settingsStore.settings,
        revealedId
    ) { pb, settings, revId ->
        val validRevId = if (revId == pb.currentSentence?.id) revId else null
        PlayerUiState(
            playback = pb,
            audio = settings.audio,
            revealedSentenceId = validRevId
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = PlayerUiState()
    )

    init {
        if (playbackController.state.value.activeLessonId != lessonId ||
            playbackController.state.value.queue.isEmpty()
        ) {
            playbackController.startLesson(lessonId)
        }
    }

    fun toggleTranslation() {
        val currentId = playbackController.state.value.currentSentence?.id ?: return
        revealedId.value = if (revealedId.value == currentId) null else currentId
    }

    fun togglePlayPause() = playbackController.togglePlayPause()
    fun next() {
        revealedId.value = null
        playbackController.next()
    }
    fun previous() {
        revealedId.value = null
        playbackController.previous()
    }
    fun setMode(mode: PlaybackMode) = playbackController.setMode(mode)
    fun updateSpeed(rate: Float) {
        settingsStore.updateAudioSettings(settingsStore.settings.value.audio.copy(speechRate = rate))
    }
    fun updatePauseMs(pauseMs: Long) {
        settingsStore.updateAudioSettings(settingsStore.settings.value.audio.copy(pauseBetweenSentencesMs = pauseMs))
    }
    fun clearError() = playbackController.clearError()

    companion object {
        fun factory(
            lessonId: String,
            playbackController: PlaybackController,
            settingsStore: SettingsStore
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return PlayerViewModel(lessonId, playbackController, settingsStore) as T
            }
        }
    }
}
