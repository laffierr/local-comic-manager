package com.example.comiclibrary.ui.localcomics

import com.example.comiclibrary.util.RootFolderScanner

internal data class AuthorRecord(val id: String, val author: String)

internal data class IndexedComic(val id: String, val uri: String, val collection: String)

internal data class AuthorImportItem(
    val id: String,
    val author: String,
    val source: String? = null,
    val issue: String? = null
)

internal fun planAuthorImport(
    records: List<AuthorRecord>,
    comics: List<IndexedComic>
): List<AuthorImportItem> {
    val comicsById = comics.distinctBy { it.uri }.groupBy { it.id }
    val recordsById = records.groupBy { it.id }
    return recordsById.map { (id, rows) ->
        val authors = rows.map { it.author }.distinct()
        val author = authors.joinToString("、")
        val matches = comicsById[id].orEmpty()
        val match = matches.singleOrNull()
        val issue = when {
            !AUTHOR_IMPORT_ID.matches(id) -> "编号无效"
            authors.size != 1 -> "同一编号对应多个作者"
            !validCollectionName(author) || author == RootFolderScanner.UNCATEGORIZED_NAME -> "作者名不能用作合集名"
            matches.isEmpty() -> "未找到漫画"
            match == null -> "有多个同编号文件夹"
            match.collection == author -> "已在作者合集"
            else -> null
        }
        AuthorImportItem(id, author, match?.uri?.takeIf { issue == null }, issue)
    }
}

private val AUTHOR_IMPORT_ID = Regex("[0-9]{1,32}")
