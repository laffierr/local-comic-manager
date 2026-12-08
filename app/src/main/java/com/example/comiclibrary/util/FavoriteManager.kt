package com.example.comiclibrary.util

import com.example.comiclibrary.data.repository.ComicRepository
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class FavoriteManager @Inject constructor(
    private val comicRepository: ComicRepository
) {
    suspend fun toggleFavorite(comicId: Long, currentIsFavorite: Boolean) {
        comicRepository.setFavorite(comicId, !currentIsFavorite)
    }
}
