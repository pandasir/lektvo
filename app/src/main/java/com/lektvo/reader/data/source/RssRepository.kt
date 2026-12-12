package com.lektvo.reader.data.source

import com.lektvo.reader.data.db.ArticleEntity
import com.lektvo.reader.data.db.LektvoDatabase
import com.lektvo.reader.data.db.toDomain
import com.lektvo.reader.data.db.toEntity
import com.lektvo.reader.domain.source.Article
import com.lektvo.reader.domain.source.RssSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * 订阅源的读写（任务 8.2 / 8.3 / 8.5）。
 *
 * 已读状态存 article 表，与书架的 reading_progress 完全无关——
 * 读一篇文章不该影响任何一本书的进度（specs/rss-source「文章已读状态」）。
 */
class RssRepository(
    private val database: LektvoDatabase,
    private val fetcher: HttpFetcher,
) {
    private val articleDao get() = database.articleDao()
    private val engine = RssEngine(fetcher)

    fun observe(sourceId: String): Flow<List<Article>> =
        articleDao.observeBySource(sourceId).map { list -> list.map { it.toDomain() } }

    /**
     * 刷新一个分类：抓第一页并写入。刷新失败由调用方捕获，这里不删旧数据——
     * 断网下拉刷新必须保留上次内容（specs/rss-source「订阅源的刷新与失败」）。
     */
    suspend fun refresh(source: RssSource, categoryUrl: String): List<Article> {
        val page = engine.articles(source, categoryUrl)
        if (page.articles.isNotEmpty()) {
            articleDao.upsertPreservingRead(page.articles.map(Article::toEntity))
        }
        return page.articles
    }

    suspend fun markRead(sourceId: String, url: String, at: Long = System.currentTimeMillis()) {
        articleDao.markRead(sourceId, url, at)
    }

    suspend fun content(source: RssSource, articleUrl: String): String? = engine.content(source, articleUrl)

    fun categories(source: RssSource): List<RssCategory> = engine.categories(source)

    /** 清理某个源的文章（删除订阅源时用）。 */
    suspend fun clear(sourceId: String) = articleDao.deleteBySource(sourceId)
}

/** 便于在别处只依赖「文章列表」的窄接口。 */
fun ArticleEntity.toArticle(): Article = toDomain()
