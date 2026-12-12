package com.lektvo.reader.domain.source

/**
 * JSON 规则求值（任务 3.2）。
 *
 * 只支持 `$.a.b[0].c` 这种浅层路径：真实源里 12% 用到 JSON 规则，其中绝大多数是这个形态。
 * `$..`（递归下降）、过滤器 `[?()]`、函数调用一律判为不支持，
 * 由调用方把它当作「空结果 + 原因」上报，而不是抛出异常让整条流程失败。
 */
object JsonRule {

    sealed interface Result {
        data class Value(val text: String) : Result

        data class Unsupported(val reason: String) : Result
    }

    /** 把规则文本规整成路径段；无法支持的形态返回不支持。 */
    fun parsePath(raw: String): List<String>? {
        var text = raw.trim()
        if (text.startsWith("@Json:", ignoreCase = true)) text = text.substringAfter(':').trim()
        text = text.removePrefix("$").trim()
        if (text.isEmpty()) return emptyList()

        if (text.contains("..") || text.contains("?(") || text.contains("*")) return null

        val segments = mutableListOf<String>()
        var index = 0
        while (index < text.length) {
            when (val ch = text[index]) {
                '.' -> index++
                '[' -> {
                    val end = text.indexOf(']', index)
                    if (end < 0) return null
                    val inside = text.substring(index + 1, end).trim()
                    val number = inside.toIntOrNull() ?: return null
                    segments += number.toString()
                    index = end + 1
                }

                else -> {
                    val start = index
                    while (index < text.length && text[index] != '.' && text[index] != '[') index++
                    val name = text.substring(start, index).trim()
                    if (name.isEmpty()) return null
                    segments += name
                }
            }
        }
        return segments
    }

    /** 按路径在 JSON 上取值；取不到返回 null（与「不支持」区分开）。 */
    fun lookup(root: kotlinx.serialization.json.JsonElement, path: List<String>): String? {
        var current: kotlinx.serialization.json.JsonElement = root
        for (segment in path) {
            current = when (val element = current) {
                is kotlinx.serialization.json.JsonObject -> element[segment] ?: return null
                is kotlinx.serialization.json.JsonArray -> {
                    val index = segment.toIntOrNull() ?: return null
                    element.getOrNull(index) ?: return null
                }

                else -> return null
            }
        }
        return when (current) {
            is kotlinx.serialization.json.JsonPrimitive ->
                if (current.isString) current.content else current.content

            is kotlinx.serialization.json.JsonNull -> null
            else -> current.toString()
        }
    }
}
