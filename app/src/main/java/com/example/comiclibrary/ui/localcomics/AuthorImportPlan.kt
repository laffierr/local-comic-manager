package com.example.comiclibrary.ui.localcomics

import com.example.comiclibrary.util.RootFolderScanner

internal data class AuthorRecord(val id: String, val author: String)

internal data class IndexedComic(
    val id: String, val uri: String, val collection: String, val manuallyAssigned: Boolean = false,
    val fileName: String = id
)

internal data class ExistingAuthorCopy(val uri: String, val fileName: String)

internal data class AuthorImportSource(val fileName: String, val parentUri: String)

internal data class DuplicateCopy(val sourceName: String, val retained: ExistingAuthorCopy)

internal data class AuthorImportItem(
    val id: String,
    val author: String,
    val source: String? = null,
    val issue: String? = null,
    val manualCollection: String? = null,
    val duplicate: DuplicateCopy? = null,
    val importSource: AuthorImportSource? = null
)

internal fun planAuthorImport(
    records: List<AuthorRecord>,
    comics: List<IndexedComic>,
    sourceCollection: String? = null,
    destinationCopies: Map<Pair<String, String>, ExistingAuthorCopy> = emptyMap()
): List<AuthorImportItem> {
    val comicsById = comics.filter { sourceCollection == null || it.collection == sourceCollection }
        .distinctBy { it.uri }.groupBy { it.id }
    val recordsById = records.groupBy { it.id }
    return recordsById.flatMap { (id, rows) ->
        val authors = rows.map { it.author }.distinct()
        val author = authors.joinToString("、")
        val matches = comicsById[id].orEmpty()
        val match = matches.singleOrNull()
        val invalidRecord = when {
            !AUTHOR_IMPORT_ID.matches(id) -> "编号无效"
            authors.size != 1 -> "同一编号对应多个作者"
            author.isBlank() -> "对应表缺少作者名"
            author == RootFolderScanner.UNCATEGORIZED_NAME -> "作者名与系统未分类目录同名"
            else -> null
        }
        val retained = destinationCopies[author to id]
        if (invalidRecord == null && sourceCollection != null && retained != null && matches.isNotEmpty()) {
            return@flatMap matches.filter { it.uri != retained.uri }.map { copy ->
                AuthorImportItem(id, author, copy.uri, manualCollection = sourceCollection.takeIf { copy.manuallyAssigned },
                    duplicate = DuplicateCopy(copy.fileName, retained))
            }
        }
        val issue = invalidRecord ?: when {
            matches.isEmpty() -> sourceCollection?.let { "「$it」中未找到漫画" } ?: "未找到漫画"
            match == null -> if (matches.any { it.collection == author })
                "目标已有同编号漫画，其他位置也存在副本，已跳过"
                else "多个位置存在同编号漫画，已跳过"
            match.collection == author -> "已在作者合集"
            else -> null
        }
        listOf(AuthorImportItem(
            id, author, match?.uri?.takeIf { issue == null }, issue,
            match?.collection?.takeIf { issue == null && match.manuallyAssigned }
        ))
    }
}

private val AUTHOR_IMPORT_ID = Regex("[0-9]{1,32}")
