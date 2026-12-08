package com.example.comiclibrary.data.local.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.example.comiclibrary.data.local.entity.SubfolderEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface SubfolderDao {
    @Query("SELECT * FROM subfolders WHERE folderUri = :uri LIMIT 1")
    suspend fun findByUri(uri: String): SubfolderEntity?

    @Query("SELECT * FROM subfolders WHERE localComicId = :localComicId ORDER BY name ASC")
    fun observeByLocalComicId(localComicId: Long): Flow<List<SubfolderEntity>>

    @Query("SELECT * FROM subfolders WHERE localComicId = :localComicId ORDER BY name ASC")
    suspend fun getByLocalComicIdSnapshot(localComicId: Long): List<SubfolderEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(subfolders: List<SubfolderEntity>)

    @Transaction
    suspend fun replaceForCollection(localComicId: Long, subfolders: List<SubfolderEntity>) {
        deleteByLocalComicId(localComicId)
        insertAll(subfolders)
    }

    @Query("DELETE FROM subfolders WHERE localComicId = :localComicId")
    suspend fun deleteByLocalComicId(localComicId: Long)

    @Delete
    suspend fun deleteAll(subfolders: List<SubfolderEntity>)

    @Query("UPDATE subfolders SET coverUri = :coverUri, pageCount = :pageCount WHERE folderUri = :folderUri")
    suspend fun hydrateMetadata(folderUri: String, coverUri: String, pageCount: Int)

    @Query("UPDATE subfolders SET coverUri = :coverUri WHERE folderUri = :folderUri")
    suspend fun hydrateCover(folderUri: String, coverUri: String)

    @Query("DELETE FROM subfolders WHERE folderUri = :folderUri")
    suspend fun deleteByFolderUri(folderUri: String)

    @Query("SELECT * FROM subfolders WHERE localComicId = :localComicId AND (coverUri IS NULL OR coverUri = '')")
    suspend fun getUnhydrated(localComicId: Long): List<SubfolderEntity>

    @Transaction
    suspend fun applyScanChanges(removed: List<SubfolderEntity>, changed: List<SubfolderEntity>) {
        if (removed.isNotEmpty()) deleteAll(removed)
        if (changed.isNotEmpty()) insertAll(changed)
    }

    @Transaction
    suspend fun hydrateCovers(covers: Map<String, String>) {
        covers.forEach { (uri, cover) -> hydrateCover(uri, cover) }
    }
}
