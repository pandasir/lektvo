package com.lektvo.reader.data.source

import com.lektvo.reader.domain.source.BookInfoRules
import com.lektvo.reader.domain.source.BookSource
import com.lektvo.reader.domain.source.ContentRules
import com.lektvo.reader.domain.source.RssSource
import com.lektvo.reader.domain.source.RuleParser
import com.lektvo.reader.domain.source.SearchRules
import com.lektvo.reader.domain.source.SourceKind
import com.lektvo.reader.domain.source.TocRules
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement

/**
 * Legado 源 JSON 的容错解析（design.md D8）。
 *
 * 一条硬规则：**未知字段一律忽略，缺失字段一律走默认值**。源包由第三方维护，
 * 字段增减不由我们控制；把缺省当错误会让整包导入失败。
 */
object SourceJson {

    val json: Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
        explicitNulls = false
    }

    /** 判别类型用的键，和 Legado 的主键保持一致。 */
    private const val BOOK_KEY = "bookSourceUrl"
    private const val RSS_KEY = "sourceUrl"

    @Serializable
    data class Dto(
        // 书源
        @SerialName("bookSourceUrl") val bookSourceUrl: String? = null,
        @SerialName("bookSourceName") val bookSourceName: String? = null,
        @SerialName("bookSourceGroup") val bookSourceGroup: String? = null,
        @SerialName("bookSourceType") val bookSourceType: Int = 0,
        @SerialName("enabled") val enabled: Boolean = true,
        @SerialName("searchUrl") val searchUrl: String? = null,
        @SerialName("exploreUrl") val exploreUrl: String? = null,
        @SerialName("header") val header: String? = null,
        @SerialName("ruleSearch") val ruleSearch: RuleSearchDto? = null,
        @SerialName("ruleBookInfo") val ruleBookInfo: RuleBookInfoDto? = null,
        @SerialName("ruleToc") val ruleToc: RuleTocDto? = null,
        /**
         * 书源的 `ruleContent` 是对象（content / nextContentUrl / replaceRegex），
         * 订阅源的 `ruleContent` 是纯字符串——同一个键两种形态，只能先接成 JsonElement 再分流。
         */
        @SerialName("ruleContent") val ruleContent: kotlinx.serialization.json.JsonElement? = null,
        // 订阅源
        @SerialName("sourceUrl") val sourceUrl: String? = null,
        @SerialName("sourceName") val sourceName: String? = null,
        @SerialName("sourceGroup") val sourceGroup: String? = null,
        @SerialName("sourceIcon") val sourceIcon: String? = null,
        @SerialName("singleUrl") val singleUrl: Boolean = false,
        @SerialName("sortUrl") val sortUrl: String? = null,
        @SerialName("articleStyle") val articleStyle: Int = 0,
        @SerialName("ruleArticles") val ruleArticles: String? = null,
        @SerialName("ruleNextPage") val ruleNextPage: String? = null,
        @SerialName("ruleTitle") val ruleTitle: String? = null,
        @SerialName("ruleLink") val ruleLink: String? = null,
        @SerialName("rulePubDate") val rulePubDate: String? = null,
        @SerialName("ruleDescription") val ruleDescription: String? = null,
        @SerialName("ruleImage") val ruleImage: String? = null,
    )

    @Serializable
    data class RuleSearchDto(
        val bookList: String? = null,
        val name: String? = null,
        val author: String? = null,
        val bookUrl: String? = null,
        val coverUrl: String? = null,
        val intro: String? = null,
        val kind: String? = null,
        val lastChapter: String? = null,
    )

    @Serializable
    data class RuleBookInfoDto(
        val name: String? = null,
        val author: String? = null,
        val intro: String? = null,
        val coverUrl: String? = null,
        val tocUrl: String? = null,
        val kind: String? = null,
        val lastChapter: String? = null,
    )

    @Serializable
    data class RuleTocDto(
        val chapterList: String? = null,
        val chapterName: String? = null,
        val chapterUrl: String? = null,
        val nextTocUrl: String? = null,
        val isVip: String? = null,
    )

    @Serializable
    data class RuleContentDto(
        val content: String? = null,
        val nextContentUrl: String? = null,
        val replaceRegex: String? = null,
    )

    enum class SourceKindHolder(val kind: SourceKind) {
        BOOK(SourceKind.BOOK),
        RSS(SourceKind.RSS),
    }

    /** 叶子字段的判别结果。 */
    sealed interface Classified {
        val dto: Dto
        val kind: SourceKind
        val needsScript: Boolean

        data class Book(
            override val dto: Dto,
            override val needsScript: Boolean,
            val source: BookSource,
        ) : Classified {
            override val kind: SourceKind get() = SourceKind.BOOK
        }

        data class Rss(
            override val dto: Dto,
            override val needsScript: Boolean,
            val source: RssSource,
        ) : Classified {
            override val kind: SourceKind get() = SourceKind.RSS
        }

        /** 主题、朗读引擎、净化规则、排版配置等：明确不支持，不落库 */
        data class Unsupported(override val dto: Dto, val reason: String) : Classified {
            override val kind: SourceKind get() = SourceKind.BOOK
            override val needsScript: Boolean get() = false
        }

        data class Invalid(val raw: String, val reason: String) : Classified {
            override val dto: Dto get() = Dto()
            override val kind: SourceKind get() = SourceKind.BOOK
            override val needsScript: Boolean get() = false
        }
    }

    /**
     * 判别一条记录。
     *
     * 判别顺序就是 Legado 的主键顺序：先看 `bookSourceUrl`，再看 `sourceUrl`。
     * 两者都没有时，按「主题 / TTS / 净化 / 排版」的已知特征给出具体原因——
     * 否则用户会看到 3000 条「未知类型」，那等于没做。
     */
    fun classify(dto: Dto): Classified {
        val bookUrl = dto.bookSourceUrl?.trim().orEmpty()
        val rssUrl = dto.sourceUrl?.trim().orEmpty()

        if (bookUrl.isNotEmpty()) {
            if (dto.bookSourceType !in SUPPORTED_BOOK_TYPES) {
                return Classified.Unsupported(dto, "该源类型（音频/图片/文件/视频）暂不支持")
            }
            val source = toBookSource(dto, bookUrl)
            return Classified.Book(dto, source.needsScript, source)
        }

        if (rssUrl.isNotEmpty()) {
            val source = toRssSource(dto, rssUrl)
            return Classified.Rss(dto, source.needsScript, source)
        }

        return Classified.Unsupported(dto, reasonForOther(dto))
    }

    private fun reasonForOther(dto: Dto): String = when {
        dto.ruleSearch != null || dto.ruleToc != null || dto.ruleContent != null ||
            dto.bookSourceName != null -> "缺少书源地址，无法识别"

        dto.articleStyle != 0 || dto.sortUrl != null || dto.ruleArticles != null ||
            dto.sourceName != null -> "缺少订阅源地址，无法识别"

        else -> "不是书源或订阅源（主题 / 朗读引擎 / 净化规则 / 排版配置）"
    }

    private val SUPPORTED_BOOK_TYPES = setOf(0)

    fun toBookSource(dto: Dto, url: String): BookSource {
        val contentDto = (dto.ruleContent as? kotlinx.serialization.json.JsonObject)?.let { element ->
            runCatching { json.decodeFromJsonElement(RuleContentDto.serializer(), element) }.getOrNull()
        }
        val search = SearchRules(
            bookList = dto.ruleSearch?.bookList,
            name = dto.ruleSearch?.name,
            author = dto.ruleSearch?.author,
            bookUrl = dto.ruleSearch?.bookUrl,
            coverUrl = dto.ruleSearch?.coverUrl,
            intro = dto.ruleSearch?.intro,
            kind = dto.ruleSearch?.kind,
            lastChapter = dto.ruleSearch?.lastChapter,
        )
        val info = BookInfoRules(
            name = dto.ruleBookInfo?.name,
            author = dto.ruleBookInfo?.author,
            intro = dto.ruleBookInfo?.intro,
            coverUrl = dto.ruleBookInfo?.coverUrl,
            tocUrl = dto.ruleBookInfo?.tocUrl,
            kind = dto.ruleBookInfo?.kind,
            lastChapter = dto.ruleBookInfo?.lastChapter,
        )
        val toc = TocRules(
            chapterList = dto.ruleToc?.chapterList,
            chapterName = dto.ruleToc?.chapterName,
            chapterUrl = dto.ruleToc?.chapterUrl,
            nextTocUrl = dto.ruleToc?.nextTocUrl,
            isVip = dto.ruleToc?.isVip,
        )
        val content = ContentRules(
            content = contentDto?.content,
            nextContentUrl = contentDto?.nextContentUrl,
            replaceRegex = contentDto?.replaceRegex,
        )

        val needsScript = listOfNotNull(
            search.bookList, search.name, search.bookUrl,
            toc.chapterList, toc.chapterName, toc.chapterUrl,
            content.content,
        ).any { looksScripted(it) } || dto.searchUrl.orEmpty().contains("<js>", ignoreCase = true)

        return BookSource(
            url = url,
            name = dto.bookSourceName?.trim().orEmpty().ifEmpty { url },
            group = dto.bookSourceGroup?.trim()?.takeIf { it.isNotEmpty() },
            enabled = dto.enabled,
            searchUrl = dto.searchUrl?.takeIf { it.isNotBlank() },
            exploreUrl = dto.exploreUrl?.takeIf { it.isNotBlank() },
            search = search,
            bookInfo = info,
            toc = toc,
            content = content,
            headerJson = dto.header,
            needsScript = needsScript,
        )
    }

    fun toRssSource(dto: Dto, url: String): RssSource {
        val needsScript = RuleParser.parseValue(dto.ruleArticles).needsScript ||
            RuleParser.parseValue(dto.ruleTitle).needsScript ||
            RuleParser.parseValue((dto.ruleContent as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull).needsScript

        return RssSource(
            url = url,
            name = dto.sourceName?.trim().orEmpty().ifEmpty { url },
            icon = dto.sourceIcon?.takeIf { it.isNotBlank() },
            group = dto.sourceGroup?.trim()?.takeIf { it.isNotEmpty() },
            enabled = dto.enabled,
            sortUrl = dto.sortUrl,
            singleUrl = dto.singleUrl,
            articleStyle = dto.articleStyle,
            ruleArticles = dto.ruleArticles,
            ruleNextPage = dto.ruleNextPage,
            ruleTitle = dto.ruleTitle,
            ruleLink = dto.ruleLink,
            rulePubDate = dto.rulePubDate,
            ruleDescription = dto.ruleDescription,
            ruleImage = dto.ruleImage,
            ruleContent = (dto.ruleContent as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull,
            headerJson = dto.header,
            needsScript = needsScript,
        )
    }

    fun looksScripted(raw: String?): Boolean {
        if (raw.isNullOrBlank()) return false
        return raw.contains("<js>", ignoreCase = true) ||
            raw.contains("@js:", ignoreCase = true) ||
            raw.contains("mainJs", ignoreCase = true)
    }

    /** 从 JSON 文本还原一个书源；失败返回 null。 */
    fun decodeBookSource(ruleJson: String): BookSource? =
        runCatching { json.decodeFromString(Dto.serializer(), ruleJson) }
            .getOrNull()
            ?.let { dto -> dto.bookSourceUrl?.takeIf { it.isNotBlank() }?.let { toBookSource(dto, it) } }

    fun decodeRssSource(ruleJson: String): RssSource? =
        runCatching { json.decodeFromString(Dto.serializer(), ruleJson) }
            .getOrNull()
            ?.let { dto -> dto.sourceUrl?.takeIf { it.isNotBlank() }?.let { toRssSource(dto, it) } }

    fun encode(dto: Dto): String = json.encodeToString(Dto.serializer(), dto)

}
