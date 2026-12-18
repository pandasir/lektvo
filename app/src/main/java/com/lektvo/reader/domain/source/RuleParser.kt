package com.lektvo.reader.domain.source

/**
 * Legado 规则字符串 → [ValueRule] / [ListRule]（见 design.md D6）。
 *
 * 语义对齐 Legado 的三条事实（读 `AnalyzeByJSoup` 的实现得到，不是推测）：
 * 1. 值规则按**最后一个** `@` 切成「选择器 + 取值」，没有 `@` 时整段是当前元素的**属性名**；
 * 2. 列表规则整段是选择器（`@` 前面那部分），抽取交给取值规则；
 * 3. `&&` 顺序拼接、`||` 取第一个非空，`%%` 交错合并。
 *
 * 第 1 条决定了裸写 `href`（占真实源的 613 条）必须解释成「当前元素的 href 属性」，
 * 而不是「选择 href 标签」。把这条搞错，绝大多数源的目录链接会全部为空。
 */
object RuleParser {

    private val SCRIPT_BLOCK = Regex("""<js>[\s\S]*?</js>""", RegexOption.IGNORE_CASE)
    private val SCRIPT_EXPR = Regex("""<js>[\s\S]*$""", RegexOption.IGNORE_CASE)

    private val ACTION_KEYWORDS = setOf("text", "textNodes", "ownText", "html", "all")

    /**
     * 解析取值规则。
     *
     * @param raw 源里的规则原文，允许为 null/空
     * @param defaultAction 规则为空时的默认动作，见 [RuleDefaults]
     */
    fun parseValue(raw: String?, defaultAction: Action = Action.DEFAULT): ValueRule {
        if (raw.isNullOrBlank()) {
            return ValueRule(
                groups = listOf(listOf(Term.Css("", defaultAction))),
                join = Join.SINGLE,
                pipes = emptyList(),
                needsScript = false,
            )
        }

        val scriptSnippets = mutableListOf<String>()
        val withoutScript = stripScripts(raw, scriptSnippets)

        val (body, pipes) = splitPipes(withoutScript.trim())

        if (body.isBlank() && pipes.isEmpty()) {
            // 整条规则就是脚本：不执行、也不假装能取到内容
            return ValueRule(
                groups = emptyList(),
                join = Join.SINGLE,
                pipes = emptyList(),
                needsScript = true,
                scriptSnippets = scriptSnippets,
            )
        }

        if (body.isBlank()) {
            // 纯正则规则（真实源里有 100+ 条）：对当前文本直接做替换
            return ValueRule(
                groups = listOf(listOf(Term.Css("", defaultAction))),
                join = Join.SINGLE,
                pipes = pipes,
                needsScript = false,
            )
        }

        val orGroups = body.split("||").map { it.trim() }.filter { it.isNotEmpty() }
        val groups = orGroups.map { orGroup ->
            orGroup.split("&&").map { it.trim() }.filter { it.isNotEmpty() }.map(::parseTerm)
        }.toMutableList()

        // `%%` 交错合并暂不支持：标记为不可用，而不是悄悄按 && 处理
        val interleaved = body.contains("%%")
        if (interleaved && groups.isNotEmpty()) {
            groups[groups.lastIndex] = groups.last() + Term.Unsupported("%%", "交错合并暂不支持")
        }

        val join = when {
            orGroups.size > 1 -> Join.OR
            groups.any { it.size > 1 } -> Join.AND
            else -> Join.SINGLE
        }

        return ValueRule(
            groups = groups,
            join = join,
            pipes = pipes,
            needsScript = scriptSnippets.isNotEmpty() || body.contains("@js:", ignoreCase = true),
            scriptSnippets = scriptSnippets,
        )
    }

    /**
     * 解析列表规则：整段是选择器。`@CSS:` 前缀会被剥离，XPath 记为不支持。
     */
    fun parseList(raw: String?): ListRule {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) {
            // 空列表规则 = 当前节点自身是一个元素（Legado 里用于单条目的「单页源」）
            return ListRule(selector = "", needsScript = false)
        }

        val scriptSnippets = mutableListOf<String>()
        val withoutScript = stripScripts(text, scriptSnippets)
        if (withoutScript.isBlank()) {
            return ListRule(selector = "", needsScript = true, unsupportedReason = "列表规则由脚本生成")
        }

        val body = withoutScript.trim()
        val unsupported = when {
            body.startsWith("@XPath:", ignoreCase = true) ->
                "@XPath 选择器暂不支持"

            body.startsWith("//") || body.startsWith("/html", ignoreCase = true) ->
                "XPath 选择器暂不支持"

            body.contains("%%") -> "交错合并暂不支持"

            else -> null
        }

        // 列表规则里的 `@` 是**级联选择**而不是属性：`id.list@tag.dd@a` = `#list dd a`
        // `@CSS:` 前缀表示原生 Jsoup CSS，不做 Legado 缩写改写
        val selector = if (body.startsWith("@CSS:", ignoreCase = true)) {
            body.substring(5).trim()
        } else {
            cssChain(body.removePrefix("@@"))
        }

        return ListRule(
            selector = selector.trim(),
            needsScript = scriptSnippets.isNotEmpty(),
            unsupportedReason = unsupported,
        )
    }

    private fun parseTerm(term: String): Term = when {
        term.startsWith("@js:", ignoreCase = true) -> Term.Unsupported(term, "脚本规则")

        term.startsWith("@XPath:", ignoreCase = true) -> Term.Unsupported(term, "XPath 选择器暂不支持")

        term.startsWith("@Json:", ignoreCase = true) ->
            Term.Json(term.substringAfter(':').trim())

        term.startsWith("@CSS:", ignoreCase = true) ->
            parseCss(term.substring(5).trim(), translateChain = false)

        term.startsWith("@@") -> parseCss(term.substring(2), translateChain = true)

        term.startsWith("//") -> Term.Unsupported(term, "XPath 选择器暂不支持")

        term.startsWith("$.") || term.startsWith("$[") -> Term.Json(term)

        term.startsWith("@") && term.indexOf('@', startIndex = 1) < 0 ->
            // 以 @ 开头的取值标记，例如 "@text"，等价于当前元素取文本
            Term.Css("", Action.fromKeyword(term.substring(1)))

        term.contains('@') -> {
            val selector = term.substringBeforeLast('@').trim()
            val keyword = term.substringAfterLast('@').trim()
            if (selector.startsWith("//") || selector.startsWith("@XPath")) {
                Term.Unsupported(term, "XPath 选择器暂不支持")
            } else {
                Term.Css(cssChain(selector), Action.fromKeyword(keyword))
            }
        }

        term.contains("{{") -> Term.Literal(term)

        term in ACTION_KEYWORDS -> Term.Css("", Action.fromKeyword(term))

        else ->
            // 裸写：当前元素的属性名（`href` / `url` / `src` …）。
            // 与 Legado 一致；选择器必须带 `@` 才能和属性区分开。
            Term.Css("", Action.Attr(term))
    }

    private fun parseCss(selectorAndAction: String, translateChain: Boolean = true): Term {
        if (!selectorAndAction.contains('@')) {
            val css = if (translateChain) cssChain(selectorAndAction) else selectorAndAction.trim()
            return Term.Css(css, Action.Text)
        }
        val selector = selectorAndAction.substringBeforeLast('@').trim()
        val keyword = selectorAndAction.substringAfterLast('@').trim()
        val css = if (translateChain) cssChain(selector) else selector
        return Term.Css(css, Action.fromKeyword(keyword))
    }

    /**
     * Legado 的级联选择器 → CSS 后代选择器（真实源里 `id.list@tag.dd@tag.a` 这类写法很常见）。
     *
     * `id.x` → `#x`、`class.x` → `.x`、`tag.x` → `x`，各段用空格连接。
     * 已经是 CSS 的写法（`#list dd`、`div.item`）原样返回。
     */
    fun cssChain(raw: String): String {
        val text = raw.trim()
        if (text.isEmpty()) return ""
        return text.split('@')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { segment ->
                when {
                    segment.startsWith("id.", ignoreCase = true) -> "#" + segment.substring(3)
                    segment.startsWith("class.", ignoreCase = true) -> "." + segment.substring(6)
                    segment.startsWith("tag.", ignoreCase = true) -> segment.substring(4)
                    else -> segment
                }
            }
            .joinToString(" ")
    }

    /**
     * 抽出 `##匹配##替换` 管道，支持串联：`text##a##b##c##d` 是两条管道。
     *
     * 末尾多一个 `##`（Legado 的四段写法）表示该条管道只替换首个匹配。
     * 与 Legado 一致：`##匹配##` 的三段写法表示「匹配到的替换为空」，也就是删除。
     */
    private fun splitPipes(raw: String): Pair<String, List<RegexPipe>> {
        val index = raw.indexOf("##")
        if (index < 0) return raw to emptyList()

        val body = raw.substring(0, index).trim()
        val tokens = raw.substring(index).split("##").drop(1).toMutableList()

        // 只有「>= 3 段、奇数段且末段为空」才是 firstOnly 标记（`##a##b##`）；
        // 偶数段时末段空是「替换为空 = 删除」（`##a##`）；
        // 奇数段且末段非空（`##广告词`）同样表示单段删除管道。
        var firstOnlyLast = false
        if (tokens.size >= 3 && tokens.size % 2 == 1 && tokens.last().isEmpty()) {
            firstOnlyLast = true
            tokens.removeAt(tokens.lastIndex)
        }

        val pipes = mutableListOf<RegexPipe>()
        var i = 0
        while (i + 1 < tokens.size) {
            pipes += RegexPipe(pattern = tokens[i], replacement = tokens[i + 1], firstOnly = false)
            i += 2
        }
        if (i < tokens.size && tokens[i].isNotEmpty()) {
            pipes += RegexPipe(pattern = tokens[i], replacement = "", firstOnly = false)
        }
        if (firstOnlyLast && pipes.isNotEmpty()) {
            pipes[pipes.lastIndex] = pipes.last().copy(firstOnly = true)
        }
        return body to pipes
    }

    private fun stripScripts(raw: String, sink: MutableList<String>): String {
        var text = raw
        SCRIPT_BLOCK.findAll(text).forEach { sink += it.value }
        text = SCRIPT_BLOCK.replace(text, "")
        // 未闭合的 `<js>`：从该处到结尾都是脚本
        SCRIPT_EXPR.find(text)?.let {
            sink += it.value
            text = text.substring(0, it.range.first)
        }
        return text
    }

    private fun String.removePrefixIgnoringCase(prefix: String): String =
        if (startsWith(prefix, ignoreCase = true)) substring(prefix.length) else this
}
