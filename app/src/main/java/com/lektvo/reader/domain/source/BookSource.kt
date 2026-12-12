package com.lektvo.reader.domain.source

/**
 * 类型化的书源（design.md D1）。
 *
 * 规则字段一律保留原文，解析交给 [RuleParser]：解析结果是纯值对象，
 * 调用方按字段用 [RuleDefaults] 决定默认动作，不在这里提前固化。
 */
data class BookSource(
    val url: String,
    val name: String,
    val group: String?,
    val enabled: Boolean,
    val searchUrl: String?,
    val exploreUrl: String?,
    val search: SearchRules = SearchRules(),
    val bookInfo: BookInfoRules = BookInfoRules(),
    val toc: TocRules = TocRules(),
    val content: ContentRules = ContentRules(),
    /** 请求头原文（JSON 字符串），由抓取层展开 */
    val headerJson: String? = null,
    val needsScript: Boolean = false,
) {
    /** 域名，用于相对地址补全与同源限流。 */
    val origin: String get() = UrlTools.origin(url)
}

data class SearchRules(
    val bookList: String? = null,
    val name: String? = null,
    val author: String? = null,
    val bookUrl: String? = null,
    val coverUrl: String? = null,
    val intro: String? = null,
    val kind: String? = null,
    val lastChapter: String? = null,
)

data class BookInfoRules(
    val name: String? = null,
    val author: String? = null,
    val intro: String? = null,
    val coverUrl: String? = null,
    val tocUrl: String? = null,
    val kind: String? = null,
    val lastChapter: String? = null,
)

data class TocRules(
    val chapterList: String? = null,
    val chapterName: String? = null,
    val chapterUrl: String? = null,
    val nextTocUrl: String? = null,
    val isVip: String? = null,
)

data class ContentRules(
    val content: String? = null,
    val nextContentUrl: String? = null,
    val replaceRegex: String? = null,
)

/** 搜索结果 / 书籍详情（两者同构，详情页只是字段更全）。 */
data class SourceBook(
    val sourceUrl: String,
    val name: String,
    val author: String?,
    val bookUrl: String,
    val coverUrl: String? = null,
    val intro: String? = null,
    val kind: String? = null,
    val lastChapter: String? = null,
)

/** 源站的一章。`url` 是章节身份，进度靠它重映射（design.md D10）。 */
data class SourceChapter(
    val order: Int,
    val title: String,
    val url: String,
    /** 站点标记的 VIP 章节：本应用不处理付费，仅用于提示 */
    val vip: Boolean = false,
)

/** 订阅源（组 8 使用；这里先给出结构，导入时需要判别类型） */
data class RssSource(
    val url: String,
    val name: String,
    val icon: String?,
    val group: String?,
    val enabled: Boolean,
    val sortUrl: String?,
    val singleUrl: Boolean,
    val articleStyle: Int,
    val ruleArticles: String? = null,
    val ruleNextPage: String? = null,
    val ruleTitle: String? = null,
    val ruleLink: String? = null,
    val rulePubDate: String? = null,
    val ruleDescription: String? = null,
    val ruleImage: String? = null,
    val ruleContent: String? = null,
    val headerJson: String? = null,
    val needsScript: Boolean = false,
)
