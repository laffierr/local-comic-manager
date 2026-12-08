package com.example.comiclibrary.util

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.example.comiclibrary.data.repository.LocalComicRepository
import com.example.comiclibrary.domain.model.CollectionLocationChange
import com.example.comiclibrary.domain.model.LocalComic
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import javax.inject.Inject

class AuthorFolderManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: LocalComicRepository,
    private val directoryReader: DirectoryReader,
    private val imageEnumerator: ImageEnumerator,
    private val scanner: RootFolderScanner
) {
    suspend fun rename(id: Long, name: String, description: String) = withContext(Dispatchers.IO) {
        require(name.isNotBlank()) { "作者名称不能为空" }
        scanner.withStableIndex {
            val current = repository.observeById(id).first() ?: error("作者已不存在")
            val duplicate = repository.findByName(name)
            check(duplicate == null || duplicate.id == id) { "同名作者已存在" }
            if (current.name == name) {
                repository.update(id, name, description)
                return@withStableIndex
            }
            val source = Uri.parse(current.folderUri)
            val entry = directoryReader.describe(source) ?: error("无法读取作者文件夹")
            val children = directoryReader.list(source, requireComplete = true)
            val indexed = repository.observeSubfolders(id).first()
            check(indexed.all { comic -> children.any { it.uri == comic.uri } }) {
                "漫画目录已变化，请重新扫描后再改名"
            }
            // 物理改名和数据库更新之间不能因离开页面而中断。
            withContext(NonCancellable) {
                renameAndUpdate(current, name, description, entry, children)
            }
        }
    }

    private suspend fun renameAndUpdate(
        current: LocalComic, name: String, description: String,
        source: DirectoryEntry, children: List<DirectoryEntry>
    ) {
        val renamed = DocumentsContract.renameDocument(context.contentResolver, source.uri, authorDirectoryName(name))
            ?: error("作者文件夹改名失败，请检查写入权限")
        try {
            check(directoryReader.describe(renamed)?.name == authorDirectoryName(name)) {
                "存储位置未使用指定名称，请检查是否存在同名文件夹"
            }
            val destinations = directoryReader.list(renamed, requireComplete = true)
            val locations = children.associate { child ->
                val destination = destinations.singleOrNull { it.name == child.name && it.mimeType == child.mimeType }
                    ?: error("无法确认改名后的漫画位置")
                child.uri.toString() to destination.uri.toString()
            }
            repository.updateCollectionLocation(CollectionLocationChange(
                current.id, name, description, renamed.toString(), locations))
        } catch (error: Exception) {
            try {
                val restored = DocumentsContract.renameDocument(context.contentResolver, renamed, source.name)
                check(restored == source.uri) { "无法恢复原目录地址，请重新扫描" }
            } catch (restoreError: Exception) {
                error.addSuppressed(restoreError)
                throw IllegalStateException("作者改名未完成，原文件夹恢复失败，请重新扫描：${error.message}", error)
            }
            throw error
        } finally {
            imageEnumerator.invalidateCache()
        }
    }
}
