package com.lektvo.reader.domain.source

/**
 * URL 模板展开：`{{key}}`、`{{page}}`、`{{(page-1)*20}}`（任务 2.4）。
 *
 * 只支持「单个变量」与「整数四则运算」两种形态：真实源里 95% 的搜索地址是这两类，
 * 剩下的是 `{{java.base64Encode(key)}}`、`{{$.book_list_url}}` 这类脚本取值——
 * 本应用不执行脚本，一律解析为空串，并由调试面板显示原文，让用户知道哪一段没展开。
 */
object TemplateExpander {

    private val PLACEHOLDER = Regex("""\{\{([\s\S]*?)\}\}""")
    private val IDENTIFIER = Regex("""[A-Za-z_][A-Za-z0-9_]*""")

    /**
     * @param vars 变量表：`key`、`page`，以及源里声明的自定义变量
     * @param encodeUrl 为 true 时对展开值做「最小 URL 编码」（只转义非 ASCII 与空格），
     *        中文关键词写进搜索地址时不会被站点当成乱码
     */
    fun expand(template: String, vars: Map<String, String>, encodeUrl: Boolean = true): String {
        if (!template.contains("{{")) return template.trim()

        return PLACEHOLDER.replace(template) { match ->
            val expression = match.groupValues[1].trim()
            val value = resolve(expression, vars) ?: return@replace ""
            if (encodeUrl) encodeMinimal(value) else value
        }.trim()
    }

    /** 解析单个占位符表达式；无法解析返回 null。 */
    fun resolve(expression: String, vars: Map<String, String>): String? {
        if (expression.isEmpty()) return null

        if (IDENTIFIER.matches(expression)) {
            return vars[expression] ?: ""
        }

        val numeric = ArithmeticEvaluator(vars).evaluate(expression)
        return numeric?.toString()
    }

    /** 只转义必须转义的字符：非 ASCII 与空格。`/ ? & = :` 等结构字符保持原样。 */
    fun encodeMinimal(value: String): String {
        val builder = StringBuilder(value.length + 8)
        for (ch in value) {
            if (ch.code < 0x80 && ch != ' ') {
                when (ch) {
                    // 已编码的 %XX 不再二次编码
                    '%' -> builder.append(ch)
                    else -> builder.append(ch)
                }
            } else {
                ch.toString().toByteArray(Charsets.UTF_8).forEach { byte ->
                    builder.append('%').append(HEX[(byte.toInt() shr 4) and 0xF]).append(HEX[byte.toInt() and 0xF])
                }
            }
        }
        return builder.toString()
    }

    private val HEX = "0123456789ABCDEF".toCharArray()
}

/**
 * 整数四则运算求值器，只服务 URL 模板里的 `{{(page-1)*20}}` 这类表达式。
 *
 * 不支持任意表达式是对的：模板来自第三方，能算出 20 就够了，能算出别的就意味着要沙箱。
 */
internal class ArithmeticEvaluator(private val vars: Map<String, String>) {

    private var pos = 0
    private lateinit var text: String

    fun evaluate(expression: String): Long? {
        text = expression
        pos = 0
        return runCatching {
            val value = expression()
            skipSpaces()
            if (pos != text.length) null else value
        }.getOrNull()
    }

    private fun expression(): Long {
        var value = term()
        while (true) {
            skipSpaces()
            when {
                peek('+') -> {
                    pos++
                    value += term()
                }

                peek('-') -> {
                    pos++
                    value -= term()
                }

                else -> return value
            }
        }
    }

    private fun term(): Long {
        var value = factor()
        while (true) {
            skipSpaces()
            when {
                peek('*') -> {
                    pos++
                    value *= factor()
                }

                peek('/') -> {
                    pos++
                    val divisor = factor()
                    if (divisor == 0L) throw ArithmeticException("div0")
                    value /= divisor
                }

                peek('%') -> {
                    pos++
                    val divisor = factor()
                    if (divisor == 0L) throw ArithmeticException("div0")
                    value %= divisor
                }

                else -> return value
            }
        }
    }

    private fun factor(): Long {
        skipSpaces()
        if (peek('-')) {
            pos++
            return -factor()
        }
        if (peek('(')) {
            pos++
            val value = expression()
            skipSpaces()
            if (!peek(')')) throw IllegalArgumentException("unbalanced")
            pos++
            return value
        }
        if (pos < text.length && text[pos].isDigit()) {
            val start = pos
            while (pos < text.length && text[pos].isDigit()) pos++
            return text.substring(start, pos).toLong()
        }
        val start = pos
        while (pos < text.length && (text[pos].isLetterOrDigit() || text[pos] == '_')) pos++
        if (start == pos) throw IllegalArgumentException("unexpected")
        val name = text.substring(start, pos)
        return vars[name]?.trim()?.toLongOrNull() ?: 0L
    }

    private fun peek(ch: Char): Boolean = pos < text.length && text[pos] == ch

    private fun skipSpaces() {
        while (pos < text.length && text[pos].isWhitespace()) pos++
    }
}
