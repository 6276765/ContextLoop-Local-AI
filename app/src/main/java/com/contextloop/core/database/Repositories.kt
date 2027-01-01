package com.contextloop.core.database

import androidx.room.withTransaction
import com.contextloop.core.model.AppResult
import com.contextloop.core.model.Difficulty
import com.contextloop.core.model.GeneratedSentenceDraft
import com.contextloop.core.model.Lesson
import com.contextloop.core.model.LessonRepository
import com.contextloop.core.model.LessonSummary
import com.contextloop.core.model.Sentence
import com.contextloop.core.model.VocabularyItem
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.Locale
import java.util.UUID

class RoomLessonRepository(
    private val db: ContextLoopDatabase
) : LessonRepository {

    private val lessonDao = db.lessonDao()
    private val vocabDao = db.vocabularyDao()
    private val sentenceDao = db.sentenceDao()
    private val sessionDao = db.sessionLogDao()

    override fun observeLessonSummaries(): Flow<List<LessonSummary>> =
        lessonDao.observeSummaries().map { rows ->
            rows.map { row ->
                LessonSummary(
                    lesson = Lesson(
                        id = row.id,
                        name = row.name,
                        createdAt = row.createdAt,
                        lastActivityAt = row.lastActivityAt,
                        sortOrder = row.sortOrder
                    ),
                    vocabCount = row.vocabCount,
                    sentenceCount = row.sentenceCount,
                    unusedCount = row.unusedCount,
                    totalListeningMs = row.totalListeningMs
                )
            }
        }

    override fun observeLesson(lessonId: String): Flow<Lesson?> =
        lessonDao.observeById(lessonId).map { it?.toDomain() }

    override fun observeVocabulary(lessonId: String): Flow<List<VocabularyItem>> =
        vocabDao.observeByLesson(lessonId).map { list -> list.map { it.toDomain() } }

    override fun observeSentences(lessonId: String): Flow<List<Sentence>> =
        sentenceDao.observeByLesson(lessonId).map { list -> list.map { it.toDomain() } }

    override fun observeSentenceCountForVocab(vocabId: String): Flow<Int> =
        sentenceDao.observeCountForVocab(vocabId)

    override fun observeLastActiveLessonId(): Flow<String?> =
        lessonDao.observeLastActiveLessonId()

    override fun observeTotalListeningMs(): Flow<Long> =
        sessionDao.observeTotalListeningMs()

    override suspend fun getLesson(lessonId: String): Lesson? =
        lessonDao.getById(lessonId)?.toDomain()

    override suspend fun getVocabulary(lessonId: String): List<VocabularyItem> =
        vocabDao.getByLesson(lessonId).map { it.toDomain() }

    override suspend fun getSentences(lessonId: String): List<Sentence> =
        sentenceDao.getByLesson(lessonId).map { it.toDomain() }

    override suspend fun getUnusedCountForVocab(vocabId: String): Int =
        sentenceDao.countUnusedForVocab(vocabId)

    override suspend fun getExistingEnglishTexts(vocabId: String): List<String> =
        sentenceDao.getEnglishTextsForVocab(vocabId)

    override suspend fun createLesson(name: String): Lesson {
        val now = System.currentTimeMillis()
        val entity = LessonEntity(
            id = UUID.randomUUID().toString(),
            name = name.trim().ifBlank { "Untitled Lesson" },
            createdAt = now,
            lastActivityAt = now
        )
        lessonDao.insert(entity)
        return entity.toDomain()
    }

    override suspend fun renameLesson(lessonId: String, newName: String) {
        val clean = newName.trim()
        if (clean.isNotEmpty()) {
            lessonDao.rename(lessonId, clean, System.currentTimeMillis())
        }
    }

    override suspend fun duplicateLesson(lessonId: String): Lesson? = db.withTransaction {
        val source = lessonDao.getById(lessonId) ?: return@withTransaction null
        val now = System.currentTimeMillis()
        val newLessonId = UUID.randomUUID().toString()
        val copy = LessonEntity(
            id = newLessonId,
            name = "${source.name} (Copy)",
            createdAt = now,
            lastActivityAt = now,
            sortOrder = source.sortOrder + 1
        )
        lessonDao.insert(copy)

        val vocabMap = mutableMapOf<String, String>()
        val sourceVocabs = vocabDao.getByLesson(lessonId)
        val copiedVocabs = sourceVocabs.map { v ->
            val newId = UUID.randomUUID().toString()
            vocabMap[v.id] = newId
            v.copy(id = newId, lessonId = newLessonId, createdAt = now)
        }
        vocabDao.insertAll(copiedVocabs)

        val sourceSentences = sentenceDao.getByLesson(lessonId)
        val copiedSentences = sourceSentences.mapNotNull { s ->
            val newVocabId = vocabMap[s.vocabularyId] ?: return@mapNotNull null
            s.copy(
                id = UUID.randomUUID().toString(),
                lessonId = newLessonId,
                vocabularyId = newVocabId,
                shownCount = 0,
                lastPlayedAt = null,
                createdAt = now
            )
        }
        sentenceDao.insertAll(copiedSentences)
        copy.toDomain()
    }

    override suspend fun deleteLesson(lessonId: String) {
        lessonDao.deleteById(lessonId)
    }

    override suspend fun touchLessonActivity(lessonId: String) {
        lessonDao.touch(lessonId, System.currentTimeMillis())
    }

    override suspend fun addVocabulary(
        lessonId: String,
        term: String,
        optionalMeaning: String
    ): AppResult<VocabularyItem> {
        val cleanTerm = term.trim().replace(Regex("\\s+"), " ")
        if (cleanTerm.isBlank()) {
            return AppResult.Failure("Word or phrase cannot be empty.")
        }
        val normalized = normalizeTerm(cleanTerm)
        val existing = vocabDao.findByNormalized(lessonId, normalized)
        if (existing != null) {
            return AppResult.Failure("\"$cleanTerm\" already exists in this lesson.")
        }
        val nextOrder = vocabDao.maxSortOrder(lessonId) + 1
        val entity = VocabularyEntity(
            id = UUID.randomUUID().toString(),
            lessonId = lessonId,
            term = cleanTerm,
            normalizedTerm = normalized,
            optionalMeaning = optionalMeaning.trim(),
            sortOrder = nextOrder,
            createdAt = System.currentTimeMillis()
        )
        vocabDao.insert(entity)
        lessonDao.touch(lessonId, System.currentTimeMillis())
        return AppResult.Success(entity.toDomain())
    }

    override suspend fun importVocabularyBulk(lessonId: String, rawText: String): Pair<Int, Int> {
        var added = 0
        var skipped = 0
        val lines = rawText.lines()
            .flatMap { line ->
                if (line.contains("-") || line.contains("—") || line.contains(":")) listOf(line)
                else line.split(",", ";")
            }
        for (raw in lines) {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) continue
            val parts = trimmed.split(Regex("\\s*[:—-]\\s*"), limit = 2)
            val term = parts[0].trim()
            val meaning = parts.getOrNull(1)?.trim().orEmpty()
            if (term.isEmpty()) continue
            when (addVocabulary(lessonId, term, meaning)) {
                is AppResult.Success -> added++
                is AppResult.Failure -> skipped++
            }
        }
        return added to skipped
    }

    override suspend fun updateVocabulary(item: VocabularyItem) {
        val clean = item.term.trim().replace(Regex("\\s+"), " ")
        vocabDao.update(
            VocabularyEntity(
                id = item.id,
                lessonId = item.lessonId,
                term = clean,
                normalizedTerm = normalizeTerm(clean),
                optionalMeaning = item.optionalMeaning.trim(),
                sortOrder = item.sortOrder,
                createdAt = item.createdAt
            )
        )
    }

    override suspend fun deleteVocabulary(vocabId: String) {
        vocabDao.deleteById(vocabId)
    }

    override suspend fun moveVocabulary(lessonId: String, orderedIds: List<String>) {
        db.withTransaction {
            orderedIds.forEachIndexed { index, id ->
                vocabDao.updateSortOrder(id, index)
            }
        }
    }

    override suspend fun addManualSentence(
        lessonId: String,
        vocabId: String,
        targetTerm: String,
        englishText: String,
        persianTranslation: String
    ): AppResult<Sentence> {
        val en = englishText.trim()
        if (en.length < 4) return AppResult.Failure("Sentence is too short.")
        val entity = SentenceEntity(
            id = UUID.randomUUID().toString(),
            lessonId = lessonId,
            vocabularyId = vocabId,
            targetTerm = targetTerm,
            englishText = en,
            persianTranslation = persianTranslation.trim(),
            usageCategory = "Manual",
            difficulty = Difficulty.MEDIUM.name,
            grammarStructure = "Custom",
            source = "MANUAL",
            shownCount = 0,
            lastPlayedAt = null,
            createdAt = System.currentTimeMillis()
        )
        sentenceDao.insert(entity)
        lessonDao.touch(lessonId, System.currentTimeMillis())
        return AppResult.Success(entity.toDomain())
    }

    override suspend fun saveGeneratedSentences(
        lessonId: String,
        vocabId: String,
        drafts: List<GeneratedSentenceDraft>
    ): Int {
        if (drafts.isEmpty()) return 0
        val now = System.currentTimeMillis()
        val entities = drafts.mapIndexed { idx, draft ->
            SentenceEntity(
                id = UUID.randomUUID().toString(),
                lessonId = lessonId,
                vocabularyId = vocabId,
                targetTerm = draft.targetTerm,
                englishText = draft.englishText.trim(),
                persianTranslation = draft.persianTranslation.trim(),
                usageCategory = draft.usageCategory.ifBlank { "General" },
                difficulty = draft.difficulty.name,
                grammarStructure = draft.grammarStructure.ifBlank { "Simple" },
                source = "AI",
                shownCount = 0,
                lastPlayedAt = null,
                createdAt = now + idx
            )
        }
        sentenceDao.insertAll(entities)
        lessonDao.touch(lessonId, now)
        return entities.size
    }

    override suspend fun deleteSentence(sentenceId: String) {
        sentenceDao.deleteById(sentenceId)
    }

    override suspend fun markSentencePlayed(sentenceId: String, lessonId: String) {
        val now = System.currentTimeMillis()
        sentenceDao.markPlayed(sentenceId, now)
        lessonDao.touch(lessonId, now)
    }

    override suspend fun resetSentenceProgress(lessonId: String) {
        sentenceDao.resetProgress(lessonId)
    }

    override suspend fun recordListeningTime(lessonId: String, durationMs: Long) {
        if (durationMs <= 0L) return
        sessionDao.insert(
            SessionLogEntity(
                id = UUID.randomUUID().toString(),
                lessonId = lessonId,
                durationMs = durationMs,
                recordedAt = System.currentTimeMillis()
            )
        )
    }

    override suspend fun seedSampleLesson(): Lesson = db.withTransaction {
        val lesson = createLesson("Everyday English")
        val game = (addVocabulary(lesson.id, "GAME", "بازی، رقابت، نقشه") as AppResult.Success).data
        val run = (addVocabulary(lesson.id, "RUN", "دویدن، اداره کردن، اجرا شدن") as AppResult.Success).data
        val breakWord = (addVocabulary(lesson.id, "BREAK", "شکستن، استراحت، فرصت") as AppResult.Success).data

        val sampleDrafts = listOf(
            game.id to GeneratedSentenceDraft("GAME", "I downloaded a new game last night, and I already lost track of time.", "دیشب یک بازی جدید دانلود کردم و کاملاً گذر زمان را فراموش کردم.", "Video Games", Difficulty.EASY, "Past Simple + Compound"),
            game.id to GeneratedSentenceDraft("GAME", "She introduced me to a board game that requires real strategy.", "او من را با یک بازی رومیزی آشنا کرد که به استراتژی واقعی نیاز دارد.", "Board Games", Difficulty.MEDIUM, "Relative Clause"),
            game.id to GeneratedSentenceDraft("GAME", "Starting a business with no plan is a dangerous game.", "شروع کردن کسب‌وکار بدون برنامه یک بازی خطرناک است.", "Figurative", Difficulty.MEDIUM, "Gerund Subject"),
            game.id to GeneratedSentenceDraft("GAME", "Are you still in the game, or are you dropping out?", "هنوز توی بازی هستی یا می‌خواهی انصراف بدهی؟", "Idiom", Difficulty.HARD, "Question + Phrasal Verb"),
            game.id to GeneratedSentenceDraft("GAME", "They stopped the game early because the rain turned the field muddy.", "آن‌ها بازی را زودتر متوقف کردند چون باران زمین را گِلی کرد.", "Sports", Difficulty.EASY, "Because Clause"),
            run.id to GeneratedSentenceDraft("RUN", "He used to run five kilometers every morning before work.", "او قبلاً هر صبح قبل از کار پنج کیلومتر می‌دوید.", "Physical", Difficulty.EASY, "Used To"),
            run.id to GeneratedSentenceDraft("RUN", "My sister runs a small bakery near the station.", "خواهرم یک نانوایی کوچک نزدیک ایستگاه اداره می‌کند.", "Business", Difficulty.MEDIUM, "Present Simple"),
            run.id to GeneratedSentenceDraft("RUN", "This app runs surprisingly smoothly even on older phones.", "این اپلیکیشن حتی روی گوشی‌های قدیمی به‌طرز غافلگیرکننده‌ای روان اجرا می‌شود.", "Technology", Difficulty.MEDIUM, "Adverbial"),
            run.id to GeneratedSentenceDraft("RUN", "We ran out of coffee right before the guests arrived.", "درست قبل از رسیدن مهمان‌ها قهوه تمام کردیم.", "Phrasal Verb", Difficulty.HARD, "Time Clause"),
            breakWord.id to GeneratedSentenceDraft("BREAK", "Let's take a ten-minute break and stretch our legs.", "بیایید یک استراحت ده دقیقه‌ای بکنیم و کمی راه برویم.", "Rest", Difficulty.EASY, "Let's Imperative"),
            breakWord.id to GeneratedSentenceDraft("BREAK", "She finally got her big break after years of auditions.", "او بعد از سال‌ها تست دادن بالاخره فرصت بزرگش را به دست آورد.", "Idiom", Difficulty.HARD, "Past Simple"),
            breakWord.id to GeneratedSentenceDraft("BREAK", "Could you break a twenty-dollar bill for me?", "می‌توانی یک اسکناس بیست‌دلاری برای من خرد کنی؟", "Money", Difficulty.MEDIUM, "Polite Request")
        )

        val now = System.currentTimeMillis()
        sentenceDao.insertAll(
            sampleDrafts.mapIndexed { idx, (vocabId, d) ->
                SentenceEntity(
                    id = UUID.randomUUID().toString(),
                    lessonId = lesson.id,
                    vocabularyId = vocabId,
                    targetTerm = d.targetTerm,
                    englishText = d.englishText,
                    persianTranslation = d.persianTranslation,
                    usageCategory = d.usageCategory,
                    difficulty = d.difficulty.name,
                    grammarStructure = d.grammarStructure,
                    source = "SAMPLE",
                    shownCount = 0,
                    lastPlayedAt = null,
                    createdAt = now + idx
                )
            }
        )
        lesson
    }

    private fun LessonEntity.toDomain() = Lesson(
        id = id,
        name = name,
        createdAt = createdAt,
        lastActivityAt = lastActivityAt,
        sortOrder = sortOrder
    )

    private fun VocabularyEntity.toDomain() = VocabularyItem(
        id = id,
        lessonId = lessonId,
        term = term,
        normalizedTerm = normalizedTerm,
        optionalMeaning = optionalMeaning,
        sortOrder = sortOrder,
        createdAt = createdAt
    )

    private fun SentenceEntity.toDomain() = Sentence(
        id = id,
        lessonId = lessonId,
        vocabularyId = vocabularyId,
        targetTerm = targetTerm,
        englishText = englishText,
        persianTranslation = persianTranslation,
        usageCategory = usageCategory,
        difficulty = runCatching { Difficulty.valueOf(difficulty) }.getOrDefault(Difficulty.MEDIUM),
        grammarStructure = grammarStructure,
        source = source,
        shownCount = shownCount,
        lastPlayedAt = lastPlayedAt,
        createdAt = createdAt
    )

    companion object {
        fun normalizeTerm(term: String): String =
            term.trim().replace(Regex("\\s+"), " ").lowercase(Locale.ROOT)
    }
}
