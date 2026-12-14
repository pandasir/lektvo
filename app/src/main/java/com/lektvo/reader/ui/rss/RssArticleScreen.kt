package com.lektvo.reader.ui.rss

import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import com.lektvo.reader.ui.common.LocalAppContainer
import com.lektvo.reader.ui.common.theme.PaperSerif
import com.lektvo.reader.domain.reader.ReaderSettings
import com.lektvo.reader.domain.reader.ReaderFont
import com.lektvo.reader.ui.reader.palette
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lektvo.reader.ui.common.containerViewModel
import com.lektvo.reader.ui.common.theme.Spacing

/**
 * 文章阅读（任务 8.4）。
 *
 * 有正文规则就抽正文（与阅读器共用滚动排版），没有就内置网页打开——
 * 目前社区里的订阅源绝大多数属于后者。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RssArticleScreen(
    sourceUrl: String,
    articleUrl: String,
    title: String,
    onBack: () -> Unit,
    viewModel: RssArticleViewModel = containerViewModel {
        RssArticleViewModel(it, sourceUrl, articleUrl, title)
    },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    val settings by LocalAppContainer.current.settings.readerSettings.collectAsStateWithLifecycle(initialValue = ReaderSettings())
    val colors = settings.theme.palette()
    Scaffold(
        containerColor = colors.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                title = {
                    Text(
                        text = (if (state.openInWebView) "原网页 · " else "") + state.title.ifBlank { "文章" },
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        },
    ) { padding ->
        val content = state.content
        when {
            state.openInWebView -> AndroidView(
                modifier = Modifier.fillMaxSize().padding(padding),
                factory = { context ->
                    WebView(context).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        )
                        this.settings.javaScriptEnabled = false
                        this.settings.allowFileAccess = false
                        this.settings.allowContentAccess = false
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                view: WebView,
                                request: WebResourceRequest,
                            ): Boolean = !isSafeHttpUrl(request.url?.toString())
                        }
                        if (isSafeHttpUrl(state.url)) {
                            loadUrl(state.url)
                        }
                    }
                },
                onRelease = { webView ->
                    webView.stopLoading()
                    webView.loadUrl("about:blank")
                    webView.destroy()
                },
            )

            content != null -> Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = settings.horizontalPaddingDp.dp, vertical = Spacing.lg),
            ) {
                Text(
                    text = content, color = colors.text, fontSize = settings.fontSizeSp.sp,
                    lineHeight = (settings.fontSizeSp * settings.lineSpacingMultiplier).sp,
                    fontFamily = if (settings.font == ReaderFont.SONG) PaperSerif else androidx.compose.ui.text.font.FontFamily.SansSerif,
                )
            }

            else -> Text(
                text = "正在加载…",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(padding).padding(Spacing.xl),
            )
        }
    }
}

private fun isSafeHttpUrl(url: String?): Boolean =
    url != null && (url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true))
