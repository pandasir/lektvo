package com.lektvo.reader.data.source

import com.lektvo.reader.domain.ChapterContentSource
import com.lektvo.reader.domain.model.Chapter

/**
 * 缓存优先的正文来源（任务 6.2，design.md D4）。
 *
 * 命中缓存时不发任何请求——这是「断网也能读已读章节」的全部实现。
 * 写缓存失败不能让本次阅读失败：内容已经拿到了，下次再存。
 *
 * [onCached] 负责把「这章已缓存、真实字数是多少」记进数据库；
 * 用回调而不是直接依赖仓库，是为了让「命中即零请求」能脱离 Room 单测。
 */
class CachedChapterSource(
    private val cache: ChapterCache,
    private val remote: RemoteChapterSource,
    private val onCached: suspend (chapter: Chapter, charCount: Int) -> Unit = { _, _ -> },
) : ChapterContentSource {

    override suspend fun load(chapter: Chapter): String {
        val url = requireNotNull(chapter.remoteUrl) { "本地章不应走缓存来源：${chapter.title}" }
        cache.read(chapter.bookId, url)?.let { return it }

        val text = remote.load(chapter)
        if (cache.write(chapter.bookId, url, text)) {
            runCatching { onCached(chapter, text.length) }
        }
        return text
    }
}
