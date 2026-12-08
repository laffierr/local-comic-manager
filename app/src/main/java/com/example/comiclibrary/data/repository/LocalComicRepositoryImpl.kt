package com.example.comiclibrary.data.repository

import android.net.Uri
import android.provider.DocumentsContract
import androidx.room.withTransaction
import com.example.comiclibrary.data.local.AppDatabase
import com.example.comiclibrary.data.local.dao.LocalComicDao
import com.example.comiclibrary.data.local.dao.SubfolderDao
import com.example.comiclibrary.data.local.entity.LocalComicEntity
import com.example.comiclibrary.data.local.entity.SubfolderEntity
import com.example.comiclibrary.data.model.toDomain
import com.example.comiclibrary.domain.model.LocalComic
import com.example.comiclibrary.domain.model.CollectionLocationChange
import com.example.comiclibrary.util.ScannedSubfolder
import com.example.comiclibrary.util.SubfolderScanner
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LocalComicRepositoryImpl @Inject constructor(
    private val dao: LocalComicDao,
    private val subfolderDao: SubfolderDao,
    private val database: AppDatabase,
    private val scanner: SubfolderScanner
) : LocalComicRepository {

    override fun observeAll(): Flow<List<LocalComic>> =
        dao.observeAll().map { entities: List<LocalComicEntity> -> entities.map { entity: LocalComicEntity -> entity.toDomain() } }
            .distinctUntilChanged()

    override fun observeById(id: Long): Flow<LocalComic?> =
        dao.observeById(id).map { entity: LocalComicEntity? -> entity?.toDomain() }
            .distinctUntilChanged()

    override fun observeManaged(): Flow<List<LocalComic>> =
        dao.observeManaged().map { entities: List<LocalComicEntity> -> entities.map { entity: LocalComicEntity -> entity.toDomain() } }
            .distinctUntilChanged()

    override fun observeSubfolders(localComicId: Long): Flow<List<ScannedSubfolder>> =
        subfolderDao.observeByLocalComicId(localComicId).map { entities: List<SubfolderEntity> ->
            entities.map { e: SubfolderEntity ->
                ScannedSubfolder(
                    name = e.name,
                    uri = Uri.parse(e.folderUri),
                    coverUri = e.coverUri?.takeIf { it.isNotEmpty() },
                    pageCount = e.pageCount,
                    rating = e.rating,
                    manuallyAssigned = e.manuallyAssigned
                )
            }
        }.distinctUntilChanged()

    override suspend fun create(name: String, description: String, folderUri: String, sourceType: String): Long {
        return dao.insert(
            LocalComicEntity(
                name = name,
                description = description,
                folderUri = folderUri,
                sourceType = sourceType
            )
        )
    }

    override suspend fun update(id: Long, name: String, description: String) {
        dao.updateNameAndDescription(id, name, description)
    }

    override suspend fun updateFolderUri(id: Long, folderUri: String) {
        dao.updateFolderUri(id, folderUri)
    }

    override suspend fun updateCollectionLocation(change: CollectionLocationChange) {
        database.withTransaction {
            val comics = subfolderDao.getByLocalComicIdSnapshot(change.id)
            check(comics.all { it.folderUri in change.comicUris }) { "漫画目录已变化，请重新扫描后再改名" }
            dao.updateNameAndDescription(change.id, change.name, change.description)
            dao.updateFolderUri(change.id, change.folderUri)
            for (comic in comics) {
                val uri = change.comicUris.getValue(comic.folderUri)
                if (uri == comic.folderUri) continue
                subfolderDao.updateLocation(comic.id, uri, null)
                database.tagDao().moveSubfolderTags(comic.folderUri, uri)
            }
        }
    }

    override suspend fun delete(id: Long) {
        dao.deleteById(id)
    }

    override suspend fun deleteAllManaged() {
        dao.deleteAllManaged()
    }

    override suspend fun count(): Int = dao.count()

    override suspend fun findByName(name: String): LocalComic? {
        return dao.findByName(name)?.toDomain()
    }

    override fun observeRating(uri: String): Flow<Int?> =
        subfolderDao.observeByUri(uri).map { it?.rating }.distinctUntilChanged()

    override suspend fun setRating(uri: String, rating: Int?) {
        require(rating == null || rating in 1..10)
        check(subfolderDao.setRating(uri, rating) > 0) { "漫画已移动或删除，请重新打开后再评分" }
    }

    override suspend fun relocateSubfolder(sourceUri: String, targetId: Long, name: String, newUri: String, manuallyAssigned: Boolean?) {
        database.withTransaction {
            val source = subfolderDao.findByUri(sourceUri)
            val destination = if (sourceUri == newUri) source else subfolderDao.findByUri(newUri)
            val old = source ?: destination
            if (source != null && destination != null && source.id != destination.id) {
                subfolderDao.deleteAll(listOf(destination))
            }
            // Rebase a cached cover only when the provider uses hierarchical document IDs.
            val cover = old?.coverUri?.let { cached ->
                runCatching {
                    val oldId = DocumentsContract.getDocumentId(Uri.parse(old.folderUri))
                    val coverId = DocumentsContract.getDocumentId(Uri.parse(cached))
                    val moved = Uri.parse(newUri)
                    if (coverId.startsWith("$oldId/")) DocumentsContract.buildDocumentUriUsingTree(
                        moved, DocumentsContract.getDocumentId(moved) + coverId.removePrefix(oldId)
                    ).toString() else null
                }.getOrNull()
            }
            val updated = SubfolderEntity(
                old?.id ?: 0, targetId, name, newUri, cover, old?.pageCount ?: 0,
                old?.rating, manuallyAssigned ?: old?.manuallyAssigned ?: false
            )
            subfolderDao.insertAll(listOf(updated))
            if (sourceUri != newUri) database.tagDao().moveSubfolderTags(sourceUri, newUri)
        }
    }

    override suspend fun deleteSubfolderByUri(folderUri: String) {
        database.withTransaction {
            subfolderDao.deleteByFolderUri(folderUri)
            database.tagDao().deleteSubfolderTags(folderUri)
        }
    }

    override suspend fun insertSubfolder(localComicId: Long, name: String, folderUri: String, coverUri: String?, pageCount: Int) {
        database.withTransaction {
            val existing = subfolderDao.findByUri(folderUri)
            subfolderDao.insertAll(listOf(SubfolderEntity(
                id = existing?.id ?: 0,
                localComicId = localComicId,
                name = name,
                folderUri = folderUri,
                coverUri = coverUri,
                pageCount = pageCount,
                rating = existing?.rating,
                manuallyAssigned = existing?.manuallyAssigned ?: false
            )))
        }
    }

    override suspend fun refreshSubfolders(localComicId: Long, folderUri: String) {
        if (folderUri.isBlank()) return
        val existing = subfolderDao.getByLocalComicIdSnapshot(localComicId)
        val byUri = existing.associateBy { it.folderUri }
        val scanned = scanner.scan(Uri.parse(folderUri), existing)
        val updated = scanned.map { sf ->
            SubfolderEntity(
                id = byUri[sf.uri.toString()]?.id ?: 0,
                localComicId = localComicId,
                name = sf.name,
                folderUri = sf.uri.toString(),
                coverUri = sf.coverUri,
                pageCount = sf.pageCount,
                rating = byUri[sf.uri.toString()]?.rating,
                manuallyAssigned = byUri[sf.uri.toString()]?.manuallyAssigned ?: false
            )
        }
        val retained = updated.map { it.folderUri }.toSet()
        subfolderDao.applyScanChanges(
            existing.filter { it.folderUri !in retained },
            updated.filter { it != byUri[it.folderUri] }
        )
    }
}
