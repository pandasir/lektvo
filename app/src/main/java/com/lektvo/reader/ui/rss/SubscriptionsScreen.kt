package com.lektvo.reader.ui.rss

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lektvo.reader.domain.source.SourceKind
import com.lektvo.reader.ui.common.LocalAppContainer

@Composable
fun SubscriptionsScreen(onManage: () -> Unit, onImport: () -> Unit, onOpen: (String, String) -> Unit) {
    val sources = LocalAppContainer.current.sources
    val feed by remember(sources) { sources.observeByKind(SourceKind.RSS) }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val enabled = feed.filter { it.enabled }
    Surface(color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 20.dp)) {
            Row(Modifier.heightIn(min = 72.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("订阅", Modifier.weight(1f), style = MaterialTheme.typography.displaySmall)
                TextButton(onClick = onManage) { Text("管理") }
                TextButton(onClick = onImport) { Text("导入") }
            }
            if (enabled.isEmpty()) {
                Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
                    Text(if (feed.isEmpty()) "还没有订阅源" else "订阅源已全部停用", style = MaterialTheme.typography.titleLarge)
                    Spacer(Modifier.height(16.dp))
                    Button(onClick = if (feed.isEmpty()) onImport else onManage) {
                        Text(if (feed.isEmpty()) "导入订阅源" else "管理订阅源")
                    }
                }
            }
            LazyColumn {
                items(enabled, key = { it.url }) { source ->
                    ListItem(
                        headlineContent = { Text(source.name) },
                        supportingContent = { Text(source.group ?: source.url, maxLines = 1) },
                        modifier = Modifier.clickable { onOpen(source.url, source.name) },
                    )
                    HorizontalDivider()
                }
            }
        }
    }
}
