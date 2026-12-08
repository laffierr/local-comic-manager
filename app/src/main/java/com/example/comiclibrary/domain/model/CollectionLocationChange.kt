package com.example.comiclibrary.domain.model

data class CollectionLocationChange(
    val id: Long,
    val name: String,
    val description: String,
    val folderUri: String,
    val comicUris: Map<String, String>
)
