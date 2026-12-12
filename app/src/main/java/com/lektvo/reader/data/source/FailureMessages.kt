package com.lektvo.reader.data.source

/**
 * 抓取失败 → 用户可读的文案（任务 6.7）。
 *
 * 四类必须能分辨：网络不可达 / 站点错误 / 规则未命中 / 需要脚本。
 * 混成一句「加载失败」等于没做错误处理——用户不知道该换网络还是换个源。
 */
object FailureMessages {

    fun describe(error: Throwable): String = when (error) {
        is SourceFailure.ScriptRequired -> "该源需要脚本，本应用暂不支持"
        is FetchFailure.Timeout -> "网络超时，请稍后重试"
        is FetchFailure.Http -> when (error.code) {
            // 403/401 在真实源里通常意味着要登录或过验证，而不是「坏源」
            401, 403 -> "站点要求登录或验证（本应用暂不支持应用内登录）"
            404 -> "章节或页面不存在（可能已下架）"
            else -> "站点返回 ${error.code}，可能暂时不可用"
        }
        is FetchFailure.Network -> "网络不可达，请检查网络后重试"
        is SourceFailure.NoMatch -> "内容抓取失败（${error.message}），该源可能已失效"
        is SourceFailure.MissingRule -> "该源配置不完整：${error.message}"
        is SourceFailure.TooShort -> "本章内容为空或过短，该源可能已失效"
        is SourceFailure.BadRule -> "该源的规则语法本应用不支持（${error.detail}），建议换一个源"
        else -> error.message ?: "加载失败"
    }

    fun retryable(error: Throwable): Boolean = when (error) {
        is SourceFailure.ScriptRequired -> false
        is SourceFailure.MissingRule -> false
        else -> true
    }
}
