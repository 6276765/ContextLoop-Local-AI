package com.contextloop.core.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.contextloop.core.model.AiProviderConfig
import com.contextloop.core.model.AppSettings
import com.contextloop.core.model.AudioSettings
import com.contextloop.core.model.ContentPolicy
import com.contextloop.core.model.PlaybackMode
import com.contextloop.core.model.SettingsStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class KeystoreSettingsStore(context: Context) : SettingsStore {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(loadSettings())
    override val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    override fun updateAiConfig(config: AiProviderConfig) {
        prefs.edit()
            .putString(KEY_AI_BASE_URL, config.baseUrl.trim())
            .putString(KEY_AI_MODEL, config.model.trim())
            .putBoolean(KEY_AI_USE_LOCAL, config.useLocalModel)
            .putString(KEY_AI_API_KEY_ENC, encrypt(config.apiKey.trim()))
            .apply()
        _settings.value = _settings.value.copy(ai = config.copy(
            baseUrl = config.baseUrl.trim(),
            apiKey = config.apiKey.trim(),
            model = config.model.trim()
        ))
    }

    override fun updateAudioSettings(audio: AudioSettings) {
        val clamped = audio.copy(
            speechRate = audio.speechRate.coerceIn(0.5f, 1.8f),
            pitch = audio.pitch.coerceIn(0.6f, 1.5f),
            pauseBetweenSentencesMs = audio.pauseBetweenSentencesMs.coerceIn(300L, 10000L)
        )
        prefs.edit()
            .putFloat(KEY_SPEECH_RATE, clamped.speechRate)
            .putFloat(KEY_PITCH, clamped.pitch)
            .putLong(KEY_PAUSE_MS, clamped.pauseBetweenSentencesMs)
            .putString(KEY_VOICE_NAME, clamped.voiceName)
            .apply()
        _settings.value = _settings.value.copy(audio = clamped)
    }

    override fun updateContentPolicy(policy: ContentPolicy) {
        val clamped = policy.copy(
            initialSentencesPerWord = policy.initialSentencesPerWord.coerceIn(5, 60),
            replenishThreshold = policy.replenishThreshold.coerceIn(2, 20),
            replenishBatchSize = policy.replenishBatchSize.coerceIn(5, 40)
        )
        prefs.edit()
            .putInt(KEY_INITIAL_COUNT, clamped.initialSentencesPerWord)
            .putInt(KEY_REPLENISH_THRESHOLD, clamped.replenishThreshold)
            .putInt(KEY_REPLENISH_BATCH, clamped.replenishBatchSize)
            .putBoolean(KEY_AUTO_REPLENISH, clamped.autoReplenishEnabled)
            .apply()
        _settings.value = _settings.value.copy(content = clamped)
    }

    override fun updateDefaultPlaybackMode(mode: PlaybackMode) {
        prefs.edit().putString(KEY_PLAYBACK_MODE, mode.name).apply()
        _settings.value = _settings.value.copy(defaultPlaybackMode = mode)
    }

    private fun loadSettings(): AppSettings {
        val ai = AiProviderConfig(
            baseUrl = prefs.getString(KEY_AI_BASE_URL, "https://api.openai.com/v1") ?: "https://api.openai.com/v1",
            apiKey = decrypt(prefs.getString(KEY_AI_API_KEY_ENC, "").orEmpty()),
            model = prefs.getString(KEY_AI_MODEL, "gpt-4o-mini") ?: "gpt-4o-mini",
            useLocalModel = prefs.getBoolean(KEY_AI_USE_LOCAL, true)
        )
        val audio = AudioSettings(
            speechRate = prefs.getFloat(KEY_SPEECH_RATE, 0.95f),
            pitch = prefs.getFloat(KEY_PITCH, 1.0f),
            pauseBetweenSentencesMs = prefs.getLong(KEY_PAUSE_MS, 2000L),
            voiceName = prefs.getString(KEY_VOICE_NAME, "").orEmpty()
        )
        val content = ContentPolicy(
            initialSentencesPerWord = prefs.getInt(KEY_INITIAL_COUNT, 30),
            replenishThreshold = prefs.getInt(KEY_REPLENISH_THRESHOLD, 8),
            replenishBatchSize = prefs.getInt(KEY_REPLENISH_BATCH, 15),
            autoReplenishEnabled = prefs.getBoolean(KEY_AUTO_REPLENISH, true)
        )
        val mode = runCatching {
            PlaybackMode.valueOf(prefs.getString(KEY_PLAYBACK_MODE, PlaybackMode.SMART_SHUFFLE.name).orEmpty())
        }.getOrDefault(PlaybackMode.SMART_SHUFFLE)

        return AppSettings(ai = ai, audio = audio, content = content, defaultPlaybackMode = mode)
    }

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = ks.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        gen.init(spec)
        return gen.generateKey()
    }

    private fun encrypt(plainText: String): String {
        if (plainText.isEmpty()) return ""
        return runCatching {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
            val iv = cipher.iv
            val encrypted = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
            val combined = ByteArray(iv.size + encrypted.size)
            System.arraycopy(iv, 0, combined, 0, iv.size)
            System.arraycopy(encrypted, 0, combined, iv.size, encrypted.size)
            Base64.encodeToString(combined, Base64.NO_WRAP)
        }.getOrDefault("")
    }

    private fun decrypt(encoded: String): String {
        if (encoded.isEmpty()) return ""
        return runCatching {
            val combined = Base64.decode(encoded, Base64.NO_WRAP)
            if (combined.size <= 12) return ""
            val iv = combined.copyOfRange(0, 12)
            val cipherText = combined.copyOfRange(12, combined.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(cipherText), Charsets.UTF_8)
        }.getOrDefault("")
    }

    companion object {
        private const val PREFS_NAME = "contextloop_secure_prefs"
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val KEY_ALIAS = "contextloop_api_key_aes256"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"

        private const val KEY_AI_BASE_URL = "ai_base_url"
        private const val KEY_AI_MODEL = "ai_model"
        private const val KEY_AI_API_KEY_ENC = "ai_api_key_enc"
        private const val KEY_AI_USE_LOCAL = "ai_use_local_model"
        private const val KEY_SPEECH_RATE = "speech_rate"
        private const val KEY_PITCH = "pitch"
        private const val KEY_PAUSE_MS = "pause_ms"
        private const val KEY_VOICE_NAME = "voice_name"
        private const val KEY_INITIAL_COUNT = "initial_count"
        private const val KEY_REPLENISH_THRESHOLD = "replenish_threshold"
        private const val KEY_REPLENISH_BATCH = "replenish_batch"
        private const val KEY_AUTO_REPLENISH = "auto_replenish"
        private const val KEY_PLAYBACK_MODE = "playback_mode"
    }
}
