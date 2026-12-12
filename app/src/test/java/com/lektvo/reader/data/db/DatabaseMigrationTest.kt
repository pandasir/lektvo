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
 * 任务 1.3：v1 -> v2 迁移（design.md D9）。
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
    fun v1ToV2KeepsExistingSheet() = runTest {
        seedV1()

        val room = Room.databaseBuilder(context, LektvoDatabase::class.java, dbName).build()
        opened = room

        val book = room.bookDao().findById("b1")
        assertNotNull(book)
        assertEquals("旧书", book!!.title)
        assertEquals(1000, book.totalChars)
        // 新列：迁移后为空 / 0，本地书的 cachedChapters 由 mapper 按 chapterCount 补齐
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
    fun v1ToV2AcceptsSourcesAndArticles() = runTest {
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
