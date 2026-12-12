package com.lektvo.reader.domain.source

/** 源的种类：书源（搜索/目录/正文）与订阅源（文章列表）。 */
enum class SourceKind(val label: String) {
    BOOK("书源"),
    RSS("订阅源"),
}

/**
 * 一个已导入的源。
 *
 * 规则原文以 JSON 保存（design.md D9）：规则字段是外部协议，拆成列会让每次协议变化都要写迁移，
 * 而真正需要检索的只有地址、名称、分组与启用状态。
 */
data class Source(
    /** 书源取 `bookSourceUrl`，订阅源取 `sourceUrl`，与 Legado 主键一致。 */
    val url: String,
    val kind: SourceKind,
    val name: String,
    val group: String?,
    val enabled: Boolean,
    /** 核心规则含脚本片段，本应用不执行（design.md D7）。 */
    val needsScript: Boolean,
    val ruleJson: String,
    val lastImportedAt: Long,
    val customOrder: Int = 0,
)

/** 订阅源里的一篇文章。已读状态独立于书架进度（design.md D11）。 */
data class Article(
    val sourceId: String,
    val url: String,
    val title: String,
    val publishedAt: Long?,
    val summary: String?,
    val imageUrl: String?,
    val readAt: Long?,
    val fetchedAt: Long,
) {
    val read: Boolean get() = readAt != null
}
