package com.lektvo.reader.ui.source

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import com.lektvo.reader.ui.common.icons.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lektvo.reader.data.source.SearchHit
import com.lektvo.reader.ui.common.BookCover
import com.lektvo.reader.ui.common.containerViewModel
import com.lektvo.reader.ui.common.LocalAppContainer
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SourceSearchScreen(
    onManage: () -> Unit,
    onImport: () -> Unit,
    onOpenBook: (String) -> Unit,
    onPreviewBook: (SearchHit) -> Unit,
    onOpenSubscriptions: () -> Unit = {},
    viewModel: SourceSearchViewModel = containerViewModel { SourceSearchViewModel(it) },
    sources: SourceListViewModel = containerViewModel { SourceListViewModel(it) },
    listState: LazyListState = rememberLazyListState(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val sourceState by sources.state.collectAsStateWithLifecycle()
    val books = LocalAppContainer.current.books
    val library by remember(books) { books.observeShelf() }.collectAsStateWithLifecycle(initialValue = emptyList())
    val added = remember(library) { library.associate { (it.book.sourceId to it.book.sourceBookUrl) to it.book.id } }
    var showSources by rememberSaveable { mutableStateOf(false) }
    var relevant by rememberSaveable { mutableStateOf(true) }
    var expanded by rememberSaveable(state.submitted) { mutableStateOf<String?>(null) }
    val groups = remember(state.hits, state.submitted, relevant) { groupedHits(state.hits, state.submitted, relevant) }
    val keyboard = LocalSoftwareKeyboardController.current
    val submit = { keyboard?.hide(); viewModel.search() }
    LaunchedEffect(state.addedBookId) {
        state.addedBookId?.let { id -> viewModel.consumeAdded(); onOpenBook(id) }
    }
    Surface(color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 20.dp)) {
            Row(Modifier.heightIn(min = 68.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("搜书", style = MaterialTheme.typography.displaySmall)
                Text(
                    text = "订阅",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .padding(start = 18.dp)
                        .clickable(onClick = onOpenSubscriptions)
                        .padding(vertical = 6.dp, horizontal = 4.dp),
                )
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { showSources = true }) {
                    Icon(Icons.Outlined.Layers, null, Modifier.size(18.dp))
                    Text("书源", Modifier.padding(start = 4.dp))
                }
            }
            OutlinedTextField(state.query, viewModel::setQuery, Modifier.fillMaxWidth(),
                placeholder = { Text("书名或作者") }, singleLine = true, shape = MaterialTheme.shapes.medium,
                leadingIcon = { Icon(Icons.Outlined.Search, null) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { submit() }),
                trailingIcon = { TextButton(onClick = submit) { Text("搜索") } })
            if (state.running) LinearProgressIndicator(progress = { state.progressPercent }, modifier = Modifier.fillMaxWidth())
            LazyColumn(state = listState, modifier = Modifier.imePadding()) {
                if (sourceState.enabled == 0) item {
                    TextButton(onClick = { showSources = true }) { Text("暂无可用书源，导入或启用书源") }
                }
                item {
                    state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    if (state.running || state.searched) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("找到 ${groups.size} 本书 · 已查询 ${state.done}/${state.total}", Modifier.weight(1f),
                                color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                            TextButton(onClick = { relevant = !relevant }) { Text(if (relevant) "按相关度" else "按返回顺序") }
                        }
                        if (state.truncated) Text("仅查询前 ${state.total}/${state.enabledSources} 个启用源")
                        if (state.failures.isNotEmpty()) Text("${state.failures.size} 个源未返回结果")
                        if (!state.running && groups.isEmpty()) Text("没有找到匹配的书")
                    }
                }
                items(groups, key = { it.first().resultKey }) { matches ->
                    val hit = matches.first()
                    val key = hit.resultKey
                    val anyAdded = matches.any { added[it.identity] != null }
                    Row(Modifier.fillMaxWidth().clickable { expanded = if (expanded == key) null else key }
                        .padding(vertical = 15.dp), verticalAlignment = Alignment.CenterVertically) {
                        BookCover(hit.book.name, Modifier.size(67.dp, 98.dp), author = hit.book.author)
                        Column(Modifier.weight(1f).padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                            Text(hit.book.name, style = MaterialTheme.typography.titleLarge)
                            hit.book.author?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                            val count = matches.distinctBy { it.sourceId }.size
                            Text("$count 个书源" + if (anyAdded) " · 已在书架" else "", color = MaterialTheme.colorScheme.primary)
                        }
                        Icon(if (expanded == key) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, "查看来源")
                    }
                    if (expanded == key) matches.forEach { source ->
                        val existing = added[source.identity]
                        ListItem(
                            headlineContent = { Text(source.sourceName + if (source.needsScript) " · 需脚本" else "") },
                            supportingContent = {
                                Column {
                                    Text(source.book.bookUrl, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                        if (existing != null) {
                                            TextButton(onClick = { onOpenBook(existing) }) { Text("已在书架 · 打开") }
                                        } else {
                                            TextButton(enabled = state.addingKey == null, onClick = { onPreviewBook(source) }) {
                                                Text("试读")
                                            }
                                            TextButton(enabled = state.addingKey == null, onClick = { viewModel.addToShelf(source) }) {
                                                Text("加入书架")
                                            }
                                        }
                                    }
                                }
                            },
                        )
                    }
                    HorizontalDivider()
                }
                items(state.failures) { Text("${it.sourceName} · ${it.reason}", Modifier.padding(vertical = 6.dp)) }
            }
        }
    }
    if (showSources) ModalBottomSheet(onDismissRequest = { showSources = false }) {
        SourcePanel(sourceState, sources, onImport, onManage)
    }
}

private val SearchHit.resultKey get() = "${sourceId.length}:$sourceId${book.bookUrl}"

@Composable
private fun SourcePanel(state: SourceListUiState, vm: SourceListViewModel, onImport: () -> Unit, onManage: () -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var searching by rememberSaveable { mutableStateOf(false) }
    val visible = remember(state.sources, tab) { state.sources.filter { tab == 0 || it.enabled == (tab == 1) } }
    Column(Modifier.fillMaxWidth().heightIn(max = 620.dp).padding(horizontal = 20.dp).imePadding()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("书源管理", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
            TextButton(onClick = onManage) { Text("完整管理") }
            TextButton(onClick = onImport) { Text("＋ 导入源") }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState())) {
                listOf("全部 ${state.total}", "已启用 ${state.enabled}", "已停用 ${state.total - state.enabled}").forEachIndexed { i, label ->
                    TextButton(onClick = { tab = i }) {
                        Text(label, color = if (tab == i) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            IconButton(onClick = { searching = !searching; vm.setQuery("") }) { Icon(Icons.Outlined.Search, "搜索源名称") }
        }
        if (searching || state.query.isNotEmpty()) OutlinedTextField(state.query, vm::setQuery, Modifier.fillMaxWidth(), label = { Text("搜索源名称") })
        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        LazyColumn {
            items(visible, key = { it.url }) { source ->
                ListItem(
                    leadingContent = { Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.primaryContainer) {
                        Text(source.name.take(1), Modifier.padding(9.dp), style = MaterialTheme.typography.titleLarge)
                    } },
                    headlineContent = { Text(source.name) },
                    supportingContent = { Text(listOfNotNull(source.group, if (source.needsScript) "需要脚本，暂不支持" else null).joinToString(" · ")) },
                    trailingContent = { Switch(source.enabled, { vm.toggleEnabled(source) }, Modifier.semantics { contentDescription = source.name }) },
                )
                HorizontalDivider()
            }
        }
    }
}
