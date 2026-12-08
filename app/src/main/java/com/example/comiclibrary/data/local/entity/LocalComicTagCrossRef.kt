package com.example.comiclibrary.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

@Entity(
    tableName = "local_comic_tag_cross_ref",
    primaryKeys = ["localComicId", "tagId"],
    foreignKeys = [
        ForeignKey(
            entity = LocalComicEntity::class,
            parentColumns = ["id"],
            childColumns = ["localComicId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = TagEntity::class,
            parentColumns = ["id"],
            childColumns = ["tagId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("localComicId"), Index("tagId")]
)
data class LocalComicTagCrossRef(
    @ColumnInfo(name = "localComicId")
    val localComicId: Long,

    @ColumnInfo(name = "tagId")
    val tagId: Long
)
