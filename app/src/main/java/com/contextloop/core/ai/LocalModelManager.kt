package com.contextloop.core.ai

import android.content.Context
import com.contextloop.core.model.AppResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

/** Downloads the public Apache-2.0 Qwen3 0.6B LiteRT-LM model once. The model is never bundled in the APK. */
data class LocalModelDownloadState(
    val isDownloaded: Boolean = false,
    val isDownloading: Boolean = false,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 343_932_928L,
    val message: String = "Model not downloaded"
) {
    val progressPercent: Int
        get() = if (totalBytes <= 0L) 0 else ((downloadedBytes * 100L) / totalBytes).toInt().coerceIn(0, 100)
}

class LocalModelManager(context: Context) {
    companion object {
        const val MODEL_NAME = "Qwen3-0.6B_dynamic_wi4b32_afp32.litertlm"
        const val MODEL_SIZE_LABEL = "about 328 MB"
        private const val MODEL_URL =
            "https://huggingface.co/litert-community/Qwen3-0.6B/resolve/main/Qwen3-0.6B_dynamic_wi4b32_afp32.litertlm"
        // Guard against accidentally treating an HTML error page or interrupted download as a model.
        private const val MIN_VALID_BYTES = 250L * 1024L * 1024L
    }

    private val appContext = context.applicationContext
    private val modelDirectory = File(appContext.filesDir, "local_ai_models").apply { mkdirs() }
    val modelFile: File = File(modelDirectory, MODEL_NAME)
    private val partialFile = File(modelDirectory, "$MODEL_NAME.part")
    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val _state = MutableStateFlow(
        if (hasModel()) LocalModelDownloadState(
            isDownloaded = true,
            downloadedBytes = modelFile.length(),
            totalBytes = modelFile.length(),
            message = "Offline AI model is ready"
        ) else LocalModelDownloadState()
    )
    val state: StateFlow<LocalModelDownloadState> = _state.asStateFlow()

    fun hasModel(): Boolean = modelFile.isFile && modelFile.length() >= MIN_VALID_BYTES

    suspend fun download(): AppResult<String> = withContext(Dispatchers.IO) {
        if (hasModel()) {
            _state.value = LocalModelDownloadState(
                isDownloaded = true,
                downloadedBytes = modelFile.length(),
                totalBytes = modelFile.length(),
                message = "Offline AI model is ready"
            )
            return@withContext AppResult.Success(modelFile.absolutePath)
        }

        _state.value = LocalModelDownloadState(
            isDownloading = true,
            downloadedBytes = 0L,
            totalBytes = 343_932_928L,
            message = "Connecting to Hugging Face…"
        )
        partialFile.delete()

        try {
            val request = Request.Builder()
                .url(MODEL_URL)
                .header("User-Agent", "ContextLoop-Android/1.1")
                .get()
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IllegalStateException("Model download failed: HTTP ${response.code}. Please retry or check your connection.")
                }
                val body = response.body ?: throw IllegalStateException("The model server returned an empty response.")
                val total = body.contentLength().takeIf { it > 0L } ?: 343_932_928L
                _state.value = _state.value.copy(totalBytes = total, message = "Downloading offline AI model…")

                body.byteStream().use { input ->
                    FileOutputStream(partialFile).buffered().use { output ->
                        val buffer = ByteArray(1024 * 1024)
                        var downloaded = 0L
                        var lastPublish = 0L
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            val now = System.currentTimeMillis()
                            if (now - lastPublish >= 350L) {
                                _state.value = _state.value.copy(
                                    downloadedBytes = downloaded,
                                    totalBytes = total,
                                    message = "Downloading offline AI model… ${((downloaded * 100L) / total).toInt().coerceIn(0, 100)}%"
                                )
                                lastPublish = now
                            }
                        }
                        output.flush()
                    }
                }

                if (partialFile.length() < MIN_VALID_BYTES) {
                    throw IllegalStateException("The downloaded file is incomplete (${partialFile.length()} bytes). Please retry.")
                }
                if (modelFile.exists()) modelFile.delete()
                if (!partialFile.renameTo(modelFile)) {
                    partialFile.copyTo(modelFile, overwrite = true)
                    partialFile.delete()
                }
                _state.value = LocalModelDownloadState(
                    isDownloaded = true,
                    downloadedBytes = modelFile.length(),
                    totalBytes = modelFile.length(),
                    message = "Offline AI model is ready"
                )
                AppResult.Success(modelFile.absolutePath)
            }
        } catch (e: Exception) {
            partialFile.delete()
            val message = e.message ?: "Unknown download error"
            _state.value = LocalModelDownloadState(message = message)
            AppResult.Failure(message, e)
        }
    }
}
