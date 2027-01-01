package com.contextloop.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.contextloop.core.model.AiProvider
import com.contextloop.core.model.AiProviderConfig
import com.contextloop.core.model.AppResult
import com.contextloop.core.model.AppSettings
import com.contextloop.core.model.AudioEngine
import com.contextloop.core.model.AudioSettings
import com.contextloop.core.model.ContentPolicy
import com.contextloop.core.model.SettingsStore
import com.contextloop.core.model.VoiceInfo
import com.contextloop.core.ai.LocalModelManager
import com.contextloop.core.ai.LocalModelDownloadState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SettingsUiState(
    val settings: AppSettings = AppSettings(),
    val availableVoices: List<VoiceInfo> = emptyList(),
    val isTestingAi: Boolean = false,
    val aiTestStatus: String? = null,
    val snackMessage: String? = null,
    val localModel: LocalModelDownloadState = LocalModelDownloadState()
)

class SettingsViewModel(
    private val settingsStore: SettingsStore,
    private val aiProvider: AiProvider,
    private val audioEngine: AudioEngine,
    private val localModelManager: LocalModelManager
) : ViewModel() {

    private val voices = MutableStateFlow<List<VoiceInfo>>(emptyList())
    private val testing = MutableStateFlow(false)
    private val testStatus = MutableStateFlow<String?>(null)
    private val snack = MutableStateFlow<String?>(null)

    private val baseUiState = combine(
        settingsStore.settings, voices, testing, testStatus, snack
    ) { s, v, t, status, msg ->
        SettingsUiState(
            settings = s, availableVoices = v, isTestingAi = t,
            aiTestStatus = status, snackMessage = msg,
            localModel = localModelManager.state.value
        )
    }

    val uiState: StateFlow<SettingsUiState> = combine(baseUiState, localModelManager.state) { base, model ->
        base.copy(localModel = model)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = SettingsUiState(localModel = localModelManager.state.value)
    )

    init {
        viewModelScope.launch {
            if (audioEngine.ensureReady()) {
                voices.value = audioEngine.getEnglishVoices()
            }
        }
    }

    fun saveAiConfig(baseUrl: String, apiKey: String, model: String, useLocalModel: Boolean) {
        settingsStore.updateAiConfig(AiProviderConfig(baseUrl, apiKey, model, useLocalModel))
        snack.value = if (useLocalModel) "On-device AI selected. No API key is required."
        else "Cloud AI settings saved securely (Android Keystore)."
    }

    fun testAiConnection(baseUrl: String, apiKey: String, model: String, useLocalModel: Boolean) {
        if (testing.value) return
        viewModelScope.launch {
            testing.value = true
            testStatus.value = "Testing connection..."
            val res = aiProvider.testConnection(AiProviderConfig(baseUrl, apiKey, model, useLocalModel))
            testing.value = false
            testStatus.value = when (res) {
                is AppResult.Success -> "Success: ${res.data}"
                is AppResult.Failure -> "Failed: ${res.message}"
            }
        }
    }

    fun downloadLocalModel() {
        if (localModelManager.state.value.isDownloading) return
        viewModelScope.launch {
            when (val result = localModelManager.download()) {
                is AppResult.Success -> snack.value = "Offline AI model downloaded successfully."
                is AppResult.Failure -> snack.value = "Model download failed: ${result.message}"
            }
        }
    }

    fun saveAudio(audio: AudioSettings) {
        settingsStore.updateAudioSettings(audio)
    }

    fun previewVoice() {
        viewModelScope.launch {
            audioEngine.speak(
                "ContextLoop helps you learn English words through real, natural sentences.",
                settingsStore.settings.value.audio
            )
        }
    }

    fun saveContentPolicy(policy: ContentPolicy) {
        settingsStore.updateContentPolicy(policy)
        snack.value = "Content policy updated"
    }

    fun consumeSnack() {
        snack.value = null
    }

    companion object {
        fun factory(
            settingsStore: SettingsStore,
            aiProvider: AiProvider,
            audioEngine: AudioEngine,
            localModelManager: LocalModelManager
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return SettingsViewModel(settingsStore, aiProvider, audioEngine, localModelManager) as T
            }
        }
    }
}
