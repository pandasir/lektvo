package com.lektvo.reader.data.db

import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [
        BookEntity::class,
        ChapterEntity::class,
        ProgressEntity::class,
        SourceEntity::class,
        ArticleEntity::class,
        ReadRangeEntity::class,
        ReadingMemoryEntity::class,
        MemoryOccurrenceEntity::class,
        ReadingSessionEntity::class,
        ReadingSessionChapterEntity::class,
        BookNurturePlanEntity::class,
        BookUpdateHistoryEntity::class,
        ReadingMilestoneEntity::class,
        ReadingKeepsakeEntity::class,
        ChapterSummaryEntity::class,
    ],
    version = 9,
    exportSchema = true,
    // v1 -> v2 / v2 -> v3 ... v8 -> v9 均为加列与加表，自动迁移即可覆盖
    autoMigrations = [
        AutoMigration(from = 1, to = 2),
        AutoMigration(from = 2, to = 3),
        AutoMigration(from = 3, to = 4),
        AutoMigration(from = 4, to = 5),
        AutoMigration(from = 5, to = 6),
        AutoMigration(from = 6, to = 7),
        AutoMigration(from = 7, to = 8),
        AutoMigration(from = 8, to = 9),
    ],
)
abstract class LektvoDatabase : RoomDatabase() {
    abstract fun bookDao(): BookDao
    abstract fun chapterDao(): ChapterDao
    abstract fun progressDao(): ProgressDao
    abstract fun sourceDao(): SourceDao
    abstract fun articleDao(): ArticleDao
    abstract fun readingMemoryDao(): ReadingMemoryDao
    abstract fun readingSessionDao(): ReadingSessionDao
    abstract fun serialNurtureDao(): SerialNurtureDao
    abstract fun readingKeepsakeDao(): ReadingKeepsakeDao
    abstract fun readingAssistantDao(): ReadingAssistantDao

    companion object {
        const val NAME = "lektvo.db"
    }
}
