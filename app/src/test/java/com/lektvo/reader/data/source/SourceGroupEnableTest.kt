package com.lektvo.reader.data.source

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.lektvo.reader.data.db.LektvoDatabase
import com.lektvo.reader.ui.source.SourceSearchLimit
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream

/** 任务 5.2：按分组批量启用 + 搜索上限。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class SourceGroupEnableTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var db: LektvoDatabase

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, LektvoDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() = db.close()

    private fun pack(group: String, count: Int): String = (1..count).joinToString(",", "[", "]") { index ->
        """{"bookSourceUrl":"https://s$group$index.example","bookSourceName":"$group-$index","bookSourceGroup":"$group"}"""
    }

    @Test
    fun enablesWholeGroupAtOnce() = runTest {
        SourceImporter(db.sourceDao()).import(ByteArrayInputStream((pack("A", 3).dropLast(1) + "," + pack("B", 2).drop(1)).toByteArray()))

        db.sourceDao().setGroupEnabled("A", true)
        assertEquals(3, db.sourceDao().enabledCount("BOOK"))
        db.sourceDao().setGroupEnabled("A", false)
        assertEquals(0, db.sourceDao().enabledCount("BOOK"))
        db.sourceDao().setGroupEnabled("B", true)
        assertEquals(2, db.sourceDao().enabledCount("BOOK"))
    }

    @Test
    fun searchLimitFlagMatchesConstant() {
        val state = com.lektvo.reader.ui.source.SourceListUiState(enabled = SourceSearchLimit.MAX_SOURCES + 1)
        assertTrue(state.overSearchLimit)
        assertFalse(com.lektvo.reader.ui.source.SourceListUiState(enabled = SourceSearchLimit.MAX_SOURCES).overSearchLimit)
    }
}
