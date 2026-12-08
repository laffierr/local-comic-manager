package com.example.comiclibrary.util

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.room.withTransaction
import com.example.comiclibrary.data.local.AppDatabase
import com.example.comiclibrary.data.local.dao.LocalComicDao
import com.example.comiclibrary.data.local.dao.SubfolderDao
import com.example.comiclibrary.data.local.entity.LocalComicEntity
import com.example.comiclibrary.data.local.entity.SubfolderEntity
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

data class ScanResult(
    val collectionsCreated: Int = 0, val collectionsRemoved: Int = 0,
    val comicsSynced: Int = 0, val uncategorizedMoved: Int = 0,
    val errors: List<String> = emptyList()
)

@Singleton
class RootFolderScanner @Inject constructor(
    @ApplicationContext private val context: Context,
    private val imageEnumerator: ImageEnumerator,
    private val folderMover: FolderMover,
    private val localComicDao: LocalComicDao,
    private val subfolderDao: SubfolderDao,
    private val settingsManager: SettingsManager,
    private val database: AppDatabase
) {
    companion object { const val UNCATEGORIZED_NAME = "未收录至合集" }
    private val scanMutex = Mutex()
    private val hydrationMutex = Mutex()

    /** 初次绑定只建索引，手动重扫刷新图片数据；每次目录查询复用元数据。 */
    suspend fun scanAndSync(rootUri: Uri, onProgress: (String) -> Unit = {}, quick: Boolean = true): ScanResult =
        withContext(Dispatchers.IO) { scanMutex.withLock { scanRoot(rootUri, onProgress, quick) } }

    suspend fun <T> withStableIndex(action: suspend () -> T): T = scanMutex.withLock { action() }

    suspend fun switchRoot(rootUri: Uri, name: String, onProgress: (String) -> Unit): ScanResult =
        withContext(Dispatchers.IO) {
            scanMutex.withLock {
                val oldUri = settingsManager.rootFolderUri.first()
                val oldName = settingsManager.rootFolderName.first()
                if (oldUri == rootUri.toString()) return@withLock ScanResult()
                // 查询失败或扫描报告错误时，事务回滚，旧库的评分和标签保持原样。
                try {
                    database.withTransaction {
                        imageEnumerator.listChildren(rootUri)
                        localComicDao.deleteAllManaged()
                        val result = scanRoot(rootUri, onProgress, quick = true)
                        check(result.errors.isEmpty()) { result.errors.joinToString("；") }
                        settingsManager.setRootFolder(rootUri.toString(), name)
                        result
                    }
                } catch (error: Exception) {
                    withContext(NonCancellable) {
                        if (settingsManager.rootFolderUri.first() != oldUri) {
                            if (oldUri == null) settingsManager.clearRootFolder()
                            else settingsManager.setRootFolder(oldUri, oldName ?: "漫画库")
                        }
                    }
                    throw error
                }
            }
        }

    private suspend fun scanRoot(rootUri: Uri, onProgress: (String) -> Unit, quick: Boolean): ScanResult {
        imageEnumerator.invalidateCache()
        onProgress("正在读取根文件夹…")
        val children = imageEnumerator.listChildren(rootUri).filter { it.isDirectory || it.isZip }
        val existing = localComicDao.observeManaged().first()
        val existingUris = existing.map { it.folderUri }.toSet()
        val errors = mutableListOf<String>()
        val collections = mutableListOf<DirectoryEntry>()
        val singles = mutableListOf<DirectoryEntry>()
        val contents = mutableMapOf<String, List<DirectoryEntry>>()
        var cachedEntryCount = 0
        for ((index, child) in children.withIndex()) {
            onProgress("正在分类 ${index + 1}/${children.size} · ${child.name}")
            if (child.isZip) { singles.add(child); continue }
            if (child.name == UNCATEGORIZED_NAME) { collections.add(child); continue }
            try {
                val entries = imageEnumerator.listChildren(child.uri, rootUri)
                // 限制分类缓存，超大书库不会把所有目录元数据同时留在内存。
                if (cachedEntryCount + entries.size <= 4_000) {
                    contents[child.uri.toString()] = entries
                    cachedEntryCount += entries.size
                }
                when {
                    entries.any { it.isDirectory || it.isZip } -> collections.add(child)
                    entries.any { it.isImage } -> singles.add(child)
                    child.uri.toString() in existingUris -> collections.add(child)
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                errors.add("无法读取「${child.name}」，请检查权限")
            }
        }
        var moved = 0
        if (singles.isNotEmpty()) {
            val existingUncategorized = children.firstOrNull { it.name == UNCATEGORIZED_NAME }
            val uncategorizedUri = existingUncategorized?.uri
                ?: DocumentFile.fromTreeUri(context, rootUri)?.createDirectory(UNCATEGORIZED_NAME)?.uri
            if (uncategorizedUri == null) errors.add("无法创建「$UNCATEGORIZED_NAME」，请检查写入权限")
            else {
                for ((index, comic) in singles.withIndex()) {
                    onProgress("正在归类 ${index + 1}/${singles.size} · ${comic.name}")
                    try {
                        if (folderMover.moveFolder(comic.uri, uncategorizedUri) != null) moved++
                        else errors.add("移动「${comic.name}」失败")
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        errors.add("移动「${comic.name}」失败，请检查权限和剩余空间")
                    }
                }
                if (collections.none { it.name == UNCATEGORIZED_NAME }) {
                    collections.add(DirectoryEntry(uncategorizedUri, UNCATEGORIZED_NAME, android.provider.DocumentsContract.Document.MIME_TYPE_DIR))
                }
                contents.remove(uncategorizedUri.toString())
            }
        }
        var created = 0
        var synced = 0
        for ((index, collection) in collections.withIndex()) {
            onProgress("扫描合集 ${index + 1}/${collections.size} · ${collection.name}")
            try {
                val old = localComicDao.findByFolderUri(collection.uri.toString())
                val entity = upsertCollection(collection)
                if (old == null) created++
                val entries = contents[collection.uri.toString()] ?: imageEnumerator.listChildren(collection.uri, rootUri)
                synced += syncComics(entity.id, entries, rootUri, quick) { done, total ->
                    onProgress("${collection.name} · $done/$total 本漫画")
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                errors.add("扫描「${collection.name}」失败，保留已有记录")
            }
        }
        // 仅清理确认从根目录消失的合集；读取失败的目录仍保留。
        val rootUris = children.map { it.uri.toString() }.toSet() + collections.map { it.uri.toString() }
        val removed = existing.filter { it.folderUri !in rootUris }
        for (entity in removed) localComicDao.deleteById(entity.id)
        return ScanResult(created, removed.size, synced, moved, errors)
    }

    private suspend fun upsertCollection(entry: DirectoryEntry): LocalComicEntity {
        val uri = entry.uri.toString()
        val sourceType = if (entry.name == UNCATEGORIZED_NAME) "UNCATEGORIZED" else "COLLECTION"
        val old = localComicDao.findByFolderUri(uri) ?: localComicDao.findByName(entry.name)
        if (old != null) {
            val displayName = old.name.takeIf { authorDirectoryName(it) == entry.name } ?: entry.name
            val updated = old.copy(name = displayName, folderUri = uri, sourceType = sourceType)
            if (updated != old) localComicDao.update(updated)
            return updated
        }
        val entity = LocalComicEntity(name = entry.name, folderUri = uri, sourceType = sourceType)
        return entity.copy(id = localComicDao.insert(entity))
    }

    private suspend fun syncComics(
        collectionId: Long, entries: List<DirectoryEntry>, rootUri: Uri, quick: Boolean,
        onProgress: (Int, Int) -> Unit
    ): Int {
        val dirs = entries.filter { it.isDirectory || it.isZip }
        val old = subfolderDao.getByLocalComicIdSnapshot(collectionId)
        val byUri = old.associateBy { it.folderUri }
        val updated = mutableListOf<SubfolderEntity>()
        var processed = 0
        for (batch in dirs.chunked(4)) {
            val scanned = coroutineScope {
                batch.map { dir -> async {
                    val cached = byUri[dir.uri.toString()]
                    if (quick) cached?.copy(name = dir.comicName) ?: SubfolderEntity(
                        localComicId = collectionId, name = dir.comicName, folderUri = dir.uri.toString(), coverUri = null, pageCount = 0)
                    else {
                        val images = try { imageEnumerator.listImages(dir.uri, rootUri, sort = false) }
                        catch (error: Exception) {
                            if (error is CancellationException || !dir.isZip) throw error
                            android.util.Log.w("RootFolderScanner", "ZIP 无法读取：${dir.name}", error)
                            emptyList()
                        }
                        if (images.isEmpty() && dir.isZip) cached ?: SubfolderEntity(
                            localComicId = collectionId, name = dir.comicName, folderUri = dir.uri.toString(), coverUri = null, pageCount = 0)
                        else if (images.isEmpty()) null
                        else (cached ?: SubfolderEntity(localComicId = collectionId,
                            name = dir.comicName, folderUri = dir.uri.toString(), coverUri = null, pageCount = 0))
                            .copy(name = dir.comicName,
                                coverUri = imageEnumerator.cover(images)?.uri?.toString(), pageCount = images.size)
                    }
                } }.awaitAll().filterNotNull()
            }
            updated.addAll(scanned)
            processed += batch.size
            onProgress(processed, dirs.size)
        }
        val retainedUris = updated.map { it.folderUri }.toSet()
        val removed = old.filter { it.folderUri !in retainedUris }
        val changed = updated.filter { it != byUri[it.folderUri] }
        subfolderDao.applyScanChanges(removed, changed)
        return updated.size
    }

    /** 只补未生成的封面；四路并发，合并写入，避免每次打开重扫所有漫画。 */
    suspend fun hydrateCollectionMetadata(collectionId: Long) = withContext(Dispatchers.IO) {
        hydrateMetadata(collectionId)
    }

    suspend fun hydrateLibraryMetadata() = withContext(Dispatchers.IO) {
        hydrateMetadata(null)
    }

    private suspend fun hydrateMetadata(collectionId: Long?) {
        hydrationMutex.withLock {
            val missing = if (collectionId == null) subfolderDao.getAllUnhydrated()
                else subfolderDao.getUnhydrated(collectionId)
            if (missing.isEmpty()) return@withLock
            val root = settingsManager.rootFolderUri.first()?.let(Uri::parse) ?: return@withLock
            for (batch in missing.chunked(4)) {
                val metadata = coroutineScope {
                    batch.map { entity -> async {
                        try {
                            val images = imageEnumerator.listImages(Uri.parse(entity.folderUri), root, sort = false)
                            imageEnumerator.cover(images)?.let { Triple(entity.folderUri, it.uri.toString(), images.size) }
                        } catch (e: Exception) {
                            if (e is CancellationException) throw e
                            android.util.Log.w("RootFolderScanner", "无法加载漫画封面：${entity.name}", e)
                            null
                        }
                    } }.awaitAll().filterNotNull()
                }
                subfolderDao.hydratePageMetadata(metadata)
            }
        }
    }
}
