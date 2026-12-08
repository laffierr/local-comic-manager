package com.example.comiclibrary.ui.navigation

sealed class Screen(val route: String) {
    object Home : Screen("home")
    object LocalComics : Screen("local-comics")
    object LocalComicDetail : Screen("local-comics/{localComicId}") {
        fun createRoute(localComicId: Long) = "local-comics/$localComicId"
    }
    object ComicDetail : Screen("comic/{comicId}") {
        fun createRoute(comicId: Long) = "comic/$comicId"
    }
    object Reader : Screen("reader/{comicId}") {
        fun createRoute(comicId: Long) = "reader/$comicId"
    }
    object LocalReader : Screen("local-reader/{localComicId}/{folderUri}") {
        fun createRoute(localComicId: Long, folderUri: String): String {
            val encoded = android.net.Uri.encode(folderUri)
            return "local-reader/$localComicId/$encoded"
        }
    }
    object LocalComicTags : Screen("local-comic-tags/{folderUri}") {
        fun createRoute(folderUri: String) = "local-comic-tags/${android.net.Uri.encode(folderUri)}"
    }
    object LocalTagLibrary : Screen("local-tag-library")
    object Tags : Screen("tags")
    object TagComics : Screen("tag-comics/{tagId}/{tagName}") {
        fun createRoute(tagId: Long?, tagName: String): String {
            val encoded = android.net.Uri.encode(tagName)
            return "tag-comics/${tagId ?: -1}/$encoded"
        }
    }
}
