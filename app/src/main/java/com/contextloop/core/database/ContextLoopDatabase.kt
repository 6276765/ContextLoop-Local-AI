package com.contextloop.core.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        LessonEntity::class,
        VocabularyEntity::class,
        SentenceEntity::class,
        SessionLogEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class ContextLoopDatabase : RoomDatabase() {
    abstract fun lessonDao(): LessonDao
    abstract fun vocabularyDao(): VocabularyDao
    abstract fun sentenceDao(): SentenceDao
    abstract fun sessionLogDao(): SessionLogDao

    companion object {
        private const val DB_NAME = "contextloop.db"

        fun create(context: Context): ContextLoopDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                ContextLoopDatabase::class.java,
                DB_NAME
            ).fallbackToDestructiveMigration().build()
        }
    }
}
