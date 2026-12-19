package com.lektvo.reader.domain.source

/**
 * 规则的抽象语法树（见 design.md D1 / D6）。
 *
 * 只描述「取什么」，不含 HTML 求值——求值需要 Jsoup，属于 data 层。
 * 这里的每个类型都能用纯 Kotlin 构造与断言，因此规则解析的边界用例全部能在 JVM 单测里覆盖。
 */

/** 取值方式。与 Legado 一致：`text` / `textNodes` / `ownText` / `html` / `all`，其余一律当属性名。 */
sealed interface Action {
    data object Text : Action
    data object TextNodes : Action
    data object OwnText : Action
    data object Html : Action
    data object All : Action
    data class Attr(val name: String) : Action

    companion object {
        /** 无选择器时取当前元素文本。 */
        val DEFAULT = Text

        /** 链接类字段的默认动作：当前元素的 href。 */
        val DEFAULT_LINK = Attr("href")

        fun fromKeyword(keyword: String): Action = when (keyword) {
            "text" -> Text
            "textNodes" -> TextNodes
            "ownText" -> OwnText
            "html" -> Html
            "all" -> All
            else -> Attr(keyword)
        }
    }
}

/** 取值项：从当前节点出发的一次抽取。 */
sealed interface Term {
    /** CSS 选择器 + 取值；`selector` 为空表示当前元素自身。 */
    data class Css(val selector: String, val action: Action) : Term

    /** JSON 路径（`$.a.b[0]` 形态），替换整段文本而不是 HTML 节点。 */
    data class Json(val path: String) : Term

    /** 不含选择器的字面量/模板，例如 `{{$.book_list_url}}`。 */
    data class Literal(val template: String) : Term

    /** XPath、WebJs 等本应用不支持的写法；记录原文以便调试面板展示。 */
    data class Unsupported(val raw: String, val reason: String) : Term
}

/** 正则替换管道：`##匹配##替换`，四段写法（`##匹配##替换##`）表示只替换首个匹配。 */
data class RegexPipe(
    val pattern: String,
    val replacement: String,
    val firstOnly: Boolean,
) {
    private val compiledRegex: Regex? by lazy(LazyThreadSafetyMode.PUBLICATION) {
        if (pattern.isEmpty()) null else runCatching { Regex(pattern) }.getOrNull()
    }

    /**
     * 应用替换。规则来自第三方，正则本身可能是坏的——
     * 坏正则**保留原值**而不是抛异常丢内容（任务 2.3）。
     */
    fun applyTo(value: String): String {
        val regex = compiledRegex ?: return value
        return runCatching {
            if (firstOnly) regex.replaceFirst(value, replacement) else regex.replace(value, replacement)
        }.getOrDefault(value)
    }
}

enum class Join {
    SINGLE,

    /** `&&`：各段结果顺序拼接。 */
    AND,

    /** `||`：取第一段非空结果。 */
    OR,
}

/**
 * 取值规则：`OR( AND(term, term), AND(term) )`。
 *
 * `&&` 比 `||` 结合得更紧，与常规布尔语义一致；Legado 本身是按出现顺序切分，
 * 对「A && B || C」两者结果相同，对「A || B && C」我们按常规优先级解释（A 或 (B 且 C)）。
 */
data class ValueRule(
    val groups: List<List<Term>>,
    val join: Join,
    val pipes: List<RegexPipe>,
    val needsScript: Boolean,
    /** 原文里出现过需要 JS 才能求值的片段（已丢弃），用于提示与调试。 */
    val scriptSnippets: List<String> = emptyList(),
) {
    val unsupported: Term.Unsupported?
        get() = groups.flatten().filterIsInstance<Term.Unsupported>().firstOrNull()

    val isUsable: Boolean
        get() = groups.isNotEmpty() && unsupported == null
}

/** 列表规则：选出一批节点，后续再对每个节点应用取值规则。 */
data class ListRule(
    val selector: String,
    val needsScript: Boolean,
    val unsupportedReason: String? = null,
) {
    /** 选择器可以为空（空 = 当前节点自身），只有不支持的写法才算不可用。 */
    val isUsable: Boolean get() = unsupportedReason == null
}

/**
 * 各字段的默认动作表（任务 2.1）。
 *
 * Legado 的规则为空时由调用方决定默认值，这里把它集中成一张表，避免每个调用点各写一份。
 */
object RuleDefaults {
    val TITLE = Action.Text
    val LINK = Action.DEFAULT_LINK
    val CONTENT = Action.Text
}
