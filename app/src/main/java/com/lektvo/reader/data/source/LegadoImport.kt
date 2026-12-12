package com.lektvo.reader.data.source

import android.net.Uri

/**
 * `legado://import/...` 链接解析（任务 4.4 / 4.6）。
 *
 * 站点上的一键导入是三种资源混在一起的：bookSource / rssSource 能收，
 * replaceRule / theme / httpTTS / readConfig 必须**明确拒绝**——
 * 静默失败会让用户以为是应用坏了。
 */
object LegadoImport {

    enum class Kind(val route: String, val label: String) {
        BOOK("bookSource", "书源"),
        RSS("rssSource", "订阅源"),
        REPLACE_RULE("replaceRule", "净化规则"),
        READ_CONFIG("readConfig", "排版配置"),
        THEME("theme", "主题"),
        HTTP_TTS("httpTTS", "在线朗读引擎"),
        UNKNOWN("", "未知资源"),
    }

    data class Request(
        val kind: Kind,
        val src: String?,
        val raw: String,
    ) {
        val supported: Boolean get() = kind == Kind.BOOK || kind == Kind.RSS

        /** 界面上要显示的原因，null 表示可以直接导入。 */
        val rejection: String?
            get() = when {
                !supported -> "暂不支持导入${kind.label}，目前只支持书源与订阅源"
                src.isNullOrBlank() -> "链接缺少源地址（src 参数）"
                else -> null
            }
    }

    fun parse(raw: String?): Request? {
        if (raw.isNullOrBlank()) return null
        val trimmed = raw.trim()
        if (!trimmed.startsWith("legado://import/", ignoreCase = true)) return null

        val uri = runCatching { Uri.parse(trimmed) }.getOrNull() ?: return null
        val segment = trimmed.substringAfter("legado://import/", "").substringBefore('?').substringBefore('/')
        val kind = Kind.entries.firstOrNull { it.route.equals(segment, ignoreCase = true) } ?: Kind.UNKNOWN
        // 兼容 `?src=` 与 `#src=`
        val src = uri.getQueryParameter("src")
            ?: trimmed.substringAfter("src=", "").substringBefore('&').takeIf { it.isNotBlank() }
        return Request(kind = kind, src = src, raw = trimmed)
    }

    /** 直链判定：https 的 .json 可以直接当源文件导入（站点上也提供直链）。 */
    fun isDirectJsonUrl(raw: String): Boolean {
        val trimmed = raw.trim()
        return (trimmed.startsWith("https://") || trimmed.startsWith("http://")) &&
            !trimmed.contains(".zip", ignoreCase = true)
    }
}
