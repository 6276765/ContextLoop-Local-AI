package com.contextloop.core.playback

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.contextloop.ContextLoopApp
import com.contextloop.core.model.AppResult

class ReplenishWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val lessonId = inputData.getString(KEY_LESSON_ID) ?: return Result.failure()
        val vocabId = inputData.getString(KEY_VOCAB_ID) ?: return Result.failure()

        val container = (applicationContext as ContextLoopApp).container
        val settings = container.settingsStore.settings.value
        if (!settings.content.autoReplenishEnabled || !settings.ai.isConfigured) {
            return Result.success()
        }

        val unused = container.lessonRepository.getUnusedCountForVocab(vocabId)
        if (unused > settings.content.replenishThreshold) {
            return Result.success()
        }

        val vocab = container.lessonRepository.getVocabulary(lessonId)
            .firstOrNull { it.id == vocabId } ?: return Result.success()

        val existing = container.lessonRepository.getExistingEnglishTexts(vocabId)
        return when (
            val gen = container.aiProvider.generateSentences(
                config = settings.ai,
                term = vocab.term,
                optionalMeaning = vocab.optionalMeaning,
                count = settings.content.replenishBatchSize,
                existingSamples = existing
            )
        ) {
            is AppResult.Success -> {
                val validated = container.sentenceValidator.validateBatch(vocab.term, gen.data, existing)
                container.lessonRepository.saveGeneratedSentences(lessonId, vocabId, validated.accepted)
                Result.success()
            }
            is AppResult.Failure -> Result.retry()
        }
    }

    companion object {
        private const val KEY_LESSON_ID = "lesson_id"
        private const val KEY_VOCAB_ID = "vocab_id"

        fun enqueue(context: Context, lessonId: String, vocabId: String) {
            val req = OneTimeWorkRequestBuilder<ReplenishWorker>()
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build()
                )
                .setInputData(
                    workDataOf(
                        KEY_LESSON_ID to lessonId,
                        KEY_VOCAB_ID to vocabId
                    )
                )
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                "replenish_$vocabId",
                ExistingWorkPolicy.KEEP,
                req
            )
        }
    }
}
