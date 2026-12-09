package com.lektvo.reader.ui.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.lektvo.reader.ui.bookshelf.BookshelfScreen
import com.lektvo.reader.ui.import.ImportScreen
import com.lektvo.reader.ui.reader.ReaderScreen

object Routes {
    const val SHELF = "shelf"
    const val IMPORT = "import"
    const val READER = "reader/{bookId}"
    fun reader(bookId: String) = "reader/$bookId"
}

@Composable
fun LektvoNavHost() {
    val navController = rememberNavController()

    NavHost(navController = navController, startDestination = Routes.SHELF) {
        composable(Routes.SHELF) {
            BookshelfScreen(
                onOpenBook = { bookId -> navController.navigate(Routes.reader(bookId)) },
                onImport = { navController.navigate(Routes.IMPORT) },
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
