package com.contextloop.core.validator

import com.contextloop.core.model.GeneratedSentenceDraft
import com.contextloop.core.model.SentenceValidator
import com.contextloop.core.model.ValidationResult
import java.util.Locale

class SentenceValidatorImpl : SentenceValidator {

    private val stopWords = setOf(
        "i", "you", "he", "she", "it", "we", "they", "me", "him", "her", "us", "them",
        "my", "your", "his", "our", "their", "a", "an", "the", "is", "am", "are", "was",
        "were", "be", "been", "to", "of", "in", "on", "at", "for", "with", "that", "this"
    )

    private val persianRegex = Regex("[\u0600-\u06FF]")

    override fun validateBatch(
        term: String,
        drafts: List<GeneratedSentenceDraft>,
        existingEnglishTexts: List<String>
    ): ValidationResult {
        val accepted = mutableListOf<GeneratedSentenceDraft>()
        val rejected = mutableListOf<String>()

        val seenNormalized = existingEnglishTexts.map { normalizeSentence(it) }.toMutableSet()
        val seenTokenSets = existingEnglishTexts.map { contentTokens(it) }.toMutableList()

        for (draft in drafts) {
            val en = draft.englishText.trim()
            val fa = draft.persianTranslation.trim()

            if (en.length < 10 || en.length > 220) {
                rejected.add("Length out of range: $en")
                continue
            }
            val words = en.split(Regex("\\s+"))
            if (words.size < 4 || words.size > 32) {
                rejected.add("Word count out of range: $en")
                continue
            }
            if (!containsTargetTerm(en, term)) {
                rejected.add("Missing target term \"$term\": $en")
                continue
            }
            if (!persianRegex.containsMatchIn(fa)) {
                rejected.add("Missing Persian translation: $en")
                continue
            }
            val norm = normalizeSentence(en)
            if (norm in seenNormalized) {
                rejected.add("Exact duplicate: $en")
                continue
            }
            val tokens = contentTokens(en)
            val isNearDuplicate = seenTokenSets.any { existing -> jaccard(existing, tokens) >= 0.72 }
            if (isNearDuplicate) {
                rejected.add("Near duplicate (too similar): $en")
                continue
            }

            seenNormalized.add(norm)
            seenTokenSets.add(tokens)
            accepted.add(
                draft.copy(
                    targetTerm = term,
                    englishText = en,
                    persianTranslation = fa,
                    usageCategory = draft.usageCategory.trim().ifBlank { "General" },
                    grammarStructure = draft.grammarStructure.trim().ifBlank { "General" }
                )
            )
        }

        return ValidationResult(accepted = accepted, rejectedReasons = rejected)
    }

    private fun containsTargetTerm(sentence: String, term: String): Boolean {
        val lowerSentence = sentence.lowercase(Locale.ROOT)
        val lowerTerm = term.trim().lowercase(Locale.ROOT)
        if (lowerTerm.isEmpty()) return false
        if (lowerTerm.contains(" ")) {
            return lowerSentence.contains(lowerTerm)
        }
        val escaped = Regex.escape(lowerTerm)
        val suffixRegex = Regex("\\b$escaped(s|es|ed|ing|d|er|est)?\\b")
        if (suffixRegex.containsMatchIn(lowerSentence)) return true
        // Common irregular verb check for starter learning words
        val irregulars = IRREGULAR_FORMS[lowerTerm].orEmpty()
        return irregulars.any { form -> Regex("\\b${Regex.escape(form)}\\b").containsMatchIn(lowerSentence) }
    }

    private fun normalizeSentence(text: String): String =
        text.lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

    private fun contentTokens(text: String): Set<String> =
        normalizeSentence(text)
            .split(" ")
            .filter { it.length > 1 && it !in stopWords }
            .toSet()

    private fun jaccard(a: Set<String>, b: Set<String>): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val intersection = a.intersect(b).size.toDouble()
        val union = a.union(b).size.toDouble()
        return if (union == 0.0) 0.0 else intersection / union
    }

    companion object {
        private val IRREGULAR_FORMS = mapOf(
            "run" to listOf("ran"),
            "break" to listOf("broke", "broken"),
            "go" to listOf("went", "gone"),
            "take" to listOf("took", "taken"),
            "make" to listOf("made"),
            "get" to listOf("got", "gotten"),
            "give" to listOf("gave", "given"),
            "see" to listOf("saw", "seen"),
            "come" to listOf("came"),
            "write" to listOf("wrote", "written"),
            "speak" to listOf("spoke", "spoken"),
            "keep" to listOf("kept"),
            "hold" to listOf("held"),
            "bring" to listOf("brought"),
            "buy" to listOf("bought"),
            "think" to listOf("thought"),
            "feel" to listOf("felt"),
            "find" to listOf("found"),
            "leave" to listOf("left"),
            "lose" to listOf("lost"),
            "win" to listOf("won"),
            "set" to listOf("set"),
            "put" to listOf("put")
        )
    }
}
