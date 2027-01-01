package com.contextloop

import android.content.Context
import com.contextloop.core.ai.HybridAiProvider
import com.contextloop.core.ai.LocalModelManager
import com.contextloop.core.audio.AndroidTtsAudioEngine
import com.contextloop.core.database.ContextLoopDatabase
import com.contextloop.core.database.RoomLessonRepository
import com.contextloop.core.model.AiProvider
import com.contextloop.core.model.AudioEngine
import com.contextloop.core.model.LessonRepository
import com.contextloop.core.model.PlaybackScheduler
import com.contextloop.core.model.SentenceValidator
import com.contextloop.core.model.SettingsStore
import com.contextloop.core.playback.PlaybackManager
import com.contextloop.core.scheduler.SmartSchedulerImpl
import com.contextloop.core.security.KeystoreSettingsStore
import com.contextloop.core.validator.SentenceValidatorImpl

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val database: ContextLoopDatabase = ContextLoopDatabase.create(appContext)
    val lessonRepository: LessonRepository = RoomLessonRepository(database)
    val settingsStore: SettingsStore = KeystoreSettingsStore(appContext)
    val localModelManager: LocalModelManager = LocalModelManager(appContext)
    val aiProvider: AiProvider = HybridAiProvider(localModelManager, appContext.cacheDir.absolutePath)
    val sentenceValidator: SentenceValidator = SentenceValidatorImpl()
    val scheduler: PlaybackScheduler = SmartSchedulerImpl()
    val audioEngine: AudioEngine = AndroidTtsAudioEngine(appContext)
    val playbackManager: PlaybackManager = PlaybackManager(
        context = appContext,
        repository = lessonRepository,
        scheduler = scheduler,
        audioEngine = audioEngine,
        settingsStore = settingsStore
    )
}
