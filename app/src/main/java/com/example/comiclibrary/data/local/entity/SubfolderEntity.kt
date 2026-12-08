package com.example.comiclibrary.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "subfolders",
    foreignKeys = [
        ForeignKey(
            entity = LocalComicEntity::class,
            parentColumns = ["id"],
            childColumns = ["localComicId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["localComicId"])]
)
data class SubfolderEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,

    @ColumnInfo(name = "localComicId")
    val localComicId: Long,

    @ColumnInfo(name = "name")
    val name: String,

    @ColumnInfo(name = "folderUri")
    val folderUri: String,

    @ColumnInfo(name = "coverUri")
    val coverUri: String?,

    @ColumnInfo(name = "pageCount")
    val pageCount: Int,

    val rating: Int? = null,

    @ColumnInfo(defaultValue = "0")
    val manuallyAssigned: Boolean = false
)
