package com.contextloop.core.audio

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.contextloop.core.model.AudioEngine
import com.contextloop.core.model.AudioSettings
import com.contextloop.core.model.VoiceInfo
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume

class AndroidTtsAudioEngine(
    private val context: Context
) : AudioEngine {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    private var initDeferred: CompletableDeferred<Boolean>? = null
    private val pendingUtterances = ConcurrentHashMap<String, CancellableContinuation<Boolean>>()

    override suspend fun ensureReady(): Boolean {
        val existing = initDeferred
        if (existing != null) {
            return existing.await()
        }
        val deferred = CompletableDeferred<Boolean>()
        initDeferred = deferred
        withContext(Dispatchers.Main) {
            tts = TextToSpeech(context.applicationContext) { status ->
                val ok = status == TextToSpeech.SUCCESS
                if (ok) {
                    val engine = tts
                    engine?.language = Locale.US
                    engine?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) = Unit

                        override fun onDone(utteranceId: String?) {
                            if (utteranceId != null) {
                                pendingUtterances.remove(utteranceId)?.resume(true)
                            }
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            if (utteranceId != null) {
                                pendingUtterances.remove(utteranceId)?.resume(false)
                            }
                        }

                        override fun onError(utteranceId: String?, errorCode: Int) {
                            if (utteranceId != null) {
                                pendingUtterances.remove(utteranceId)?.resume(false)
                            }
                        }
                    })
                }
                deferred.complete(ok)
            }
        }
        return deferred.await()
    }

    override fun getEnglishVoices(): List<VoiceInfo> {
        val engine = tts ?: return emptyList()
        return runCatching {
            engine.voices
                ?.filter { it.locale.language.equals("en", ignoreCase = true) }
                ?.sortedBy { "${it.locale.displayCountry}-${it.name}" }
                ?.map { v ->
                    val tag = v.locale.toLanguageTag()
                    val quality = if (v.isNetworkConnectionRequired) "Online" else "Offline"
                    VoiceInfo(
                        name = v.name,
                        label = "${v.locale.displayCountry.ifBlank { tag }} • $quality (${v.name.takeLast(10)})",
                        localeTag = tag
                    )
                }
                .orEmpty()
        }.getOrDefault(emptyList())
    }

    override suspend fun speak(text: String, settings: AudioSettings): Boolean {
        if (!ensureReady()) return false
        val engine = tts ?: return false

        return suspendCancellableCoroutine { cont ->
            val utteranceId = UUID.randomUUID().toString()
            pendingUtterances[utteranceId] = cont

            cont.invokeOnCancellation {
                pendingUtterances.remove(utteranceId)
                mainHandler.post { runCatching { engine.stop() } }
            }

            mainHandler.post {
                runCatching {
                    if (settings.voiceName.isNotBlank()) {
                        val selected = engine.voices?.firstOrNull { it.name == settings.voiceName }
                        if (selected != null) {
                            engine.voice = selected
                        }
                    } else {
                        engine.language = Locale.US
                    }
                    engine.setSpeechRate(settings.speechRate.coerceIn(0.5f, 1.8f))
                    engine.setPitch(settings.pitch.coerceIn(0.6f, 1.5f))
                    val result = engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
                    if (result != TextToSpeech.SUCCESS) {
                        pendingUtterances.remove(utteranceId)?.resume(false)
                    }
                }.onFailure {
                    pendingUtterances.remove(utteranceId)?.resume(false)
                }
            }
        }
    }

    override fun stop() {
        pendingUtterances.values.forEach { cont ->
            if (cont.isActive) cont.resume(false)
        }
        pendingUtterances.clear()
        mainHandler.post { runCatching { tts?.stop() } }
    }

    override fun shutdown() {
        stop()
        mainHandler.post {
            runCatching { tts?.shutdown() }
            tts = null
            initDeferred = null
        }
    }
}
