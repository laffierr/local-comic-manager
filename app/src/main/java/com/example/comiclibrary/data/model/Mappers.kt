package com.example.comiclibrary.data.model

import com.example.comiclibrary.data.local.entity.ComicEntity
import com.example.comiclibrary.data.local.entity.ComicWithTags
import com.example.comiclibrary.data.local.entity.LocalComicEntity
import com.example.comiclibrary.data.local.entity.TagEntity
import com.example.comiclibrary.domain.model.Comic
import com.example.comiclibrary.domain.model.LocalComic
import com.example.comiclibrary.domain.model.Tag

fun ComicWithTags.toDomain(): Comic = Comic(
    id = comic.id,
    title = comic.title,
    folderUri = comic.folderUri,
    coverUri = comic.coverUri,
    pageCount = comic.pageCount,
    addedAtMillis = comic.addedAtMillis,
    lastReadAtMillis = comic.lastReadAtMillis,
    isFavorite = comic.isFavorite,
    tags = tags.map { it.name }
)

fun ComicEntity.toDomain(tags: List<String> = emptyList()): Comic = Comic(
    id = id,
    title = title,
    folderUri = folderUri,
    coverUri = coverUri,
    pageCount = pageCount,
    addedAtMillis = addedAtMillis,
    lastReadAtMillis = lastReadAtMillis,
    isFavorite = isFavorite,
    tags = tags
)

fun LocalComicEntity.toDomain(): LocalComic = LocalComic(
    id = id,
    name = name,
    description = description,
    folderUri = folderUri,
    sourceType = sourceType,
    createdAtMillis = createdAtMillis
)

fun TagEntity.toDomain(): Tag = Tag(id = id, name = name)
