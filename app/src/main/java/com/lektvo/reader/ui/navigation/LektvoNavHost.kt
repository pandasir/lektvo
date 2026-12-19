package com.lektvo.reader.ui.navigation

import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import com.lektvo.reader.ui.common.icons.*
import androidx.compose.material3.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.navigation.compose.currentBackStackEntryAsState
import com.lektvo.reader.ui.rss.SubscriptionsScreen
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lektvo.reader.ui.common.LocalAppContainer
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.navigation.toRoute
import com.lektvo.reader.domain.source.SourceBook
import com.lektvo.reader.ui.bookshelf.BookshelfScreen
import com.lektvo.reader.ui.common.containerViewModel
import com.lektvo.reader.ui.common.theme.Motion
import com.lektvo.reader.ui.import.ImportScreen
import com.lektvo.reader.ui.reader.ReaderScreen
import com.lektvo.reader.ui.reader.ReaderViewModel
import com.lektvo.reader.ui.rss.RssArticleScreen
import com.lektvo.reader.ui.rss.RssFeedScreen
import com.lektvo.reader.ui.source.BookCacheScreen
import com.lektvo.reader.ui.source.SourceDebugScreen
import com.lektvo.reader.ui.source.SourceImportScreen
import com.lektvo.reader.ui.source.SourceListScreen
import com.lektvo.reader.ui.source.SourceSearchScreen
import com.lektvo.reader.ui.settings.SettingsScreen
import com.lektvo.reader.ui.recap.ReadingRecapScreen
import com.lektvo.reader.ui.memory.GlobalMemoryScreen
import com.lektvo.reader.ui.keepsake.KeepsakeScreen
import com.lektvo.reader.ui.keepsake.MeScreen
import kotlinx.serialization.Serializable

object Routes {
    const val SUBSCRIPTIONS = "subscriptions"
    const val SHELF = "shelf"
    const val IMPORT = "import"
    const val ME = "me"
    const val SETTINGS = "settings"
    const val MEMORY = "memory"
    const val KEEPSAKE = "keepsake/{bookId}/{round}"
    fun keepsake(bookId: String, round: Int) = "keepsake/$bookId/$round"
    const val RECAP = "recap/{bookId}"
    fun recap(bookId: String) = "recap/$bookId"
    const val DETAIL = "details/{bookId}"
    const val READER = "reader/{bookId}"
    fun reader(bookId: String) = "reader/$bookId"

    const val SOURCES = "sources"
    const val SOURCE_IMPORT = "source-import?link={link}"
    fun sourceImport(link: String? = null): String =
        if (link.isNullOrBlank()) "source-import" else "source-import?link=${Uri.encode(link)}"

    const val SOURCE_SEARCH = "source-search"

    const val RSS_FEED = "rss-feed/{sourceUrl}?name={name}"
    fun rssFeed(sourceUrl: String, name: String) = "rss-feed/${Uri.encode(sourceUrl)}?name=${Uri.encode(name)}"

    const val RSS_ARTICLE = "rss-article/{sourceUrl}?url={url}&title={title}"
    fun rssArticle(sourceUrl: String, url: String, title: String) =
        "rss-article/${Uri.encode(sourceUrl)}?url=${Uri.encode(url)}&title=${Uri.encode(title)}"

    const val BOOK_CACHE = "book-cache/{bookId}"
    fun bookCache(bookId: String) = "book-cache/$bookId"

    const val SOURCE_DEBUG = "source-debug?sourceUrl={sourceUrl}&name={name}"
    fun sourceDebug(sourceUrl: String, name: String): String =
        "source-debug?sourceUrl=${Uri.encode(sourceUrl)}&name=${Uri.encode(name)}"
}

@Serializable
private data class PreviewRoute(
    val sourceId: String,
    val bookUrl: String,
    val title: String,
    val author: String? = null,
    val coverUrl: String? = null,
    val intro: String? = null,
)

@Composable
fun LektvoNavHost() {
    val navController = rememberNavController()
    val container = LocalAppContainer.current
    val legadoLink by container.legadoLink.collectAsStateWithLifecycle()
    val openBookId by container.openBookId.collectAsStateWithLifecycle()

    // 一键导入链接：进入导入页并带上原始链接，消费后清空，避免返回时重复弹入
    LaunchedEffect(legadoLink) {
        val link = legadoLink
        if (link != null) {
            navController.navigate(Routes.sourceImport(link)) { launchSingleTop = true }
            container.consumeLegadoLink()
        }
    }

    // 养书达标通知点击跳转：直达对应书籍的前情回顾页
    LaunchedEffect(openBookId) {
        val bookId = openBookId
        if (bookId != null) {
            navController.navigate(Routes.recap(bookId)) { launchSingleTop = true }
            container.consumeOpenBook()
        }
    }

    val entry by navController.currentBackStackEntryAsState()
    val selected = entry?.destination?.route
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f)) { LektvoGraph(navController) }
        if (selected in destinations.keys) {
            PaperNavigation(selected) { route ->
                if (route != selected) navController.navigate(route) {
                    popUpTo(Routes.SHELF) { saveState = true }
                    launchSingleTop = true
                    restoreState = true
                }
            }
        }
    }
}

private val destinations = linkedMapOf(
    Routes.SHELF to ("书架" to Icons.Outlined.LibraryBooks),
    Routes.SOURCE_SEARCH to ("搜书" to Icons.Outlined.Search),
    Routes.MEMORY to ("拾遗" to Icons.Outlined.BookmarkBorder),
    Routes.ME to ("我的" to Icons.Outlined.Person),
)

@Composable
private fun PaperNavigation(selected: String?, navigate: (String) -> Unit) {
    Surface {
        Column(Modifier.navigationBarsPadding()) {
            HorizontalDivider(thickness = 0.5.dp)
            Row(Modifier.fillMaxWidth()) {
                destinations.forEach { (route, item) ->
                    val active = route == selected
                    val color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    Column(
                        modifier = Modifier.weight(1f).selectable(active, role = Role.Tab) { navigate(route) }
                            .padding(vertical = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(item.second, null, tint = color)
                        Text(item.first, color = color, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}

@Composable
private fun LektvoGraph(navController: androidx.navigation.NavHostController) {
    NavHost(
        navController = navController,
        startDestination = Routes.SHELF,
        enterTransition = { slideInHorizontally(tween(Motion.MEDIUM)) { it / 6 } + fadeIn(tween(Motion.MEDIUM)) },
        exitTransition = { fadeOut(tween(Motion.FAST)) },
        popEnterTransition = { fadeIn(tween(Motion.MEDIUM)) },
        popExitTransition = { slideOutHorizontally(tween(Motion.MEDIUM)) { it / 6 } + fadeOut(tween(Motion.FAST)) },
    ) {
        composable(Routes.SHELF) {
            BookshelfScreen(
                onOpenBook = { bookId -> navController.navigate(Routes.reader(bookId)) },
                onOpenRecap = { bookId -> navController.navigate(Routes.recap(bookId)) },
                onImport = { navController.navigate(Routes.IMPORT) },
                onDetails = { navController.navigate("details/$it") },
                onOpenSources = { navController.navigate(Routes.SOURCES) },
            )
        }
        composable(Routes.IMPORT) {
            ImportScreen(
                onCommitted = {
                    navController.popBackStack(Routes.SHELF, inclusive = false)
                },
                onCancel = { navController.popBackStack() },
            )
        }
        composable(Routes.SOURCES) {
            SourceListScreen(
                onBack = { navController.popBackStack() },
                onImport = { navController.navigate(Routes.sourceImport()) },
                onDebug = { sourceUrl, name -> navController.navigate(Routes.sourceDebug(sourceUrl, name)) },
                onOpenFeed = { sourceUrl, name -> navController.navigate(Routes.rssFeed(sourceUrl, name)) },
                onSearch = { navController.navigate(Routes.SOURCE_SEARCH) },
            )
        }
        composable(
            route = Routes.SOURCE_IMPORT,
            arguments = listOf(
                navArgument("link") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
            ),
        ) { entry ->
            SourceImportScreen(
                initialLink = entry.arguments?.getString("link"),
                onBack = { navController.popBackStack() },
            )
        }
        composable(
            route = Routes.SOURCE_DEBUG,
            arguments = listOf(
                navArgument("sourceUrl") { type = NavType.StringType },
                navArgument("name") {
                    type = NavType.StringType
                    defaultValue = ""
                },
            ),
        ) { entry ->
            SourceDebugScreen(
                sourceUrl = entry.arguments?.getString("sourceUrl").orEmpty(),
                sourceName = entry.arguments?.getString("name").orEmpty(),
                onBack = { navController.popBackStack() },
            )
        }
        composable(Routes.SOURCE_SEARCH) {
            SourceSearchScreen(
                onManage = { navController.navigate(Routes.SOURCES) },
                onImport = { navController.navigate(Routes.sourceImport()) },
                onOpenBook = { bookId ->
                    navController.navigate(Routes.reader(bookId))
                },
                onPreviewBook = { hit ->
                    navController.navigate(
                        PreviewRoute(hit.sourceId, hit.book.bookUrl, hit.book.name, hit.book.author, hit.book.coverUrl, hit.book.intro),
                    ) { launchSingleTop = true }
                },
                onOpenSubscriptions = { navController.navigate(Routes.SUBSCRIPTIONS) },
            )
        }
        composable<PreviewRoute> { entry ->
            val route = entry.toRoute<PreviewRoute>()
            val reader = containerViewModel { container ->
                ReaderViewModel(container, SourceBook(route.sourceId, route.title, route.author, route.bookUrl, route.coverUrl, route.intro))
            }
            ReaderScreen(
                viewModel = reader,
                onBack = { navController.popBackStack() },
                onPreviewAdded = { id ->
                    if (navController.currentBackStackEntry == entry) {
                        navController.navigate(Routes.reader(id)) {
                            popUpTo(entry.destination.id) { inclusive = true }
                        }
                    }
                },
            )
        }
        composable(
            route = Routes.RSS_FEED,
            arguments = listOf(
                navArgument("sourceUrl") { type = NavType.StringType },
                navArgument("name") {
                    type = NavType.StringType
                    defaultValue = ""
                },
            ),
        ) { entry ->
            RssFeedScreen(
                sourceUrl = entry.arguments?.getString("sourceUrl").orEmpty(),
                sourceName = entry.arguments?.getString("name").orEmpty(),
                onBack = { navController.popBackStack() },
                onOpenArticle = { title, url ->
                    navController.navigate(
                        Routes.rssArticle(entry.arguments?.getString("sourceUrl").orEmpty(), url, title),
                    )
                },
            )
        }
        composable(
            route = Routes.RSS_ARTICLE,
            arguments = listOf(
                navArgument("sourceUrl") { type = NavType.StringType },
                navArgument("url") { type = NavType.StringType },
                navArgument("title") {
                    type = NavType.StringType
                    defaultValue = ""
                },
            ),
        ) { entry ->
            RssArticleScreen(
                sourceUrl = entry.arguments?.getString("sourceUrl").orEmpty(),
                articleUrl = entry.arguments?.getString("url").orEmpty(),
                title = entry.arguments?.getString("title").orEmpty(),
                onBack = { navController.popBackStack() },
            )
        }
        composable(
            route = Routes.BOOK_CACHE,
            arguments = listOf(navArgument("bookId") { type = NavType.StringType }),
        ) { entry ->
            BookCacheScreen(
                bookId = entry.arguments?.getString("bookId").orEmpty(),
                onBack = { navController.popBackStack() },
            )
        }
        composable(Routes.ME) {
            MeScreen(
                onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                onOpenBook = { bookId -> navController.navigate(Routes.reader(bookId)) },
                onOpenDetails = { bookId -> navController.navigate("details/$bookId") },
                onOpenKeepsake = { bookId, round -> navController.navigate(Routes.keepsake(bookId, round)) },
            )
        }
        composable(
            route = Routes.KEEPSAKE,
            arguments = listOf(
                navArgument("bookId") { type = NavType.StringType },
                navArgument("round") { type = NavType.IntType; defaultValue = 1 },
            ),
        ) { entry ->
            val id = entry.arguments?.getString("bookId").orEmpty()
            val round = entry.arguments?.getInt("round") ?: 1
            KeepsakeScreen(
                bookId = id,
                initialRound = round,
                onBack = { navController.popBackStack() },
                onOpenBook = { navController.navigate(Routes.reader(id)) },
            )
        }
        composable(Routes.SETTINGS) {
            SettingsScreen(
                onSources = { navController.navigate(Routes.SOURCES) },
                onBack = if (navController.previousBackStackEntry != null) ({ navController.popBackStack() }) else null,
            )
        }
        composable(Routes.MEMORY) { GlobalMemoryScreen(onBack = { navController.navigate(Routes.SHELF) }, onOpenBook = { navController.navigate(Routes.reader(it)) }) }
        composable(Routes.RECAP, arguments = listOf(navArgument("bookId") { type = NavType.StringType })) { entry ->
            val id = entry.arguments?.getString("bookId").orEmpty()
            ReadingRecapScreen(
                bookId = id,
                onBack = { navController.popBackStack() },
                onContinue = { navController.navigate(Routes.reader(id)) },
                onOpenMemory = {
                    navController.navigate("details/$id")
                    navController.currentBackStackEntry?.savedStateHandle?.set("openMemory", true)
                },
                onOpen = { bookId, chapter ->
                    navController.navigate(Routes.reader(bookId))
                    navController.currentBackStackEntry?.savedStateHandle?.set("jump", chapter)
                },
            )
        }
        composable(Routes.SUBSCRIPTIONS) {
            SubscriptionsScreen(
                onManage = { navController.navigate(Routes.SOURCES) },
                onImport = { navController.navigate(Routes.sourceImport()) },
                onOpen = { url, name -> navController.navigate(Routes.rssFeed(url, name)) },
            )
        }
        composable(Routes.DETAIL) { entry ->
            val id = entry.arguments?.getString("bookId").orEmpty()
            val openMemory by entry.savedStateHandle.getStateFlow("openMemory", false).collectAsStateWithLifecycle()
            com.lektvo.reader.ui.common.BookDetails(
                id = id,
                onBack = { navController.popBackStack() },
                onCache = { navController.navigate(Routes.bookCache(id)) },
                onDelete = { navController.popBackStack(Routes.SHELF, false) },
                onResumeMemory = {
                    val priorReader = navController.previousBackStackEntry?.takeIf {
                        it.destination.route == Routes.READER && it.arguments?.getString("bookId") == id
                    }
                    priorReader?.savedStateHandle?.set("restoreMemoryPosition", true)
                    navController.popBackStack()
                    if (priorReader == null) navController.navigate(Routes.reader(id))
                },
                onRelinkMemory = { recordId ->
                    navController.navigate(Routes.reader(id))
                    navController.currentBackStackEntry?.savedStateHandle?.set("relinkMemory", recordId)
                },
                onRecap = { navController.navigate(Routes.recap(id)) },
                onOpenKeepsake = { round -> navController.navigate(Routes.keepsake(id, round)) },
                openMemory = openMemory,
                onMemoryOpened = { entry.savedStateHandle["openMemory"] = false },
                onRead = { chapter ->
                    val previous = navController.previousBackStackEntry
                    navController.popBackStack()
                    if (previous?.destination?.route != Routes.READER) navController.navigate(Routes.reader(id))
                    if (chapter != null) navController.currentBackStackEntry?.savedStateHandle?.set("jump", chapter)
                },
            )
        }
        composable(
            route = Routes.READER,
            arguments = listOf(navArgument("bookId") { type = NavType.StringType }),
        ) { entry ->
            val bookId = entry.arguments?.getString("bookId").orEmpty()
            val jump by entry.savedStateHandle.getStateFlow<Int?>("jump", null).collectAsStateWithLifecycle()
            val relink by entry.savedStateHandle.getStateFlow<String?>("relinkMemory", null).collectAsStateWithLifecycle()
            val restoreMemoryPosition by entry.savedStateHandle.getStateFlow("restoreMemoryPosition", false).collectAsStateWithLifecycle()
            ReaderScreen(
                onDetails = { navController.navigate("details/$bookId") },
                onRecap = { navController.navigate(Routes.recap(bookId)) },
                onOpenKeepsake = { round -> navController.navigate(Routes.keepsake(bookId, round)) },
                selectedChapter = jump,
                onConsumed = { entry.savedStateHandle.set<Int?>("jump", null) },
                relinkRecordId = relink,
                restoreMemoryPosition = restoreMemoryPosition,
                onMemoryPositionRestored = { entry.savedStateHandle["restoreMemoryPosition"] = false },
                viewModel = containerViewModel { ReaderViewModel(it, bookId) },
                onBack = { navController.popBackStack() },
            )
        }
    }
}
