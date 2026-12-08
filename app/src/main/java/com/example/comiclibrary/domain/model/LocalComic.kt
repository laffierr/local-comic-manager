package com.example.comiclibrary.domain.model

data class LocalComic(
    val id: Long,
    val name: String,
    val description: String,
    val folderUri: String,
    val sourceType: String = "MANUAL",
    val createdAtMillis: Long
)
