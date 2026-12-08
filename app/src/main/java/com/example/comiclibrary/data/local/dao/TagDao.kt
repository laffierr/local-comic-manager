package com.example.comiclibrary.data.local.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.example.comiclibrary.data.local.entity.ComicTagCrossRef
import com.example.comiclibrary.data.local.entity.ComicWithTags
import com.example.comiclibrary.data.local.entity.LocalComicEntity
import com.example.comiclibrary.data.local.entity.LocalComicTagCrossRef
import com.example.comiclibrary.data.local.entity.SubfolderTagCrossRef
import com.example.comiclibrary.data.local.entity.TagEntity
import kotlinx.coroutines.flow.Flow

data class TagUsage(val tagId: Long, val comicCount: Int)

@Dao
interface TagDao {

    // ---- 通用标签 CRUD ----

    @Query("SELECT * FROM tags ORDER BY name ASC")
    fun observeAllTags(): Flow<List<TagEntity>>

    @Query("UPDATE tags SET name = :name WHERE id = :id")
    suspend fun updateTag(id: Long, name: String)

    @Insert
    suspend fun insertTag(tag: TagEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertTagIfAbsent(tag: TagEntity): Long

    @Query("SELECT id FROM tags WHERE name = :name")
    suspend fun findTagId(name: String): Long?

    @Query("SELECT EXISTS(SELECT 1 FROM tags WHERE id = :id)")
    suspend fun tagExists(id: Long): Boolean

    @Transaction
    suspend fun renameTag(id: Long, name: String) {
        val normalized = name.trim()
        require(normalized.isNotEmpty()) { "标签名称不能为空" }
        require(tagExists(id)) { "标签已删除，请重新选择" }
        val existing = findTagId(normalized)
        require(existing == null || existing == id) { "已存在同名标签，请换一个名称" }
        updateTag(id, normalized)
    }

    @Transaction
    suspend fun getOrCreateTag(name: String): Long {
        val normalized = name.trim()
        require(normalized.isNotEmpty()) { "标签名称不能为空" }
        val inserted = insertTagIfAbsent(TagEntity(name = normalized))
        return if (inserted != -1L) inserted else checkNotNull(findTagId(normalized))
    }

    @Delete
    suspend fun deleteTag(tag: TagEntity)

    @Query("DELETE FROM tags WHERE id = :id")
    suspend fun deleteTagById(id: Long)

    // ---- 旧书架漫画标签（保留但不再使用） ----

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addTagToComic(crossRef: ComicTagCrossRef)

    @Delete
    suspend fun removeTagFromComic(crossRef: ComicTagCrossRef)

    @Transaction
    @Query(
        """
        SELECT c.* FROM comics c
        INNER JOIN comic_tag_cross_ref ct ON c.id = ct.comicId
        WHERE ct.tagId = :tagId
        ORDER BY c.addedAtMillis DESC
        """
    )
    fun observeComicsByTag(tagId: Long): Flow<List<ComicWithTags>>

    @Query("SELECT tagId FROM comic_tag_cross_ref WHERE comicId = :comicId")
    fun observeTagIdsForComic(comicId: Long): Flow<List<Long>>

    @Query(
        """
        SELECT t.* FROM tags t
        INNER JOIN comic_tag_cross_ref ct ON t.id = ct.tagId
        WHERE ct.comicId = :comicId
        ORDER BY t.name ASC
        """
    )
    fun observeTagsForComic(comicId: Long): Flow<List<TagEntity>>

    @Transaction
    @Query(
        """
        SELECT c.* FROM comics c
        INNER JOIN comic_tag_cross_ref ct ON c.id = ct.comicId
        WHERE ct.tagId IN (:tagIds)
        GROUP BY c.id
        HAVING COUNT(DISTINCT ct.tagId) = :tagCount
        ORDER BY c.addedAtMillis DESC
        """
    )
    fun observeComicsByTags(tagIds: List<Long>, tagCount: Int): Flow<List<ComicWithTags>>

    // ---- 本地漫画标签 ----

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addTagToLocalComic(crossRef: LocalComicTagCrossRef)

    @Delete
    suspend fun removeTagFromLocalComic(crossRef: LocalComicTagCrossRef)

    @Query(
        """
        SELECT t.* FROM tags t
        INNER JOIN local_comic_tag_cross_ref ct ON t.id = ct.tagId
        WHERE ct.localComicId = :localComicId
        ORDER BY t.name ASC
        """
    )
    fun observeTagsForLocalComic(localComicId: Long): Flow<List<TagEntity>>

    @Query(
        """
        SELECT lc.* FROM local_comics lc
        INNER JOIN local_comic_tag_cross_ref ct ON lc.id = ct.localComicId
        WHERE ct.tagId = :tagId
        ORDER BY lc.name ASC
        """
    )
    fun observeLocalComicsByTag(tagId: Long): Flow<List<LocalComicEntity>>

    @Query(
        """
        SELECT lc.* FROM local_comics lc
        INNER JOIN local_comic_tag_cross_ref ct ON lc.id = ct.localComicId
        WHERE ct.tagId IN (:tagIds)
        GROUP BY lc.id
        HAVING COUNT(DISTINCT ct.tagId) = :tagCount
        ORDER BY lc.name ASC
        """
    )
    fun observeLocalComicsByTags(tagIds: List<Long>, tagCount: Int): Flow<List<LocalComicEntity>>

    /** 获取所有本地漫画的标签映射：comicId → tagId 列表 */
    @Query("SELECT localComicId, tagId FROM local_comic_tag_cross_ref")
    fun observeAllLocalComicTagPairs(): Flow<List<LocalComicTagCrossRef>>

    // ---- 子漫画（合集内单本漫画）标签 ----

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addTagToSubfolder(crossRef: SubfolderTagCrossRef)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertSubfolderTags(crossRefs: List<SubfolderTagCrossRef>): List<Long>

    @Query("DELETE FROM subfolder_tag_cross_ref WHERE folderUri IN (:folderUris) AND tagId IN (:tagIds)")
    suspend fun removeSubfolderTags(folderUris: List<String>, tagIds: List<Long>): Int

    @Transaction
    suspend fun applySubfolderTags(folderUris: List<String>, tagIds: List<Long>, add: Boolean): Int {
        if (folderUris.isEmpty() || tagIds.isEmpty()) return 0
        var changed = 0
        // 避免一次构造巨大关联列表，且不超过旧版 SQLite 的绑定参数上限。
        val tagBatches = tagIds.distinct().chunked(32)
        for (folders in folderUris.distinct().chunked(128)) {
            for (tags in tagBatches) {
                changed += if (add) {
                    insertSubfolderTags(folders.flatMap { uri -> tags.map { id -> SubfolderTagCrossRef(uri, id) } })
                        .count { it != -1L }
                } else removeSubfolderTags(folders, tags)
            }
        }
        return changed
    }

    @Transaction
    suspend fun createAndAssignTag(name: String, folderUri: String?): Long {
        val id = getOrCreateTag(name)
        if (folderUri != null) addTagToSubfolder(SubfolderTagCrossRef(folderUri, id))
        return id
    }

    @Transaction
    suspend fun toggleSubfolderTag(folderUri: String, tagId: Long) {
        if (hasSubfolderTag(folderUri, tagId)) {
            removeTagFromSubfolder(SubfolderTagCrossRef(folderUri, tagId))
        } else {
            addTagToSubfolder(SubfolderTagCrossRef(folderUri, tagId))
        }
    }

    @Query("SELECT EXISTS(SELECT 1 FROM subfolder_tag_cross_ref WHERE folderUri = :folderUri AND tagId = :tagId)")
    suspend fun hasSubfolderTag(folderUri: String, tagId: Long): Boolean

    @Query("INSERT OR IGNORE INTO subfolder_tag_cross_ref(folderUri, tagId) SELECT :newUri, tagId FROM subfolder_tag_cross_ref WHERE folderUri = :oldUri")
    suspend fun copySubfolderTags(oldUri: String, newUri: String)

    @Query("DELETE FROM subfolder_tag_cross_ref WHERE folderUri = :folderUri")
    suspend fun deleteSubfolderTags(folderUri: String)

    @Transaction
    suspend fun moveSubfolderTags(oldUri: String, newUri: String) {
        if (oldUri == newUri) return
        copySubfolderTags(oldUri, newUri)
        deleteSubfolderTags(oldUri)
    }

    @Delete
    suspend fun removeTagFromSubfolder(crossRef: SubfolderTagCrossRef)

    @Query(
        """
        SELECT t.* FROM tags t
        INNER JOIN subfolder_tag_cross_ref st ON t.id = st.tagId
        WHERE st.folderUri = :folderUri
        ORDER BY t.name ASC
        """
    )
    fun observeTagsForSubfolder(folderUri: String): Flow<List<TagEntity>>

    @Query("""
        SELECT st.tagId, COUNT(DISTINCT s.folderUri) AS comicCount
        FROM subfolders s
        JOIN subfolder_tag_cross_ref st ON st.folderUri = s.folderUri
        GROUP BY st.tagId
    """)
    fun observeSubfolderTagUsage(): Flow<List<TagUsage>>

    /** 获取所有子漫画的标签映射：folderUri → tagId 列表 */
    @Query("SELECT folderUri, tagId FROM subfolder_tag_cross_ref")
    fun observeAllSubfolderTagPairs(): Flow<List<SubfolderTagCrossRef>>

    @Query("SELECT st.folderUri, st.tagId FROM subfolder_tag_cross_ref st INNER JOIN subfolders s ON st.folderUri = s.folderUri WHERE s.localComicId = :localComicId")
    fun observeSubfolderTagPairs(localComicId: Long): Flow<List<SubfolderTagCrossRef>>

    @Query("""
        SELECT DISTINCT s.localComicId, st.tagId FROM subfolders s
        INNER JOIN subfolder_tag_cross_ref st ON s.folderUri = st.folderUri
        UNION SELECT localComicId, tagId FROM local_comic_tag_cross_ref
    """)
    fun observeCollectionTagPairs(): Flow<List<LocalComicTagCrossRef>>
}
