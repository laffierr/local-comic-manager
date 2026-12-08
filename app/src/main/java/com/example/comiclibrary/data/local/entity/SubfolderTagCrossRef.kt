package com.example.comiclibrary.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

/**
 * 子漫画（合集中的单本漫画）与标签的交叉引用。
 *
 * 用 [folderUri] 而非 subfolderId 关联，因为 SubfolderEntity 在重新扫描时
 * 会被 Delete + Insert 重建，导致 ID 变化，而 folderUri 是物理路径，稳定不变。
 */
@Entity(
    tableName = "subfolder_tag_cross_ref",
    primaryKeys = ["folderUri", "tagId"],
    foreignKeys = [
        ForeignKey(
            entity = TagEntity::class,
            parentColumns = ["id"],
            childColumns = ["tagId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("folderUri"), Index("tagId")]
)
data class SubfolderTagCrossRef(
    @ColumnInfo(name = "folderUri")
    val folderUri: String,

    @ColumnInfo(name = "tagId")
    val tagId: Long
)
