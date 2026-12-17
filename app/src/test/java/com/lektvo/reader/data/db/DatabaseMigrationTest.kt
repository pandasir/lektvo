package com.lektvo.reader.data.db

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * 任务 1.3：v1 -> v4 迁移（design.md D9）。
 *
 * v1 的建表语句照抄 `app/schemas/.../1.json`；升级后必须满足：
 * 旧数据一字不差，新列按「本地书」语义落地（sourceId 为 null、缓存数在 domain 层按全量处理）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class DatabaseMigrationTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val dbName = "migration-test.db"
    private var opened: LektvoDatabase? = null

    @After
    fun tearDown() {
        opened?.close()
        context.getDatabasePath(dbName).delete()
    }

    @Test
    fun v1ToV4KeepsExistingSheet() = runTest {
        seedV1()

        val room = Room.databaseBuilder(context, LektvoDatabase::class.java, dbName).build()
        opened = room

        val book = room.bookDao().findById("b1")
        assertNotNull(book)
        assertEquals("旧书", book!!.title)
        assertEquals(1000, book.totalChars)
        // 新列：迁移后为空 / 0，本地书的 cachedChapters 由 mapper 按 chapterCount 补齐
        assertNull(book.intro)
        assertNull(book.coverTemplate)
        assertNull(book.coverMode)
        assertNull(book.sourceId)
        assertNull(book.sourceBookUrl)
        assertEquals(0, book.cachedChapters)
        assertEquals(2, book.toDomain().cachedChapters)

        val chapters = room.chapterDao().listByBook("b1")
        assertEquals(2, chapters.size)
        assertEquals(0, chapters[0].ordinal)
        assertNull(chapters[0].remoteUrl)
        assertEquals(0L, chapters[0].byteStart)

        val progress = room.progressDao().find("b1")
        assertNotNull(progress)
        assertEquals(1, progress!!.chapterOrdinal)
        assertEquals(40, progress.charOffset)
        assertNull(progress.chapterUrl)

        // 新表可用
        assertEquals(0, room.sourceDao().count("BOOK"))
        assertTrue(room.sourceDao().groups("BOOK").isEmpty())
    }

    @Test
    fun v1ToV4AcceptsSourcesAndArticles() = runTest {
        seedV1()

        val room = Room.databaseBuilder(context, LektvoDatabase::class.java, dbName).build()
        opened = room

        room.sourceDao().upsert(
            SourceEntity(
                url = "https://example.com",
                kind = "BOOK",
                name = "示例源",
                groupName = "分组A",
                enabled = false,
                needsScript = false,
                ruleJson = "{}",
                lastImportedAt = 1L,
            ),
        )
        assertEquals(1, room.sourceDao().count("BOOK"))
        assertEquals(0, room.sourceDao().enabledCount("BOOK"))
        assertEquals(listOf("分组A"), room.sourceDao().groups("BOOK"))

        room.articleDao().insertIgnore(
            ArticleEntity(
                sourceId = "https://example.com",
                url = "https://example.com/a1",
                title = "文章",
                publishedAt = null,
                summary = null,
                imageUrl = null,
                readAt = null,
                fetchedAt = 2L,
            ),
        )
        assertEquals(1, room.articleDao().count("https://example.com"))

        // 删除源级联删文章
        room.sourceDao().delete("https://example.com")
        assertEquals(0, room.articleDao().count("https://example.com"))
    }

    @Test
    fun upgradeV3KeepsRemoteMetadataAndProgress() = runTest {
        val file = context.getDatabasePath(dbName)
        file.parentFile?.mkdirs()
        val schema = File("schemas/com.lektvo.reader.data.db.LektvoDatabase/3.json")
        val tables = org.json.JSONObject(schema.readText()).getJSONObject("database").getJSONArray("entities")
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            for (index in 0 until tables.length()) {
                val table = tables.getJSONObject(index)
                val name = table.getString("tableName")
                fun create(sql: String) = db.execSQL(sql.replace("\${TABLE_NAME}", name))
                create(table.getString("createSql"))
                val indices = table.optJSONArray("indices") ?: continue
                for (i in 0 until indices.length()) create(indices.getJSONObject(i).getString("createSql"))
            }
            db.execSQL("INSERT INTO book VALUES ('b1','旧书',NULL,'','UTF8',100,1,1,2,'s','b',1,'cover')")
            db.execSQL("INSERT INTO chapter VALUES ('b1',0,'目录',-1,-1,100,'url')")
            db.execSQL("INSERT INTO reading_progress VALUES ('b1',0,40,40,2,'url')")
            db.execSQL("INSERT INTO source VALUES ('s','BOOK','源',NULL,1,0,'{}',2,0)")
            db.version = 3
        }
        val room = Room.databaseBuilder(context, LektvoDatabase::class.java, dbName).build()
        opened = room
        val old = room.bookDao().findById("b1")!!.toDomain()
        assertEquals("cover", old.coverUrl)
        assertEquals(1, old.cachedChapters)
        assertEquals(1, room.sourceDao().enabledCount("BOOK"))
        assertEquals("url", room.chapterDao().find("b1", 0)?.remoteUrl)
        assertEquals(40, room.progressDao().find("b1")?.charOffset)
        assertNull(old.coverMode)
        val updated = old.copy(intro = "内容", coverTemplate = "bamboo", coverMode = "generated")
        room.bookDao().update(updated.toEntity())
        assertEquals(updated, room.bookDao().findById("b1")!!.toDomain())
    }

    @Test
    fun upgradeV4KeepsLocalAndRemotePositionsAndStartsWithEmptyMemory() = runTest {
        val file = context.getDatabasePath(dbName)
        file.parentFile?.mkdirs()
        val schema = File("schemas/com.lektvo.reader.data.db.LektvoDatabase/4.json")
        val tables = org.json.JSONObject(schema.readText()).getJSONObject("database").getJSONArray("entities")
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            for (index in 0 until tables.length()) {
                val table = tables.getJSONObject(index)
                val name = table.getString("tableName")
                fun create(sql: String) = db.execSQL(sql.replace("\${TABLE_NAME}", name))
                create(table.getString("createSql"))
                val indices = table.optJSONArray("indices") ?: continue
                for (i in 0 until indices.length()) create(indices.getJSONObject(i).getString("createSql"))
            }
            db.execSQL("INSERT INTO book VALUES ('local','旧书',NULL,'old.txt','UTF8',100,1,1,2,NULL,NULL,0,NULL,NULL,NULL,NULL)")
            db.execSQL("INSERT INTO book VALUES ('remote','旧书',NULL,'','UTF8',100,1,1,2,'s','b',1,NULL,NULL,NULL,NULL)")
            db.execSQL("INSERT INTO chapter VALUES ('local',0,'第一章',0,100,100,NULL)")
            db.execSQL("INSERT INTO chapter VALUES ('remote',0,'第一章',-1,-1,100,'url')")
            db.execSQL("INSERT INTO reading_progress VALUES ('local',0,21,21,2,NULL)")
            db.execSQL("INSERT INTO reading_progress VALUES ('remote',0,40,40,2,'url')")
            db.version = 4
        }
        val cache = com.lektvo.reader.data.source.ChapterCache(com.lektvo.reader.data.BookFiles(context))
        assertTrue(cache.write("remote", "url", "已缓存正文"))
        try {
            val room = Room.databaseBuilder(context, LektvoDatabase::class.java, dbName).build()
            opened = room
            assertEquals(21, room.progressDao().find("local")?.charOffset)
            assertEquals(40, room.progressDao().find("remote")?.charOffset)
            assertEquals("url", room.progressDao().find("remote")?.chapterUrl)
            assertEquals("已缓存正文", cache.read("remote", "url"))
            assertTrue(room.readingMemoryDao().ranges("local", 1).isEmpty())
            assertTrue(room.readingMemoryDao().ranges("remote", 1).isEmpty())
            assertTrue(room.readingMemoryDao().records("remote", 1).isEmpty())
        } finally {
            cache.clear("remote")
        }
    }

    @Test
    fun v1ToV7SupportsNurturePlansAndUpdateHistory() = runTest {
        seedV1()
        val room = Room.databaseBuilder(context, LektvoDatabase::class.java, dbName).build()
        opened = room

        assertNull(room.serialNurtureDao().latestPlan("b1"))
        room.serialNurtureDao().upsertPlan(
            BookNurturePlanEntity(
                bookId = "b1",
                planRound = 1,
                readingRound = 1,
                status = "ACTIVE",
                targetKind = "CHAPTERS",
                targetValue = 50,
                startChapterKey = "txt:0",
                startChapterTitle = "第一章",
                startOrdinal = 0,
                createdAt = 1000L,
                updatedAt = 1000L,
            ),
        )
        room.serialNurtureDao().insertUpdateHistory(
            BookUpdateHistoryEntity(
                id = "u1",
                bookId = "b1",
                checkedAt = 2000L,
                addedChapters = 2,
                removedChapters = 0,
                totalChapters = 4,
                addedUrls = "url1\nurl2",
            ),
        )
        assertEquals(50L, room.serialNurtureDao().latestPlan("b1")?.targetValue)
        assertEquals(1, room.serialNurtureDao().updateHistorySince("b1", 0L).size)

        room.bookDao().delete("b1")
        assertNull(room.serialNurtureDao().latestPlan("b1"))
        assertTrue(room.serialNurtureDao().updateHistorySince("b1", 0L).isEmpty())
    }

    @Test
    fun v1ToV8SupportsMilestonesKeepsakesAndBookRoundDefaults() = runTest {
        seedV1()
        val room = Room.databaseBuilder(context, LektvoDatabase::class.java, dbName).build()
        opened = room

        val book = room.bookDao().findById("b1")
        assertNotNull(book)
        assertEquals(1, book!!.currentRound)
        assertNull(book.manualSeal)
        assertEquals(false, book.hideCoverSeal)

        room.readingKeepsakeDao().insertMilestone(
            ReadingMilestoneEntity(
                id = "m1",
                bookId = "b1",
                round = 1,
                type = "FINISHED",
                occurredAt = 5000L,
                detail = "首次读毕",
                recordId = "b1:1",
            ),
        )
        room.readingKeepsakeDao().insertKeepsake(
            ReadingKeepsakeEntity(
                bookId = "b1",
                round = 1,
                bookTitle = "旧书",
                bookAuthor = null,
                startedAt = 1000L,
                finishedAt = 5000L,
                companionDays = 1,
                readingDurationMs = 60_000L,
                chaptersRead = 2,
                annotationCount = 1,
                clueCount = 1,
                seal = "FINISHED",
                reflection = "余味悠长",
                createdAt = 5000L,
                updatedAt = 5000L,
            ),
        )
        assertEquals(1, room.readingKeepsakeDao().listMilestones().size)
        assertEquals("余味悠长", room.readingKeepsakeDao().findKeepsake("b1", 1)?.reflection)

        room.bookDao().delete("b1")
        assertTrue(room.readingKeepsakeDao().listMilestones().isEmpty())
        assertNull(room.readingKeepsakeDao().findKeepsake("b1", 1))
    }

    @Test
    fun upgradeV7ToV8PreservesExistingDataAndDefaultsRound() = runTest {
        val file = context.getDatabasePath(dbName)
        file.parentFile?.mkdirs()
        file.delete()
        val schema = File("schemas/com.lektvo.reader.data.db.LektvoDatabase/7.json")
        val tables = org.json.JSONObject(schema.readText()).getJSONObject("database").getJSONArray("entities")
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            for (index in 0 until tables.length()) {
                val table = tables.getJSONObject(index)
                val name = table.getString("tableName")
                fun create(sql: String) = db.execSQL(sql.replace("\${TABLE_NAME}", name))
                create(table.getString("createSql"))
                val indices = table.optJSONArray("indices") ?: continue
                for (i in 0 until indices.length()) create(indices.getJSONObject(i).getString("createSql"))
            }
            db.execSQL("INSERT INTO book VALUES ('b7','连载','作者','','UTF8',1000,2,100,200,'s','u',2,NULL,NULL,NULL,NULL)")
            db.execSQL("INSERT INTO chapter VALUES ('b7',0,'第一章',-1,-1,500,'u1')")
            db.execSQL("INSERT INTO chapter VALUES ('b7',1,'第二章',-1,-1,500,'u2')")
            db.execSQL("INSERT INTO reading_progress VALUES ('b7',1,200,700,300,'u2')")
            db.version = 7
        }

        val room = Room.databaseBuilder(context, LektvoDatabase::class.java, dbName).build()
        opened = room
        val book = room.bookDao().findById("b7")!!.toDomain()
        assertEquals(1, book.currentRound)
        assertNull(book.manualSeal)
        assertEquals(false, book.hideCoverSeal)
        assertEquals(200, room.progressDao().find("b7")?.charOffset)
        assertTrue(room.readingKeepsakeDao().listAllKeepsakes().isEmpty())
    }

    @Test
    fun upgradeV8ToV9SupportsChapterSummariesAndCascadeDelete() = runTest {
        val file = context.getDatabasePath(dbName)
        file.parentFile?.mkdirs()
        file.delete()
        val schema = File("schemas/com.lektvo.reader.data.db.LektvoDatabase/8.json")
        val tables = org.json.JSONObject(schema.readText()).getJSONObject("database").getJSONArray("entities")
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            for (index in 0 until tables.length()) {
                val table = tables.getJSONObject(index)
                val name = table.getString("tableName")
                fun create(sql: String) = db.execSQL(sql.replace("\${TABLE_NAME}", name))
                create(table.getString("createSql"))
                val indices = table.optJSONArray("indices") ?: continue
                for (i in 0 until indices.length()) create(indices.getJSONObject(i).getString("createSql"))
            }
            db.execSQL("INSERT INTO book VALUES ('b8','旧书','作者','','UTF8',1000,1,100,200,'s','u',1,NULL,NULL,NULL,NULL,1,NULL,0)")
            db.execSQL("INSERT INTO chapter VALUES ('b8',0,'第一章',-1,-1,500,'u1')")
            db.execSQL("INSERT INTO reading_progress VALUES ('b8',0,120,120,300,'u1')")
            db.version = 8
        }

        val room = Room.databaseBuilder(context, LektvoDatabase::class.java, dbName).build()
        opened = room
        assertEquals(120, room.progressDao().find("b8")?.charOffset)
        assertTrue(room.readingAssistantDao().listByBook("b8", 1).isEmpty())

        room.readingAssistantDao().upsert(
            ChapterSummaryEntity(
                bookId = "b8",
                round = 1,
                chapterKey = "url:u1",
                chapterTitle = "第一章",
                chapterOrdinal = 0,
                fingerprint = "fp1",
                rangeSignature = "0:120",
                configSignature = "ON_DEVICE|||v1",
                summary = "少年启程。",
                payloadJson = "{}",
                updatedAt = 500L,
            ),
        )
        assertEquals(1, room.readingAssistantDao().listByBook("b8", 1).size)

        room.bookDao().delete("b8")
        assertTrue(room.readingAssistantDao().listByBook("b8", 1).isEmpty())
    }

    @Test
    fun directAndStepwiseUpgradesFromEveryHistoricalVersionReachV9Cleanly() = runTest {
        // 复查从 v1..v8 每一个历史版本直升 v9，确保所有自动迁移路径均可无损打开且新表可用
        for (fromVersion in 1..8) {
            val file = context.getDatabasePath(dbName)
            file.parentFile?.mkdirs()
            file.delete()
            val schema = File("schemas/com.lektvo.reader.data.db.LektvoDatabase/$fromVersion.json")
            assertTrue("Missing schema $fromVersion.json", schema.exists())
            val tables = org.json.JSONObject(schema.readText()).getJSONObject("database").getJSONArray("entities")
            SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
                for (index in 0 until tables.length()) {
                    val table = tables.getJSONObject(index)
                    val name = table.getString("tableName")
                    fun create(sql: String) = db.execSQL(sql.replace("\${TABLE_NAME}", name))
                    create(table.getString("createSql"))
                    val indices = table.optJSONArray("indices") ?: continue
                    for (i in 0 until indices.length()) create(indices.getJSONObject(i).getString("createSql"))
                }
                db.version = fromVersion
            }

            val room = Room.databaseBuilder(context, LektvoDatabase::class.java, dbName).build()
            try {
                assertEquals(0, room.bookDao().count())
                assertTrue(room.readingAssistantDao().listByBook("missing", 1).isEmpty())
                // 验证写入与读取 chapter_summary 表正常
                room.bookDao().insert(
                    BookEntity(
                        id = "b-$fromVersion",
                        title = "版本$fromVersion",
                        author = null,
                        sourceFileName = "a.txt",
                        encoding = "UTF8",
                        totalChars = 100,
                        chapterCount = 1,
                        createdAt = 1L,
                        lastOpenedAt = null,
                    ),
                )
                room.readingAssistantDao().upsert(
                    ChapterSummaryEntity(
                        bookId = "b-$fromVersion",
                        round = 1,
                        chapterKey = "txt:0",
                        chapterTitle = "第一章",
                        chapterOrdinal = 0,
                        fingerprint = "fp",
                        rangeSignature = "0:100",
                        configSignature = "ON_DEVICE|||v1",
                        summary = "测试摘要",
                        payloadJson = "{}",
                        updatedAt = 10L,
                    ),
                )
                assertEquals(1, room.readingAssistantDao().listByBook("b-$fromVersion", 1).size)
            } finally {
                room.close()
                file.delete()
            }
        }
    }

    /** 按 v1 的实际结构造一个旧库，模拟已安装用户升级。 */
    private fun seedV1() {
        val file: File = context.getDatabasePath(dbName)
        file.parentFile?.mkdirs()
        file.delete()

        val db = SQLiteDatabase.openOrCreateDatabase(file, null)
        V1_DDL.forEach { db.execSQL(it) }
        db.execSQL(
            "INSERT INTO book VALUES ('b1','旧书',NULL,'old.txt','UTF8',1000,2,100,200)",
        )
        db.execSQL(
            "INSERT INTO chapter VALUES ('b1',0,'第一章',0,10,10)",
        )
        db.execSQL(
            "INSERT INTO chapter VALUES ('b1',1,'第二章',10,12,12)",
        )
        db.execSQL(
            "INSERT INTO reading_progress VALUES ('b1',1,40,52,300)",
        )
        db.version = 1
        db.close()
    }

    private companion object {
        /** 与 `app/schemas/.../1.json` 的 createSql 逐字一致。 */
        val V1_DDL = listOf(
            "CREATE TABLE IF NOT EXISTS `book` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, " +
                "`author` TEXT, `sourceFileName` TEXT NOT NULL, `encoding` TEXT NOT NULL, " +
                "`totalChars` INTEGER NOT NULL, `chapterCount` INTEGER NOT NULL, " +
                "`createdAt` INTEGER NOT NULL, `lastOpenedAt` INTEGER, PRIMARY KEY(`id`))",
            "CREATE TABLE IF NOT EXISTS `chapter` (`bookId` TEXT NOT NULL, `ordinal` INTEGER NOT NULL, " +
                "`title` TEXT NOT NULL, `byteStart` INTEGER NOT NULL, `byteLength` INTEGER NOT NULL, " +
                "`charCount` INTEGER NOT NULL, PRIMARY KEY(`bookId`, `ordinal`), " +
                "FOREIGN KEY(`bookId`) REFERENCES `book`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
            "CREATE INDEX IF NOT EXISTS `index_chapter_bookId` ON `chapter` (`bookId`)",
            "CREATE TABLE IF NOT EXISTS `reading_progress` (`bookId` TEXT NOT NULL, " +
                "`chapterOrdinal` INTEGER NOT NULL, `charOffset` INTEGER NOT NULL, " +
                "`absoluteChars` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`bookId`), " +
                "FOREIGN KEY(`bookId`) REFERENCES `book`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
    }
}
