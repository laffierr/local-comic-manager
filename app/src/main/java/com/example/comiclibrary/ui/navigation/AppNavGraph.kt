package com.example.comiclibrary.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.example.comiclibrary.ui.comicdetail.ComicDetailScreen
import com.example.comiclibrary.ui.localcomics.LocalComicDetailScreen
import com.example.comiclibrary.ui.localcomics.LocalComicsScreen
import com.example.comiclibrary.ui.reader.ReaderScreen
import com.example.comiclibrary.ui.tagcomics.TagComicsScreen
import com.example.comiclibrary.ui.tags.TagScreen
import com.example.comiclibrary.ui.tags.LocalComicTagsScreen

@Composable
fun AppNavGraph(
    navController: NavHostController,
    onThemeSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    NavHost(
        navController = navController,
        startDestination = Screen.LocalComics.route,
        modifier = modifier
    ) {
        composable(Screen.LocalComics.route) {
            LocalComicsScreen(
                onClick = { localComicId ->
                    navController.navigate(Screen.LocalComicDetail.createRoute(localComicId))
                },
                onReadComic = { authorId, folderUri ->
                    navController.navigate(Screen.LocalReader.createRoute(authorId, folderUri))
                },
                onNavigateToTags = {
                    navController.navigate(Screen.LocalTagLibrary.route)
                },
                onEditComicTags = { folderUri -> navController.navigate(Screen.LocalComicTags.createRoute(folderUri)) },
                onThemeSettings = onThemeSettings
            )
        }

        composable(
            route = Screen.LocalComicDetail.route,
            arguments = listOf(navArgument("localComicId") { type = NavType.LongType })
        ) { backStackEntry ->
            val localComicId = backStackEntry.arguments?.getLong("localComicId") ?: return@composable
            LocalComicDetailScreen(
                onBack = { navController.popBackStack() },
                onEditTags = { folderUri -> navController.navigate(Screen.LocalComicTags.createRoute(folderUri)) },
                onSubfolderClick = { folderUri, _ ->
                    navController.navigate(Screen.LocalReader.createRoute(localComicId, folderUri))
                }
            )
        }

        composable(
            route = Screen.ComicDetail.route,
            arguments = listOf(navArgument("comicId") { type = NavType.LongType })
        ) { backStackEntry ->
            val comicId = backStackEntry.arguments?.getLong("comicId") ?: return@composable
            ComicDetailScreen(
                onBack = { navController.popBackStack() },
                onDeleted = { navController.popBackStack() },
                onStartReading = { id ->
                    navController.navigate(Screen.Reader.createRoute(id))
                },
                onNavigateToTags = {
                    navController.navigate(Screen.Tags.route)
                }
            )
        }

        composable(
            route = Screen.Reader.route,
            arguments = listOf(navArgument("comicId") { type = NavType.LongType })
        ) {
            ReaderScreen(
                onBack = { navController.popBackStack() }
            )
        }

        composable(
            route = Screen.LocalReader.route,
            arguments = listOf(
                navArgument("localComicId") { type = NavType.LongType },
                navArgument("folderUri") { type = NavType.StringType }
            )
        ) {
            ReaderScreen(
                onBack = { navController.popBackStack() },
                onEditTags = { folderUri -> navController.navigate(Screen.LocalComicTags.createRoute(folderUri)) }
            )
        }

        composable(
            route = Screen.LocalComicTags.route,
            arguments = listOf(navArgument("folderUri") { type = NavType.StringType })
        ) {
            LocalComicTagsScreen(onBack = { navController.popBackStack() })
        }

        composable(
            route = Screen.TagComics.route,
            arguments = listOf(
                navArgument("tagId") { type = NavType.LongType },
                navArgument("tagName") { type = NavType.StringType }
            )
        ) { backStackEntry ->
            val tagName = backStackEntry.arguments?.getString("tagName") ?: ""
            TagComicsScreen(
                onBack = { navController.popBackStack() },
                onComicClick = { comicId ->
                    navController.navigate(Screen.ComicDetail.createRoute(comicId))
                }
            )
        }

        composable(Screen.LocalTagLibrary.route) {
            LocalComicTagsScreen(onBack = { navController.popBackStack() })
        }

        composable(Screen.Tags.route) {
            TagScreen(
                onBack = { navController.popBackStack() }
            )
        }
    }
}
