package com.example.comiclibrary.ui.tags

import com.example.comiclibrary.data.local.entity.TagEntity
import com.example.comiclibrary.ui.localcomics.AuthorSearchKeys

internal class TagNameSearch(private val tags: List<TagEntity>) {
    private val index by lazy { tags.map { it to AuthorSearchKeys.forName(it.name) } }

    fun filter(query: String): List<TagEntity> {
        val key = AuthorSearchKeys.normalize(query)
        if (key.isEmpty()) return tags
        return index.mapNotNull { (tag, keys) ->
            matchTagName(keys, key)?.let { rank -> tag to rank }
        }.sortedBy { it.second }.map { it.first }
    }
}

internal fun matchTagName(keys: Set<String>, query: String): Int? {
    if (query.isEmpty()) return 0
    if (query in keys) return 0
    if (keys.any { query in it }) return 1
    if (query.length < 2) return null
    return if (keys.any { name ->
        var next = 0
        name.any { character ->
            if (character == query[next]) next++
            next == query.length
        }
    }) 2 else null
}
