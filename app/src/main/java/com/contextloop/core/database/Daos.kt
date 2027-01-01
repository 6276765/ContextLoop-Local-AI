package com.contextloop.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface LessonDao {
    @Query(
        """
        SELECT l.id, l.name, l.created_at, l.last_activity_at, l.sort_order,
               (SELECT COUNT(*) FROM vocabulary_items v WHERE v.lesson_id = l.id) AS vocab_count,
               (SELECT COUNT(*) FROM sentences s WHERE s.lesson_id = l.id) AS sentence_count,
               (SELECT COUNT(*) FROM sentences s WHERE s.lesson_id = l.id AND s.shown_count = 0) AS unused_count,
               COALESCE((SELECT SUM(sl.duration_ms) FROM session_logs sl WHERE sl.lesson_id = l.id), 0) AS total_listening_ms
        FROM lessons l
        ORDER BY l.last_activity_at DESC, l.sort_order ASC
        """
    )
    fun observeSummaries(): Flow<List<LessonSummaryRow>>

    @Query("SELECT * FROM lessons WHERE id = :lessonId")
    fun observeById(lessonId: String): Flow<LessonEntity?>

    @Query("SELECT * FROM lessons WHERE id = :lessonId")
    suspend fun getById(lessonId: String): LessonEntity?

    @Query("SELECT id FROM lessons ORDER BY last_activity_at DESC LIMIT 1")
    fun observeLastActiveLessonId(): Flow<String?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(lesson: LessonEntity)

    @Query("UPDATE lessons SET name = :newName, last_activity_at = :timestamp WHERE id = :lessonId")
    suspend fun rename(lessonId: String, newName: String, timestamp: Long)

    @Query("UPDATE lessons SET last_activity_at = :timestamp WHERE id = :lessonId")
    suspend fun touch(lessonId: String, timestamp: Long)

    @Query("DELETE FROM lessons WHERE id = :lessonId")
    suspend fun deleteById(lessonId: String)
}

@Dao
interface VocabularyDao {
    @Query("SELECT * FROM vocabulary_items WHERE lesson_id = :lessonId ORDER BY sort_order ASC, created_at ASC")
    fun observeByLesson(lessonId: String): Flow<List<VocabularyEntity>>

    @Query("SELECT * FROM vocabulary_items WHERE lesson_id = :lessonId ORDER BY sort_order ASC, created_at ASC")
    suspend fun getByLesson(lessonId: String): List<VocabularyEntity>

    @Query("SELECT * FROM vocabulary_items WHERE lesson_id = :lessonId AND normalized_term = :normalized LIMIT 1")
    suspend fun findByNormalized(lessonId: String, normalized: String): VocabularyEntity?

    @Query("SELECT COALESCE(MAX(sort_order), -1) FROM vocabulary_items WHERE lesson_id = :lessonId")
    suspend fun maxSortOrder(lessonId: String): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(item: VocabularyEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(items: List<VocabularyEntity>)

    @Update
    suspend fun update(item: VocabularyEntity)

    @Query("UPDATE vocabulary_items SET sort_order = :order WHERE id = :id")
    suspend fun updateSortOrder(id: String, order: Int)

    @Query("DELETE FROM vocabulary_items WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface SentenceDao {
    @Query("SELECT * FROM sentences WHERE lesson_id = :lessonId ORDER BY created_at ASC")
    fun observeByLesson(lessonId: String): Flow<List<SentenceEntity>>

    @Query("SELECT * FROM sentences WHERE lesson_id = :lessonId ORDER BY created_at ASC")
    suspend fun getByLesson(lessonId: String): List<SentenceEntity>

    @Query("SELECT COUNT(*) FROM sentences WHERE vocabulary_id = :vocabId")
    fun observeCountForVocab(vocabId: String): Flow<Int>

    @Query("SELECT COUNT(*) FROM sentences WHERE vocabulary_id = :vocabId AND shown_count = 0")
    suspend fun countUnusedForVocab(vocabId: String): Int

    @Query("SELECT english_text FROM sentences WHERE vocabulary_id = :vocabId")
    suspend fun getEnglishTextsForVocab(vocabId: String): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(sentence: SentenceEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(sentences: List<SentenceEntity>)

    @Query("UPDATE sentences SET shown_count = shown_count + 1, last_played_at = :timestamp WHERE id = :sentenceId")
    suspend fun markPlayed(sentenceId: String, timestamp: Long)

    @Query("UPDATE sentences SET shown_count = 0 WHERE lesson_id = :lessonId")
    suspend fun resetProgress(lessonId: String)

    @Query("DELETE FROM sentences WHERE id = :sentenceId")
    suspend fun deleteById(sentenceId: String)
}

@Dao
interface SessionLogDao {
    @Query("SELECT COALESCE(SUM(duration_ms), 0) FROM session_logs")
    fun observeTotalListeningMs(): Flow<Long>

    @Insert
    suspend fun insert(log: SessionLogEntity)
}
