package com.example.comiclibrary.data.repository

import com.example.comiclibrary.data.local.dao.TagDao
import com.example.comiclibrary.data.local.entity.LocalComicEntity
import com.example.comiclibrary.data.local.entity.LocalComicTagCrossRef
import com.example.comiclibrary.data.local.entity.SubfolderTagCrossRef
import com.example.comiclibrary.data.local.entity.TagEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LocalComicTagRepositoryImpl @Inject constructor(
    private val tagDao: TagDao
) : LocalComicTagRepository {

    override fun observeAllTags(): Flow<List<TagEntity>> =
        tagDao.observeAllTags().distinctUntilChanged()

    override suspend fun createTag(name: String): Long =
        tagDao.getOrCreateTag(name)

    override suspend fun renameTag(id: Long, name: String) = tagDao.renameTag(id, name)

    override suspend fun createAndAssignTag(name: String, folderUri: String?): Long =
        tagDao.createAndAssignTag(name, folderUri)

    override suspend fun applySubfolderTags(folderUris: List<String>, tagIds: List<Long>, add: Boolean): Int =
        tagDao.applySubfolderTags(folderUris, tagIds, add)

    override fun observeSubfolderTagPairs(localComicId: Long): Flow<List<SubfolderTagCrossRef>> =
        tagDao.observeSubfolderTagPairs(localComicId).distinctUntilChanged()

    override suspend fun deleteTag(id: Long) =
        tagDao.deleteTagById(id)

    override suspend fun addTag(localComicId: Long, tagId: Long) =
        tagDao.addTagToLocalComic(LocalComicTagCrossRef(localComicId, tagId))

    override suspend fun removeTag(localComicId: Long, tagId: Long) =
        tagDao.removeTagFromLocalComic(LocalComicTagCrossRef(localComicId, tagId))

    override fun observeTags(localComicId: Long): Flow<List<TagEntity>> =
        tagDao.observeTagsForLocalComic(localComicId).distinctUntilChanged()

    override fun observeLocalComicsByTag(tagId: Long): Flow<List<LocalComicEntity>> =
        tagDao.observeLocalComicsByTag(tagId)

    override fun observeLocalComicsByTags(tagIds: List<Long>): Flow<List<LocalComicEntity>> =
        tagDao.observeLocalComicsByTags(tagIds, tagIds.size)

    override fun observeAllComicTagPairs(): Flow<List<LocalComicTagCrossRef>> =
        tagDao.observeCollectionTagPairs().distinctUntilChanged()

    // ---- 子漫画标签 ----

    override suspend fun addTagToSubfolder(folderUri: String, tagId: Long) =
        tagDao.addTagToSubfolder(SubfolderTagCrossRef(folderUri, tagId))

    override suspend fun removeTagFromSubfolder(folderUri: String, tagId: Long) =
        tagDao.removeTagFromSubfolder(SubfolderTagCrossRef(folderUri, tagId))

    override suspend fun toggleSubfolderTag(folderUri: String, tagId: Long) =
        tagDao.toggleSubfolderTag(folderUri, tagId)

    override suspend fun moveSubfolderTags(oldUri: String, newUri: String) =
        tagDao.moveSubfolderTags(oldUri, newUri)

    override fun observeTagsForSubfolder(folderUri: String): Flow<List<TagEntity>> =
        tagDao.observeTagsForSubfolder(folderUri).distinctUntilChanged()

    override fun observeSubfolderTagUsage(): Flow<Map<Long, Int>> =
        tagDao.observeSubfolderTagUsage().map { usage -> usage.associate { it.tagId to it.comicCount } }
            .distinctUntilChanged()

    override fun observeAllSubfolderTagPairs(): Flow<List<SubfolderTagCrossRef>> =
        tagDao.observeAllSubfolderTagPairs().distinctUntilChanged()
}
