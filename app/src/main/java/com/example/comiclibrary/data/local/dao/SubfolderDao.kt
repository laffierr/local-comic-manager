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
    @Query("SELECT subfolders.* FROM subfolders JOIN local_comics ON localComicId = local_comics.id WHERE sourceType IN ('COLLECTION', 'UNCATEGORIZED')")
    fun observeManagedComics(): Flow<List<SubfolderEntity>>

    @Query("UPDATE subfolders SET rating = :rating WHERE folderUri = :uri")
    suspend fun setRating(uri: String, rating: Int?): Int

    @Query("UPDATE subfolders SET name = :name, coverUri = :coverUri, pageCount = :pageCount WHERE id = :id AND folderUri = :uri AND localComicId = :collectionId")
    suspend fun updateScannedMetadata(id: Long, uri: String, collectionId: Long, name: String, coverUri: String?, pageCount: Int)

    @Query("UPDATE subfolders SET folderUri = :uri, coverUri = :coverUri WHERE id = :id")
    suspend fun updateLocation(id: Long, uri: String, coverUri: String?)

    @Query("SELECT * FROM subfolders WHERE folderUri = :uri LIMIT 1")
    suspend fun findByUri(uri: String): SubfolderEntity?

    @Query("SELECT * FROM subfolders WHERE folderUri = :uri LIMIT 1")
    fun observeByUri(uri: String): Flow<SubfolderEntity?>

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

    @Query("SELECT * FROM subfolders WHERE localComicId = :localComicId AND (coverUri IS NULL OR coverUri = '' OR pageCount <= 0)")
    suspend fun getUnhydrated(localComicId: Long): List<SubfolderEntity>

    @Transaction
    suspend fun applyScanChanges(removed: List<SubfolderEntity>, changed: List<SubfolderEntity>) {
        if (removed.isNotEmpty()) deleteAll(removed)
        val newEntries = changed.filter { it.id == 0L }
        if (newEntries.isNotEmpty()) insertAll(newEntries)
        changed.filter { it.id != 0L }.forEach {
            updateScannedMetadata(it.id, it.folderUri, it.localComicId, it.name, it.coverUri, it.pageCount)
        }
    }

    @Query("SELECT subfolders.* FROM subfolders JOIN local_comics ON localComicId = local_comics.id WHERE sourceType IN ('COLLECTION', 'UNCATEGORIZED') AND (coverUri IS NULL OR coverUri = '' OR pageCount <= 0)")
    suspend fun getAllUnhydrated(): List<SubfolderEntity>

    @Transaction
    suspend fun hydrateCovers(covers: Map<String, String>) {
        covers.forEach { (uri, cover) -> hydrateCover(uri, cover) }
    }

    @Transaction
    suspend fun hydratePageMetadata(metadata: List<Triple<String, String, Int>>) {
        metadata.forEach { (uri, cover, pages) -> hydrateMetadata(uri, cover, pages) }
    }
}
