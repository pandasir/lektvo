package com.lektvo.reader.ui.rss

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lektvo.reader.domain.source.Article
import com.lektvo.reader.ui.common.containerViewModel
import com.lektvo.reader.ui.common.theme.Spacing
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 订阅源列表（任务 8.1 / 8.2 / 8.5）。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RssFeedScreen(
    sourceUrl: String,
    sourceName: String,
    onBack: () -> Unit,
    onOpenArticle: (title: String, url: String) -> Unit,
    viewModel: RssViewModel = containerViewModel { RssViewModel(it, sourceUrl) },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    val positions = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                title = {
                    Column {
                        Text(
                            text = state.source?.name ?: sourceName,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "${state.articles.size} 篇",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    if (state.refreshing) {
                        CircularProgressIndicator(
                            modifier = Modifier.padding(end = Spacing.lg).height(20.dp),
                            strokeWidth = 2.dp,
                        )
                    } else {
                        IconButton(onClick = viewModel::refresh) {
                            Icon(Icons.Filled.Refresh, contentDescription = "刷新")
                        }
                    }
                },
            )
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            if (state.categories.size > 1) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = Spacing.xl),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                ) {
                    items(state.categories.size) { index ->
                        FilterChip(
                            selected = index == state.selectedCategory,
                            onClick = { viewModel.selectCategory(index) },
                            label = { Text(state.categories[index].name) },
                        )
                    }
                }
            }

            state.error?.let { message ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.xl, vertical = Spacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = message,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = viewModel::refresh) { Text("重试") }
                }
            }

            if (state.loading) {
                Text(
                    text = "正在加载…",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(Spacing.xl),
                )
            } else if (state.articles.isEmpty()) {
                Text(
                    text = if (state.error != null) {
                        "还没有内容（刷新失败时保留上次结果）"
                    } else {
                        "这个源没有返回任何条目。\n常见原因：站点靠网页脚本渲染（本应用不执行脚本），或源规则已失效。\n可在源详情里用「测试规则」核对。"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(Spacing.xl),
                )
            } else positions.SaveableStateProvider(state.selectedCategory) {
                val categoryUrl = state.categories.getOrNull(state.selectedCategory)?.url.orEmpty()
                val savedScroll = RssBrowseCache.getScroll(sourceUrl, categoryUrl)
                val listState = rememberLazyListState(
                    initialFirstVisibleItemIndex = savedScroll.first,
                    initialFirstVisibleItemScrollOffset = savedScroll.second,
                )
                DisposableEffect(sourceUrl, categoryUrl, listState) {
                    onDispose {
                        RssBrowseCache.setScroll(
                            sourceUrl = sourceUrl,
                            categoryUrl = categoryUrl,
                            index = listState.firstVisibleItemIndex,
                            offset = listState.firstVisibleItemScrollOffset,
                        )
                    }
                }
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(
                        start = Spacing.xl, end = Spacing.xl, top = Spacing.sm, bottom = Spacing.xxxl,
                    ),
                    verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                ) {
                    items(state.articles, key = { it.url }) { article ->
                        ArticleRow(
                            article = article,
                            onClick = {
                                RssBrowseCache.setScroll(
                                    sourceUrl = sourceUrl,
                                    categoryUrl = categoryUrl,
                                    index = listState.firstVisibleItemIndex,
                                    offset = listState.firstVisibleItemScrollOffset,
                                )
                                viewModel.markRead(article)
                                onOpenArticle(article.title, article.url)
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ArticleRow(article: Article, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(Spacing.lg)) {
            Text(
                text = article.title,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                color = if (article.read) MaterialTheme.colorScheme.onSurfaceVariant
                else MaterialTheme.colorScheme.onSurface,
            )
            val date = article.publishedAt?.let { formatDate(it) }
            val meta = listOfNotNull(date, if (article.read) "已读" else null).joinToString(" · ")
            if (meta.isNotEmpty()) {
                Spacer(Modifier.height(Spacing.xxs))
                Text(
                    text = meta,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            article.summary?.takeIf { it.isNotBlank() }?.let { summary ->
                Spacer(Modifier.height(Spacing.xs))
                Text(
                    text = summary,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private fun formatDate(millis: Long): String =
    SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(millis))
