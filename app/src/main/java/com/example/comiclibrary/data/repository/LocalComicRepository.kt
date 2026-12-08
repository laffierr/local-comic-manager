package com.example.comiclibrary.data.repository

import com.example.comiclibrary.domain.model.LocalComic
import com.example.comiclibrary.domain.model.CollectionLocationChange
import com.example.comiclibrary.util.ScannedSubfolder
import kotlinx.coroutines.flow.Flow

interface LocalComicRepository {
    fun observeAll(): Flow<List<LocalComic>>
    fun observeById(id: Long): Flow<LocalComic?>
    fun observeManaged(): Flow<List<LocalComic>>
    suspend fun create(name: String, description: String, folderUri: String, sourceType: String = "MANUAL"): Long
    suspend fun update(id: Long, name: String, description: String)
    suspend fun updateFolderUri(id: Long, folderUri: String)
    suspend fun updateCollectionLocation(change: CollectionLocationChange)
    suspend fun delete(id: Long)
    suspend fun findByName(name: String): LocalComic?
    suspend fun deleteAllManaged()
    suspend fun count(): Int
    fun observeSubfolders(localComicId: Long): Flow<List<ScannedSubfolder>>
    suspend fun refreshSubfolders(localComicId: Long, folderUri: String)
    suspend fun relocateSubfolder(sourceUri: String, targetId: Long, name: String, newUri: String, manuallyAssigned: Boolean? = null)
    fun observeRating(uri: String): Flow<Int?>
    suspend fun setRating(uri: String, rating: Int?)
    suspend fun deleteSubfolderByUri(folderUri: String)
    suspend fun insertSubfolder(localComicId: Long, name: String, folderUri: String, coverUri: String?, pageCount: Int)
}
