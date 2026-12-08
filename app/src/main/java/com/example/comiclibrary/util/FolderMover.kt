package com.example.comiclibrary.util

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.FileNotFoundException
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class FolderMover @Inject constructor(
    @ApplicationContext private val context: Context,
    private val directoryReader: DirectoryReader,
    private val imageEnumerator: ImageEnumerator
) {
    /**
     * 将 sourceUri 指向的文件夹移动到 targetParentUri 目录下。
     * 优先使用 DocumentsContract.moveDocument（元数据操作，秒级完成）。
     * 失败时回退到逐文件复制+删除（兼容不支持 moveDocument 的 provider）。
     *
     * 兼容两种 URI 类型：tree URI（SAF 选择器返回）和 document URI（listFiles 子项）。
     *
     * @return 移动成功后的文件夹名，失败返回 null
     */
    data class Result(val name: String, val uri: Uri, val sourceDeleted: Boolean = true)

    fun copyZip(sourceUri: Uri, targetParentUri: Uri): Result {
        val source = DocumentFile.fromSingleUri(context, sourceUri) ?: error("无法读取源 ZIP")
        val target = directoryReader.resolveDirectory(targetParentUri) ?: error("无法读取目标合集")
        val name = requireNotNull(source.name) { "无法读取 ZIP 文件名" }
        require(name.endsWith(".zip", true)) { "请选择 ZIP 文件" }
        return moveZipByCopy(target, source, resolveDuplicateName(name, target.uri), context.contentResolver)
    }

    fun moveFolder(sourceUri: Uri, targetParentUri: Uri): String? {
        val result = moveFolderDetailed(sourceUri, targetParentUri) ?: return null
        if (!result.sourceDeleted && !finishCopy(sourceUri)) throw java.io.IOException("复制已完成，但源漫画未能删除")
        return result.name
    }

    fun finishCopy(sourceUri: Uri): Boolean {
        val source = directoryReader.resolveDirectory(sourceUri)
        if (source != null) return source.delete()
        val sourceId = DocumentsContract.getDocumentId(sourceUri)
        val parentId = sourceId.substringBeforeLast('/', "")
        if (parentId.isEmpty()) throw java.io.IOException("无法确认源文件夹状态，请重新授权后重试")
        val parentUri = DocumentsContract.buildDocumentUriUsingTree(sourceUri, parentId)
        return directoryReader.list(parentUri, requireComplete = true).none { it.uri == sourceUri }
    }

    fun moveFolderDetailed(
        sourceUri: Uri, targetParentUri: Uri, expectedName: String? = null, sourceParentUri: Uri? = null
    ): Result? {
        if (expectedName != null) return moveNamedComic(sourceUri, targetParentUri, expectedName, sourceParentUri)
        val resolver = context.contentResolver

        // 兼容两种 URI：优先 tree URI，失败则尝试 single URI
        val sourceDoc = directoryReader.resolveDirectory(sourceUri)
            ?: return null
        val targetDoc = directoryReader.resolveDirectory(targetParentUri) ?: return null
        val sourceId = DocumentsContract.getDocumentId(sourceDoc.uri)
        val targetId = DocumentsContract.getDocumentId(targetDoc.uri)
        require(sourceDoc.uri.authority != targetDoc.uri.authority ||
            (sourceId != targetId && !targetId.startsWith("$sourceId/"))) {
            "不能移动到自身或自己的子文件夹"
        }
        imageEnumerator.invalidateCache()
        val folderName = sourceDoc.name
            ?: return null

        // 检查目标中是否有同名文件夹，有则自动重命名
        val resolvedName = resolveDuplicateName(folderName, targetDoc.uri)

        // 方案 A：DocumentsContract.moveDocument（元数据操作，秒级完成）
        val sourceParent = parentOf(sourceDoc.uri)
        if (resolvedName == folderName) {
            tryProviderMove(sourceDoc.uri, targetDoc.uri, folderName, sourceParent)?.let { moved ->
                val actualName = runCatching { directoryReader.describe(moved.uri)?.name }.getOrNull()
                return moved.copy(name = actualName ?: moved.name)
            }
        }

        // 方案 B：逐文件复制 + 删除（兼容路径）
        return if (sourceDoc.isFile) moveZipByCopy(targetDoc, sourceDoc, resolvedName, resolver)
            else moveFolderByCopy(targetDoc, sourceDoc, resolvedName, resolver, requireExactName = false)
    }

    private fun moveNamedComic(source: Uri, target: Uri, name: String, sourceParent: Uri?): Result? {
        val resolver = context.contentResolver
        val entry = directoryReader.describe(source) ?: return null
        check(entry.name == name && (entry.isDirectory || entry.isZip)) { "源漫画名称或类型已变化，请重新预览" }
        val sourceId = DocumentsContract.getDocumentId(source)
        val targetId = DocumentsContract.getDocumentId(target)
        require(source.authority != target.authority ||
            (sourceId != targetId && !targetId.startsWith("$sourceId/"))) { "不能移到自身或子文件夹" }
        if (entry.isDirectory) {
            check(directoryReader.list(source).any { it.isImage }) { "源漫画里没有图片" }
        }
        tryProviderMove(source, target, name, sourceParent ?: parentOf(source))?.let { return it }

        val sourceDoc = DocumentFile.fromSingleUri(context, source) ?: return null
        val targetDoc = directoryReader.resolveDirectory(target) ?: return null
        return if (entry.isZip) moveZipByCopy(targetDoc, sourceDoc, name, resolver, requireExactName = true)
        else moveFolderByCopy(targetDoc, sourceDoc, name, resolver, requireExactName = true)
    }

    private fun parentOf(uri: Uri): Uri? {
        val parentId = DocumentsContract.getDocumentId(uri).substringBeforeLast('/', "")
        return parentId.takeIf { it.isNotEmpty() }?.let { DocumentsContract.buildDocumentUriUsingTree(uri, it) }
    }

    private fun tryProviderMove(source: Uri, target: Uri, name: String, parent: Uri?): Result? {
        if (parent == null || source.authority != target.authority) return null
        val resolver = context.contentResolver
        val moved = try {
            DocumentsContract.moveDocument(resolver, source, parent, target)
        } catch (_: UnsupportedOperationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: SecurityException) {
            null
        } catch (_: FileNotFoundException) {
            null
        } ?: return null
        val destination = DocumentsContract.buildDocumentUriUsingTree(target, DocumentsContract.getDocumentId(moved))
        return Result(name, destination)
    }

    private fun moveZipByCopy(
        target: DocumentFile, source: DocumentFile, name: String, resolver: ContentResolver,
        requireExactName: Boolean = false
    ): Result {
        require(source.name?.endsWith(".zip", true) == true) { "只支持移动漫画文件夹或 ZIP" }
        val destination = target.createFile("application/zip", name) ?: error("无法创建目标 ZIP")
        try {
            if (requireExactName) check(destination.name == name) { "目标 ZIP 名称发生冲突" }
            resolver.openInputStream(source.uri)?.use { input ->
                resolver.openOutputStream(destination.uri)?.use { output -> input.copyTo(output, 64 * 1024) }
                    ?: error("无法写入目标 ZIP")
            } ?: error("无法读取源 ZIP")
            check(source.length() == destination.length()) { "ZIP 副本不完整，源文件已保留" }
        } catch (error: Exception) {
            if (!destination.delete()) android.util.Log.w("FolderMover", "无法清理失败的 ZIP 副本", error)
            throw error
        }
        // The relocation journal is persisted before deleting the original archive.
        return Result(requireNotNull(destination.name), destination.uri, sourceDeleted = false)
    }

    private fun moveFolderByCopy(
        targetParent: DocumentFile,
        sourceDoc: DocumentFile,
        targetName: String,
        resolver: ContentResolver,
        requireExactName: Boolean
    ): Result? {
        val destDir = targetParent.createDirectory(targetName)
            ?: return null

        try {
            check(!requireExactName || destDir.name == targetName) { "目标文件夹名称发生冲突" }
            copyAllFiles(sourceDoc.uri, destDir, resolver)
        } catch (e: Exception) {
            // 复制失败，清理目标中已创建的内容。源文件不动。
            try {
                if (!destDir.delete()) android.util.Log.w("FolderMover", "复制失败后无法清理目标副本", e)
            } catch (cleanupError: Exception) {
                e.addSuppressed(cleanupError)
            }
            throw java.io.IOException("复制漫画失败，源文件已保留：${e.message}", e)
        }

        // 作者导入先记录完整副本的位置，再由调用方确认并删除源。
        if (requireExactName) return Result(targetName, destDir.uri, sourceDeleted = false)

        // 复制成功后才删除源；删除失败保留完整副本，避免清理目标造成丢失。
        val deleted = try { sourceDoc.delete() } catch (_: Exception) { false }

        return Result(destDir.name ?: targetName, destDir.uri, deleted)
    }

    /**
     * 检查目标目录中是否已有同名文件夹，有则自动追加后缀 (1)、(2)...
     */
    private fun resolveDuplicateName(folderName: String, targetParentUri: Uri): String {
        val existingNames = directoryReader.list(targetParentUri, requireComplete = true)
            .map { it.name }
            .toSet()
        if (folderName !in existingNames) return folderName
        var counter = 1
        fun candidate() = if (folderName.endsWith(".zip", true)) "${folderName.dropLast(4)}($counter).zip" else "$folderName($counter)"
        while (candidate() in existingNames) {
            counter++
        }
        return candidate()
    }

    private fun copyAllFiles(
        source: Uri,
        dest: DocumentFile,
        resolver: ContentResolver
    ) {
        for (file in directoryReader.list(source, requireComplete = true)) {
            if (file.isDirectory) {
                val subDir = dest.createDirectory(file.name)
                    ?: throw java.io.IOException("无法创建目标子文件夹")
                copyAllFiles(file.uri, subDir, resolver)
            } else {
                val newFile = dest.createFile(
                    file.mimeType.ifBlank { "application/octet-stream" },
                    file.name
                ) ?: throw java.io.IOException("无法创建目标文件")
                val inputStream = resolver.openInputStream(file.uri) ?: throw java.io.IOException("无法读取源文件")
                inputStream.use { input ->
                    val outputStream = resolver.openOutputStream(newFile.uri) ?: throw java.io.IOException("无法写入目标文件")
                    outputStream.use { output ->
                        val copied = input.copyTo(output, bufferSize = 64 * 1024)
                        check(file.size == null || copied == file.size) { "文件复制不完整，源漫画已保留：${file.name}" }
                    }
                }
                val written = directoryReader.describe(newFile.uri)?.size
                check(file.size == null || written == null || file.size == written) {
                    "目标文件大小不一致，源漫画已保留：${file.name}"
                }
            }
        }
    }
}
