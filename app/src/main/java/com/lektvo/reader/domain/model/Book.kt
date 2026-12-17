package com.lektvo.reader.domain.model

import com.lektvo.reader.domain.encoding.TextEncoding

/**
 * 一本已入库的书。纯领域模型，不依赖 Room / Android UI（见 design.md D1）。
 *
 * [id] 是文件内容 sha256 的前 16 位十六进制，同时也是私有目录名。
 */
/** 书架上的缓存状态（网络书专用；本地书恒为 [LOCAL]）。 */
enum class BookCacheState(val label: String) {
    LOCAL(""),
    NO_CACHE("需联网"),
    PARTIAL("部分缓存"),
    FULL("可离线"),
    SOURCE_MISSING("源已失效"),
}

data class Book(
    val id: String,
    val title: String,
    val author: String?,
    val sourceFileName: String,
    val encoding: TextEncoding,
    val totalChars: Int,
    val chapterCount: Int,
    val createdAt: Long,
    val lastOpenedAt: Long?,
    /** 所属书源 id；本地 TXT 为 null（见 design.md D2）。 */
    val sourceId: String? = null,
    /** 书在源站的书页地址；本地 TXT 为 null。 */
    val sourceBookUrl: String? = null,
    /** 已落盘的章节数，用于区分「未缓存 / 部分缓存 / 可离线」；本地 TXT 恒等于 [chapterCount]。 */
    val cachedChapters: Int = chapterCount,
    /** 封面地址（网络书由书源抓取；本地书默认 null，可由用户自定义封面）。 */
    val coverUrl: String? = null,
    val intro: String? = null,
    val coverTemplate: String? = null,
    val coverMode: String? = null,
    /** 当前阅读轮次，默认首轮 1；仅主动「开始重读」时递增。 */
    val currentRound: Int = 1,
    /** 手动指定的藏书印名称（null 表示自动按读毕轮次生成）。 */
    val manualSeal: String? = null,
    /** 是否在书籍封面上隐藏藏书印。 */
    val hideCoverSeal: Boolean = false,
) {
    val isRemote: Boolean get() = sourceId != null
}
