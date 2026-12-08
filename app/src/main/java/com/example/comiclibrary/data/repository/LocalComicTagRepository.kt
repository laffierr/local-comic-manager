package com.example.comiclibrary.data.repository

import com.example.comiclibrary.data.local.entity.LocalComicEntity
import com.example.comiclibrary.data.local.entity.LocalComicTagCrossRef
import com.example.comiclibrary.data.local.entity.SubfolderTagCrossRef
import com.example.comiclibrary.data.local.entity.TagEntity
import kotlinx.coroutines.flow.Flow

interface LocalComicTagRepository {
    /** 所有标签（按名称排序） */
    fun observeAllTags(): Flow<List<TagEntity>>

    /** 新建标签，返回 ID */
    suspend fun createTag(name: String): Long

    suspend fun renameTag(id: Long, name: String)

    suspend fun createAndAssignTag(name: String, folderUri: String?): Long

    suspend fun applySubfolderTags(folderUris: List<String>, tagIds: List<Long>, add: Boolean): Int

    fun observeSubfolderTagPairs(localComicId: Long): Flow<List<SubfolderTagCrossRef>>

    /** 删除标签（级联删除关联） */
    suspend fun deleteTag(id: Long)

    /** 给本地漫画（合集级别）打标签 */
    suspend fun addTag(localComicId: Long, tagId: Long)

    /** 从本地漫画（合集级别）移除标签 */
    suspend fun removeTag(localComicId: Long, tagId: Long)

    /** 获取某漫画的所有标签 */
    fun observeTags(localComicId: Long): Flow<List<TagEntity>>

    /** 获取某个标签下的所有本地漫画 */
    fun observeLocalComicsByTag(tagId: Long): Flow<List<LocalComicEntity>>

    /** 同时满足多个标签（AND）的本地漫画 */
    fun observeLocalComicsByTags(tagIds: List<Long>): Flow<List<LocalComicEntity>>

    /** 所有 comic-tag 配对，用于构建 comicId → tagIds 映射 */
    fun observeAllComicTagPairs(): Flow<List<LocalComicTagCrossRef>>

    // ---- 子漫画（合集内单本漫画）标签 ----

    /** 给子漫画打标签 */
    suspend fun addTagToSubfolder(folderUri: String, tagId: Long)

    /** 从子漫画移除标签 */
    suspend fun removeTagFromSubfolder(folderUri: String, tagId: Long)

    /** 原子切换，避免快速连续点击丢失更新 */
    suspend fun toggleSubfolderTag(folderUri: String, tagId: Long)

    suspend fun moveSubfolderTags(oldUri: String, newUri: String)

    /** 获取某子漫画的所有标签 */
    fun observeTagsForSubfolder(folderUri: String): Flow<List<TagEntity>>

    fun observeSubfolderTagUsage(): Flow<Map<Long, Int>>

    /** 所有 subfolder-tag 配对，用于构建 folderUri → tagIds 映射 */
    fun observeAllSubfolderTagPairs(): Flow<List<SubfolderTagCrossRef>>
}
