package com.lektvo.reader.domain.source

import java.net.URI

/** 相对地址补全（任务 2.4）：源里大量规则返回 `/book/123`，必须基于源地址展开。 */
object UrlTools {

    fun absolute(baseUrl: String?, ref: String): String {
        val refTrimmed = ref.trim()
        if (refTrimmed.isEmpty()) return baseUrl.orEmpty()

        val lower = refTrimmed.lowercase()
        if (lower.startsWith("http://") || lower.startsWith("https://")) return refTrimmed
        if (lower.startsWith("data:")) return refTrimmed

        val base = baseUrl?.trim().orEmpty()
        if (base.isEmpty()) return refTrimmed

        if (refTrimmed.startsWith("//")) {
            val scheme = base.substringBefore("://", "https")
            return "$scheme:$refTrimmed"
        }

        return runCatching {
            val baseUri = if (base.endsWith("/")) URI(base) else URI(base)
            baseUri.resolve(refTrimmed).toString()
        }.getOrElse {
            // URI 对某些不规范地址（含中文、空格）会抛异常，退化为字符串拼接
            when {
                refTrimmed.startsWith("/") -> origin(base).trimEnd('/') + refTrimmed
                base.substringAfter("://", "").contains('/') -> base.substringBeforeLast('/') + "/" + refTrimmed
                else -> base.trimEnd('/') + "/" + refTrimmed
            }
        }
    }

    /** 只保留协议 + 域名 + 端口，用于把相对分类地址补全。 */
    fun origin(url: String): String {
        val trimmed = url.trim()
        val scheme = trimmed.substringBefore("://", "")
        if (scheme.isEmpty()) return trimmed
        val rest = trimmed.substringAfter("://")
        val host = rest.substringBefore('/').substringBefore('?')
        return "$scheme://$host"
    }
}
