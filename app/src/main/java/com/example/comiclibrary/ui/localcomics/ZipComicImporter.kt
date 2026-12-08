package com.example.comiclibrary.ui.localcomics

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.example.comiclibrary.data.repository.LocalComicRepository
import com.example.comiclibrary.util.DirectoryReader
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ZipComicImporter @Inject constructor(
    @ApplicationContext private val context: Context,
    private val authors: AuthorImporter,
    private val directories: DirectoryReader,
    private val extractor: ZipComicExtractor,
    private val repository: LocalComicRepository
) {
    private val journal = context.getSharedPreferences("pending_zip_imports", Context.MODE_PRIVATE)
    private val mutex = Mutex()

    internal suspend fun preview(folder: Uri, root: Uri): List<AuthorImportItem> {
        val records = authors.savedRecords()
        val archives = directories.list(folder).filter { !it.isDirectory && it.name.endsWith(".zip", ignoreCase = true) }
        require(archives.isNotEmpty()) { "所选文件夹内没有 ZIP 压缩包" }
        val comics = archives.map { IndexedComic(it.name.dropLast(4), it.uri.toString(), "") }
        val planned = planAuthorImport(records, comics).associateBy { it.id }
        val collections = directories.list(root)
        val targets = mutableMapOf<String, Set<String>>()
        return comics.map { comic ->
            val row = planned[comic.id]
                ?: return@map AuthorImportItem(comic.id, "", issue = "未找到作者，请核对编号.zip 与作者清单")
            val targetNames = targets.getOrPut(row.author) {
                collections.firstOrNull { it.name == row.author && it.isDirectory }?.let {
                    directories.list(it.uri, root).map { child -> child.name.lowercase() }.toSet()
                }.orEmpty()
            }
            val recovery = journal.getString(key(root, comic.uri), null)
            val issue = row.issue ?: if (comic.id.lowercase() in targetNames && recovery == null) "目标已存在同编号项目" else null
            row.copy(source = comic.uri.takeIf { issue == null }, issue = issue)
        }
    }

    internal suspend fun import(item: AuthorImportItem, root: Uri) = mutex.withLock {
        val source = checkNotNull(item.source)
        val recordKey = key(root, source)
        val target = authors.resolveCollection(root, item.author)
        val saved = journal.getString(recordKey, null)?.let { JSONObject(it) }
        if (saved != null) {
            check(saved.getString("author") == item.author && saved.getString("id") == item.id) {
                "此 ZIP 有未完成的导入，请使用原作者清单重试"
            }
            if (saved.getBoolean("complete")) {
                register(saved, target.id)
                clear(recordKey)
                return@withLock
            }
            cleanupPartial(recordKey, saved, Uri.parse(target.folderUri))
        }
        val workspace = Files.createTempDirectory(context.cacheDir.toPath(), "comic-zip-").toFile()
        try {
            val archive = File(workspace, "source.zip")
            copyArchive(Uri.parse(source), archive)
            val pages = extractor.extract(archive, workspace)
            currentCoroutineContext().ensureActive()
            val targetFolder = directories.resolveDirectory(Uri.parse(target.folderUri))
                ?: error("无法访问作者合集")
            check(directories.list(targetFolder.uri).none { it.name.equals(item.id, ignoreCase = true) }) {
                "目标已存在同编号项目"
            }
            writeComic(recordKey, item, targetFolder, pages, target.id)
        } finally {
            withContext(Dispatchers.IO + NonCancellable) {
                if (!workspace.deleteRecursively()) android.util.Log.w("ZipImport", "Cannot clean temporary extraction files")
            }
        }
    }

    private suspend fun copyArchive(source: Uri, output: File) {
        val input = context.contentResolver.openInputStream(source) ?: error("无法读取 ZIP")
        input.use { stream ->
            output.outputStream().buffered().use { destination ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val count = stream.read(buffer)
                    if (count < 0) break
                    destination.write(buffer, 0, count)
                }
            }
        }
    }

    private suspend fun writeComic(
        recordKey: String, item: AuthorImportItem, parent: DocumentFile, pages: List<File>, collectionId: Long
    ) {
        val folder = parent.createDirectory(item.id) ?: error("无法创建漫画文件夹")
        val record = JSONObject().put("id", item.id).put("author", item.author)
            .put("uri", folder.uri.toString()).put("complete", false)
        check(journal.edit().putString(recordKey, record.toString()).commit()) { "无法保存解压恢复记录，请检查「${folder.name}」" }
        check(folder.name == item.id) { "目标名称冲突，请重试" }
        var cover: String? = null
        for (page in pages) {
            currentCoroutineContext().ensureActive()
            val mime = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(page.extension) ?: "image/jpeg"
            val created = folder.createFile(mime, page.name) ?: error("无法创建漫画图片")
            val output = context.contentResolver.openOutputStream(created.uri) ?: error("无法写入漫画图片")
            page.inputStream().use { input -> output.use { input.copyTo(it, 64 * 1024) } }
            if (cover == null) cover = created.uri.toString()
        }
        record.put("complete", true).put("cover", cover).put("pages", pages.size)
        check(journal.edit().putString(recordKey, record.toString()).commit()) { "无法保存导入结果，请重试" }
        register(record, collectionId)
        clear(recordKey)
    }

    private suspend fun register(record: JSONObject, collectionId: Long) {
        val uri = record.getString("uri")
        val pages = directories.list(Uri.parse(uri)).filter { it.isImage }
        check(pages.size == record.getInt("pages")) { "已解压的漫画文件不完整，请检查目标目录" }
        repository.insertSubfolder(collectionId, record.getString("id"), uri,
            pages.firstOrNull { it.uri.toString() == record.getString("cover") }?.uri?.toString()
                ?: pages.first().uri.toString(), pages.size)
    }

    private suspend fun cleanupPartial(recordKey: String, record: JSONObject, parent: Uri) {
        val uri = record.getString("uri")
        val entry = directories.list(parent).firstOrNull { it.uri.toString() == uri }
        if (entry != null) {
            val folder = directories.resolveDirectory(entry.uri) ?: error("无法访问上次未完成的解压目录")
            check(folder.delete()) { "无法清理上次未完成的解压，请检查权限" }
        }
        repository.deleteSubfolderByUri(uri)
        clear(recordKey)
    }

    private fun clear(recordKey: String) {
        check(journal.edit().remove(recordKey).commit()) { "无法清除导入恢复记录，请重试" }
    }

    private fun key(root: Uri, source: String): String = "$root|$source"
}
