package com.lektvo.reader.ui.navigation

import android.net.Uri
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
import com.lektvo.reader.ui.bookshelf.BookshelfScreen
import com.lektvo.reader.ui.common.theme.Motion
import com.lektvo.reader.ui.import.ImportScreen
import com.lektvo.reader.ui.reader.ReaderScreen
import com.lektvo.reader.ui.rss.RssArticleScreen
import com.lektvo.reader.ui.rss.RssFeedScreen
import com.lektvo.reader.ui.source.BookCacheScreen
import com.lektvo.reader.ui.source.SourceDebugScreen
import com.lektvo.reader.ui.source.SourceImportScreen
import com.lektvo.reader.ui.source.SourceListScreen
import com.lektvo.reader.ui.source.SourceSearchScreen
import com.lektvo.reader.ui.settings.SettingsScreen

object Routes {
    const val SHELF = "shelf"
    const val IMPORT = "import"
    const val SETTINGS = "settings"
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

@Composable
fun LektvoNavHost() {
    val navController = rememberNavController()
    val container = LocalAppContainer.current
    val legadoLink by container.legadoLink.collectAsStateWithLifecycle()

    // 一键导入链接：进入导入页并带上原始链接，消费后清空，避免返回时重复弹入
    LaunchedEffect(legadoLink) {
        val link = legadoLink
        if (link != null) {
            navController.navigate(Routes.sourceImport(link)) { launchSingleTop = true }
            container.consumeLegadoLink()
        }
    }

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
                onImport = { navController.navigate(Routes.IMPORT) },
                onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                onOpenSources = { navController.navigate(Routes.SOURCES) },
                onManageCache = { bookId -> navController.navigate(Routes.bookCache(bookId)) },
                onOpenSearch = { navController.navigate(Routes.SOURCE_SEARCH) },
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
                onBack = { navController.popBackStack() },
                onOpenBook = { bookId ->
                    navController.navigate(Routes.reader(bookId)) {
                        popUpTo(Routes.SHELF)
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
        composable(Routes.SETTINGS) {
            SettingsScreen(onBack = { navController.popBackStack() })
        }
        composable(
            route = Routes.READER,
            arguments = listOf(navArgument("bookId") { type = NavType.StringType }),
        ) { entry ->
            val bookId = entry.arguments?.getString("bookId").orEmpty()
            ReaderScreen(
                bookId = bookId,
                onBack = { navController.popBackStack() },
            )
        }
    }
}
