package com.lektvo.reader.ui.rss

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lektvo.reader.domain.source.SourceKind
import com.lektvo.reader.ui.common.LocalAppContainer
import com.lektvo.reader.ui.common.firstDisplayableGrapheme
import com.lektvo.reader.ui.common.icons.ChevronRight
import com.lektvo.reader.ui.common.icons.Layers
import com.lektvo.reader.ui.common.resolveEditionStyle

@Composable
fun SubscriptionsScreen(
    onManage: () -> Unit,
    onImport: () -> Unit,
    onOpen: (String, String) -> Unit,
    onOpenSearch: () -> Unit = {},
    listState: LazyListState = rememberLazyListState(),
) {
    val sources = LocalAppContainer.current.sources
    val feed by remember(sources) { sources.observeByKind(SourceKind.RSS) }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val enabled = remember(feed) { feed.filter { it.enabled } }

    Surface(color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(horizontal = 20.dp),
        ) {
            // 图 20：与搜书共享页头（搜书 / 订阅切换 + 导入 / 管理）
            Row(
                Modifier.heightIn(min = 68.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "搜书",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .clip(MaterialTheme.shapes.small)
                        .clickable(onClick = onOpenSearch)
                        .padding(end = 16.dp, top = 6.dp, bottom = 6.dp),
                )
                Text(
                    text = "订阅",
                    style = MaterialTheme.typography.displaySmall,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onImport) {
                    Icon(Icons.Outlined.Add, contentDescription = "导入订阅源")
                }
                IconButton(onClick = onManage) {
                    Icon(Icons.Outlined.Layers, contentDescription = "管理订阅源")
                }
            }

            HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)

            if (enabled.isEmpty()) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = if (feed.isEmpty()) "还没有订阅源" else "订阅源已全部停用",
                        style = MaterialTheme.typography.titleLarge,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = if (feed.isEmpty()) "导入第三方 RSS / Legado 订阅源即可分类浏览文章" else "可在订阅源管理中重新启用已有来源",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(18.dp))
                    Button(
                        onClick = if (feed.isEmpty()) onImport else onManage,
                        shape = MaterialTheme.shapes.small,
                    ) {
                        Text(if (feed.isEmpty()) "导入订阅源" else "管理订阅源")
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 16.dp, bottom = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("我的订阅", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "${enabled.size} 个来源",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(bottom = 24.dp),
                ) {
                    items(enabled, key = { it.url }) { source ->
                        val style = remember(source.name) { resolveEditionStyle(source.name, null) }
                        val glyph = remember(source.name) {
                            firstDisplayableGrapheme(source.name) ?: source.name.take(1).ifBlank { "订" }
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpen(source.url, source.name) }
                                .padding(vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(46.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(style.background),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = glyph,
                                    color = style.ink,
                                    fontSize = 22.sp,
                                    fontWeight = FontWeight.Black,
                                )
                            }
                            Spacer(Modifier.width(14.dp))
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Text(
                                    text = source.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = source.group?.takeIf { it.isNotBlank() } ?: source.url,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Icon(
                                Icons.Filled.ChevronRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
            }
        }
    }
}
