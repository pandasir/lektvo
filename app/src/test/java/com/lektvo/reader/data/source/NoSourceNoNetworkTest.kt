package com.lektvo.reader.data.source

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.lektvo.reader.data.db.LektvoDatabase
import com.lektvo.reader.domain.source.SourceKind
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream

/**
 * 任务 9.2：没有启用任何源时，取源的动作不产生任何网络请求。
 *
 * 用一个会记录请求的 MockWebServer 当客户端，断言「0 次」。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class NoSourceNoNetworkTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var db: LektvoDatabase
    private lateinit var server: MockWebServer
    private lateinit var repository: SourceRepository

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, LektvoDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        server = MockWebServer().apply { start() }
        val client = OkHttpClient.Builder().build()
        val fetcher = HttpFetcher(client, RequestLimiter(defaultIntervalMs = 0))
        repository = SourceRepository(db, SourceImporter(db.sourceDao()), fetcher)
    }

    @After
    fun tearDown() {
        db.close()
        server.shutdown()
    }

    @Test
    fun emptyLibraryMakesNoRequests() = runTest {
        assertTrue(repository.enabledBookSources().isEmpty())
        assertTrue(repository.enabledBookSources().isEmpty())
        assertEquals("没有源时不应有任何请求", 0, server.requestCount)
    }

    @Test
    fun importedButDisabledSourcesAreNotUsed() = runTest {
        val pack = """
            [{"bookSourceUrl":"${server.url("/")}","bookSourceName":"未启用","searchUrl":"/s?q={{key}}"}]
        """.trimIndent()
        repository.import(ByteArrayInputStream(pack.toByteArray()))

        assertEquals(1, repository.count(SourceKind.BOOK))
        assertEquals(0, repository.enabledCount(SourceKind.BOOK))
        assertTrue("默认禁用的源不应参与搜索", repository.enabledBookSources().isEmpty())
        assertEquals(0, server.requestCount)
    }
}
