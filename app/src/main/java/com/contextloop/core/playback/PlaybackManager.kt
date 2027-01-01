package com.contextloop.core.playback

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.PowerManager
import com.contextloop.core.model.AudioEngine
import com.contextloop.core.model.LessonRepository
import com.contextloop.core.model.PlaybackController
import com.contextloop.core.model.PlaybackMode
import com.contextloop.core.model.PlaybackScheduler
import com.contextloop.core.model.PlaybackState
import com.contextloop.core.model.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class PlaybackManager(
    private val context: Context,
    private val repository: LessonRepository,
    private val scheduler: PlaybackScheduler,
    private val audioEngine: AudioEngine,
    private val settingsStore: SettingsStore
) : PlaybackController {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(PlaybackState(playbackMode = settingsStore.settings.value.defaultPlaybackMode))
    override val state: StateFlow<PlaybackState> = _state.asStateFlow()

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
    private var wakeLock: PowerManager.WakeLock? = null
    private var playbackJob: Job? = null
    private var resumeAfterFocusLoss = false

    private val focusChangeListener = AudioManager.OnAudioFocusChangeListener { focus ->
        when (focus) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                resumeAfterFocusLoss = false
                pauseInternal()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                if (_state.value.isPlaying) {
                    resumeAfterFocusLoss = true
                    pauseInternal()
                }
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                if (resumeAfterFocusLoss) {
                    resumeAfterFocusLoss = false
                    resumeInternal()
                }
            }
        }
    }

    private val focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
        )
        .setOnAudioFocusChangeListener(focusChangeListener)
        .build()

    override fun startLesson(lessonId: String, mode: PlaybackMode?) {
        val chosenMode = mode ?: settingsStore.settings.value.defaultPlaybackMode
        scope.launch {
            _state.update { it.copy(isPreparing = true, errorMessage = null, playbackMode = chosenMode) }
            val lesson = repository.getLesson(lessonId)
            val sentences = repository.getSentences(lessonId)
            if (lesson == null) {
                _state.update { it.copy(isPreparing = false, errorMessage = "Lesson not found.") }
                return@launch
            }
            if (sentences.isEmpty()) {
                _state.update {
                    it.copy(
                        activeLessonId = lesson.id,
                        activeLessonName = lesson.name,
                        queue = emptyList(),
                        currentSentence = null,
                        isPreparing = false,
                        isPlaying = false,
                        errorMessage = "This lesson has no sentences yet. Add words and generate or add sentences first."
                    )
                }
                return@launch
            }
            val queue = scheduler.buildQueue(sentences, chosenMode)
            _state.value = PlaybackState(
                activeLessonId = lesson.id,
                activeLessonName = lesson.name,
                queue = queue,
                currentIndex = 0,
                currentSentence = queue.first(),
                isPlaying = false,
                isPreparing = false,
                playbackMode = chosenMode
            )
            repository.touchLessonActivity(lesson.id)
            resumeInternal()
        }
    }

    override fun togglePlayPause() {
        val current = _state.value
        if (current.isPlaying) {
            pauseInternal()
        } else if (current.queue.isNotEmpty()) {
            resumeInternal()
        } else if (current.activeLessonId != null) {
            startLesson(current.activeLessonId, current.playbackMode)
        }
    }

    override fun next() {
        val s = _state.value
        if (s.queue.isEmpty()) return
        val nextIdx = (s.currentIndex + 1) % s.queue.size
        jumpToIndex(nextIdx, keepPlaying = s.isPlaying)
    }

    override fun previous() {
        val s = _state.value
        if (s.queue.isEmpty()) return
        val prevIdx = if (s.currentIndex - 1 < 0) s.queue.lastIndex else s.currentIndex - 1
        jumpToIndex(prevIdx, keepPlaying = s.isPlaying)
    }

    override fun setMode(mode: PlaybackMode) {
        settingsStore.updateDefaultPlaybackMode(mode)
        val lessonId = _state.value.activeLessonId
        if (lessonId == null) {
            _state.update { it.copy(playbackMode = mode) }
            return
        }
        val wasPlaying = _state.value.isPlaying
        scope.launch {
            val sentences = repository.getSentences(lessonId)
            val newQueue = scheduler.buildQueue(sentences, mode)
            _state.update {
                it.copy(
                    playbackMode = mode,
                    queue = newQueue,
                    currentIndex = 0,
                    currentSentence = newQueue.firstOrNull()
                )
            }
            if (wasPlaying && newQueue.isNotEmpty()) {
                restartLoop()
            }
        }
    }

    override fun stop() {
        playbackJob?.cancel()
        playbackJob = null
        audioEngine.stop()
        releaseFocusAndWakeLock()
        _state.update { it.copy(isPlaying = false, isPausedBetweenSentences = false) }
        ContextLoopPlaybackService.stop(context)
    }

    override fun clearError() {
        _state.update { it.copy(errorMessage = null) }
    }

    private fun jumpToIndex(index: Int, keepPlaying: Boolean) {
        playbackJob?.cancel()
        audioEngine.stop()
        _state.update {
            it.copy(
                currentIndex = index,
                currentSentence = it.queue.getOrNull(index),
                isPausedBetweenSentences = false
            )
        }
        if (keepPlaying) {
            restartLoop()
        }
    }

    private fun pauseInternal() {
        playbackJob?.cancel()
        playbackJob = null
        audioEngine.stop()
        releaseFocusAndWakeLock()
        _state.update { it.copy(isPlaying = false, isPausedBetweenSentences = false) }
    }

    private fun resumeInternal() {
        val s = _state.value
        if (s.queue.isEmpty() || s.activeLessonId == null) return
        val focusGranted = audioManager.requestAudioFocus(focusRequest) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        if (!focusGranted) {
            _state.update { it.copy(errorMessage = "Could not gain audio focus.") }
            return
        }
        acquireWakeLock()
        _state.update { it.copy(isPlaying = true, errorMessage = null) }
        ContextLoopPlaybackService.start(context)
        restartLoop()
    }

    private fun restartLoop() {
        playbackJob?.cancel()
        playbackJob = scope.launch {
            val ready = audioEngine.ensureReady()
            if (!ready) {
                _state.update {
                    it.copy(
                        isPlaying = false,
                        errorMessage = "Text-to-Speech engine failed to initialize. Install Google Speech Services on your device."
                    )
                }
                releaseFocusAndWakeLock()
                return@launch
            }

            while (isActive && _state.value.isPlaying) {
                val snapshot = _state.value
                val sentence = snapshot.currentSentence ?: break
                val lessonId = snapshot.activeLessonId ?: break
                val startedAt = System.currentTimeMillis()

                _state.update { it.copy(isPausedBetweenSentences = false) }
                val audioSettings = settingsStore.settings.value.audio
                val spoke = audioEngine.speak(sentence.englishText, audioSettings)
                if (!isActive || !_state.value.isPlaying) break

                val elapsed = (System.currentTimeMillis() - startedAt).coerceAtLeast(0L)
                if (spoke) {
                    repository.markSentencePlayed(sentence.id, lessonId)
                    repository.recordListeningTime(lessonId, elapsed)
                    checkReplenish(lessonId, sentence.vocabularyId)
                }

                _state.update { it.copy(isPausedBetweenSentences = true) }
                delay(audioSettings.pauseBetweenSentencesMs)
                if (!isActive || !_state.value.isPlaying) break

                val after = _state.value
                val nextIdx = (after.currentIndex + 1) % after.queue.size
                if (nextIdx == 0) {
                    // Refresh queue smoothly for a new intelligent cycle
                    val fresh = repository.getSentences(lessonId)
                    val newQueue = scheduler.buildQueue(fresh, after.playbackMode)
                    _state.update {
                        it.copy(
                            queue = newQueue,
                            currentIndex = 0,
                            currentSentence = newQueue.firstOrNull(),
                            isPausedBetweenSentences = false
                        )
                    }
                } else {
                    _state.update {
                        it.copy(
                            currentIndex = nextIdx,
                            currentSentence = after.queue.getOrNull(nextIdx),
                            isPausedBetweenSentences = false
                        )
                    }
                }
            }
        }
    }

    private suspend fun checkReplenish(lessonId: String, vocabId: String) {
        val cfg = settingsStore.settings.value
        if (!cfg.content.autoReplenishEnabled || !cfg.ai.isConfigured) return
        val unused = repository.getUnusedCountForVocab(vocabId)
        if (unused <= cfg.content.replenishThreshold) {
            ReplenishWorker.enqueue(context, lessonId, vocabId)
        }
    }

    private fun acquireWakeLock() {
        if (wakeLock == null) {
            wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ContextLoop:Playback")
                .apply { setReferenceCounted(false) }
        }
        runCatching {
            if (wakeLock?.isHeld == false) {
                wakeLock?.acquire(4 * 60 * 60 * 1000L)
            }
        }
    }

    private fun releaseFocusAndWakeLock() {
        runCatching { audioManager.abandonAudioFocusRequest(focusRequest) }
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
    }
}
