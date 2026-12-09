package com.lektvo.reader.data.db

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [BookEntity::class, ChapterEntity::class, ProgressEntity::class],
    version = 1,
    exportSchema = true,
)
abstract class LektvoDatabase : RoomDatabase() {
    abstract fun bookDao(): BookDao
    abstract fun chapterDao(): ChapterDao
    abstract fun progressDao(): ProgressDao

    companion object {
        const val NAME = "lektvo.db"
    }
}
