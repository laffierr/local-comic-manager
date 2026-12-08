package com.example.comiclibrary.data.local.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import com.example.comiclibrary.data.local.entity.LocalComicEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface LocalComicDao {

    @Query("SELECT * FROM local_comics ORDER BY name ASC")
    fun observeAll(): Flow<List<LocalComicEntity>>

    @Query("SELECT * FROM local_comics WHERE id = :id")
    fun observeById(id: Long): Flow<LocalComicEntity?>

    @Insert
    suspend fun insert(localComic: LocalComicEntity): Long

    @Update
    suspend fun update(localComic: LocalComicEntity)

    @Delete
    suspend fun delete(localComic: LocalComicEntity)

    @Query("DELETE FROM local_comics WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("UPDATE local_comics SET name = :name, description = :description WHERE id = :id")
    suspend fun updateNameAndDescription(id: Long, name: String, description: String)

    @Query("UPDATE local_comics SET folderUri = :folderUri WHERE id = :id")
    suspend fun updateFolderUri(id: Long, folderUri: String)

    @Query("SELECT * FROM local_comics WHERE sourceType = :sourceType ORDER BY name ASC")
    fun observeBySourceType(sourceType: String): Flow<List<LocalComicEntity>>

    @Query("SELECT * FROM local_comics WHERE sourceType IN ('COLLECTION', 'UNCATEGORIZED') ORDER BY CASE WHEN sourceType = 'UNCATEGORIZED' THEN 0 ELSE 1 END, name ASC")
    fun observeManaged(): Flow<List<LocalComicEntity>>

    @Query("SELECT * FROM local_comics WHERE name = :name LIMIT 1")
    suspend fun findByName(name: String): LocalComicEntity?

    @Query("SELECT * FROM local_comics WHERE folderUri = :folderUri LIMIT 1")
    suspend fun findByFolderUri(folderUri: String): LocalComicEntity?

    @Query("DELETE FROM local_comics WHERE sourceType IN ('COLLECTION', 'UNCATEGORIZED')")
    suspend fun deleteAllManaged()

    @Query("SELECT COUNT(*) FROM local_comics")
    suspend fun count(): Int
}
