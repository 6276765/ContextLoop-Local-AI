package com.contextloop.core.scheduler

import com.contextloop.core.model.Difficulty
import com.contextloop.core.model.PlaybackMode
import com.contextloop.core.model.PlaybackScheduler
import com.contextloop.core.model.Sentence
import kotlin.random.Random

class SmartSchedulerImpl : PlaybackScheduler {

    override fun buildQueue(sentences: List<Sentence>, mode: PlaybackMode): List<Sentence> {
        if (sentences.size <= 1) return sentences
        return when (mode) {
            PlaybackMode.ORIGINAL -> sentences.sortedBy { it.createdAt }
            PlaybackMode.ALPHABETICAL -> sentences.sortedWith(
                compareBy({ it.targetTerm.lowercase() }, { it.englishText.lowercase() })
            )
            PlaybackMode.LENGTH -> sentences.sortedBy { it.englishText.length }
            PlaybackMode.RANDOM_CYCLE -> {
                val unused = sentences.filter { it.shownCount == 0 }.shuffled(Random.Default)
                val used = sentences.filter { it.shownCount > 0 }.shuffled(Random.Default)
                unused + used
            }
            PlaybackMode.DIFFICULTY -> sentences.sortedWith(
                compareBy(
                    {
                        when (it.difficulty) {
                            Difficulty.EASY -> 0
                            Difficulty.MEDIUM -> 1
                            Difficulty.HARD -> 2
                        }
                    },
                    { it.shownCount }
                )
            )
            PlaybackMode.USAGE_DIVERSITY -> interleaveByKey(sentences) { it.usageCategory.lowercase() }
            PlaybackMode.SMART_SHUFFLE -> smartShuffle(sentences)
        }
    }

    private fun smartShuffle(sentences: List<Sentence>): List<Sentence> {
        val remaining = sentences
            .sortedWith(compareBy<Sentence>({ it.shownCount }, { it.lastPlayedAt ?: 0L }))
            .toMutableList()
        val result = mutableListOf<Sentence>()

        while (remaining.isNotEmpty()) {
            val prev = result.lastOrNull()
            val minShown = remaining.minOf { it.shownCount }
            val tier = remaining.filter { it.shownCount <= minShown + 1 }

            val ideal = tier.filter {
                prev == null || (it.vocabularyId != prev.vocabularyId &&
                    !it.usageCategory.equals(prev.usageCategory, ignoreCase = true))
            }
            val diffVocab = tier.filter { prev == null || it.vocabularyId != prev.vocabularyId }
            val pool = when {
                ideal.isNotEmpty() -> ideal
                diffVocab.isNotEmpty() -> diffVocab
                tier.isNotEmpty() -> tier
                else -> remaining
            }

            val picked = pool[Random.nextInt(pool.size)]
            result.add(picked)
            remaining.remove(picked)
        }
        return result
    }

    private fun interleaveByKey(sentences: List<Sentence>, keySelector: (Sentence) -> String): List<Sentence> {
        val buckets = sentences.groupBy(keySelector)
            .mapValues { it.value.sortedBy { s -> s.shownCount }.toMutableList() }
            .toMutableMap()
        val result = mutableListOf<Sentence>()
        while (buckets.isNotEmpty()) {
            val keys = buckets.keys.shuffled(Random.Default)
            for (k in keys) {
                val list = buckets[k] ?: continue
                if (list.isNotEmpty()) {
                    result.add(list.removeAt(0))
                }
                if (list.isEmpty()) {
                    buckets.remove(k)
                }
            }
        }
        return result
    }
}
