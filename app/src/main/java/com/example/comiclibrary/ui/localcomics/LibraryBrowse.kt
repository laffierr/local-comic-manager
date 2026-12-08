package com.example.comiclibrary.ui.localcomics

import com.example.comiclibrary.data.local.entity.SubfolderEntity
import com.example.comiclibrary.util.NaturalSort

internal data class AuthorSummary(val topTags: List<String>, val average: Double?)
internal data class FilteredWork(val comic: SubfolderEntity, val tagIds: Set<Long>)

internal enum class RatingBand(val label: String, private val scores: IntRange?) {
    Excellent("9–10 分", 9..10),
    VeryGood("7–8 分", 7..8),
    Good("5–6 分", 5..6),
    Fair("3–4 分", 3..4),
    Low("1–2 分", 1..2),
    Unrated("未评分", null);

    fun matches(rating: Int?): Boolean = if (scores == null) rating == null
        else rating != null && rating in scores
}

internal enum class ComicOrder(val label: String) {
    Rating("按评分"), Pages("按页数")
}

internal fun <T> comicComparator(
    order: ComicOrder,
    rating: (T) -> Int?,
    pages: (T) -> Int,
    name: (T) -> String
): Comparator<T> {
    val byRating = compareByDescending<T> { rating(it) ?: 0 }
    val primary = when (order) {
        ComicOrder.Rating -> byRating
        ComicOrder.Pages -> compareByDescending<T>(pages).then(byRating)
    }
    return primary.then(compareBy(NaturalSort.comparator(), name))
}
