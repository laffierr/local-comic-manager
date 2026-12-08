package com.example.comiclibrary.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "local_comics",
    indices = [Index(value = ["name"], unique = true)]
)
data class LocalComicEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,

    @ColumnInfo(name = "name")
    val name: String,

    @ColumnInfo(name = "description")
    val description: String = "",

    @ColumnInfo(name = "folderUri")
    val folderUri: String,

    @ColumnInfo(name = "sourceType")
    val sourceType: String = "MANUAL",

    @ColumnInfo(name = "createdAtMillis")
    val createdAtMillis: Long = System.currentTimeMillis()
)
