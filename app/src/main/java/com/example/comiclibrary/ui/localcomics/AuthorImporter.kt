package com.example.comiclibrary.ui.localcomics

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.example.comiclibrary.data.repository.LocalComicRepository
import com.example.comiclibrary.domain.model.LocalComic
import com.example.comiclibrary.util.ComicRelocator
import com.example.comiclibrary.util.DirectoryEntry
import com.example.comiclibrary.util.DirectoryReader
import com.example.comiclibrary.util.RootFolderScanner
import com.example.comiclibrary.util.authorDirectoryName
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import android.provider.DocumentsContract
import org.json.JSONObject
import org.json.JSONTokener
import javax.inject.Inject

class AuthorImporter @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: LocalComicRepository,
    private val directoryReader: DirectoryReader,
    private val relocator: ComicRelocator
) {
    private val savedAuthors = context.getSharedPreferences("author_import", Context.MODE_PRIVATE)

    internal fun hasSavedRecords(): Boolean = savedAuthors.contains("records")

    internal suspend fun preview(file: Uri, root: Uri): List<AuthorImportItem> {
        val records = readRecords(file)
        val plan = plan(records, root)
        val json = org.json.JSONArray().apply {
            records.forEach { put(JSONObject().put("id", it.id).put("author", it.author)) }
        }
        check(savedAuthors.edit().putString("records", json.toString()).commit()) { "作者清单保存失败，请重试" }
        return plan
    }

    internal suspend fun previewSaved(root: Uri): List<AuthorImportItem> = plan(savedRecords(), root)

    private suspend fun plan(records: List<AuthorRecord>, root: Uri): List<AuthorImportItem> {
        val collectionName = RootFolderScanner.UNCATEGORIZED_NAME
        val directories = directoryReader.list(root).filter { it.isDirectory }
        val directory = directories.firstOrNull { it.name == collectionName }
        val comics = if (directory == null) emptyList() else {
            val ids = records.mapTo(hashSetOf()) { it.id }
            val indexed = repository.findByName(collectionName)
                ?.takeIf { it.folderUri == directory.uri.toString() }
                ?.let { repository.observeSubfolders(it.id).first().associateBy { comic -> comic.uri.toString() } }
                .orEmpty()
            directoryReader.list(directory.uri, root).filter { (it.isDirectory || it.isZip) && it.comicName in ids }
                .map { entry ->
                    val uri = entry.uri.toString()
                    IndexedComic(entry.comicName, uri, collectionName, indexed[uri]?.manuallyAssigned == true,
                        fileName = entry.name)
                }
        }
        val availableIds = comics.mapTo(hashSetOf()) { it.id }
        val targetIds = records.filter { it.id in availableIds && it.author.isNotBlank() && it.author != collectionName }
            .groupBy({ it.author }, { it.id })
        val destinationCopies = buildMap {
            for ((author, ids) in targetIds) {
                val safeName = authorDirectoryName(author)
                val target = directories.singleOrNull { it.name == author || it.name == safeName } ?: continue
                val wanted = ids.toSet()
                directoryReader.list(target.uri, root)
                    .filter { (it.isDirectory || it.isZip) && it.comicName in wanted }
                    .groupBy { it.comicName }
                    .forEach { (id, entries) ->
                        val entry = entries.first()
                        put(author to id, ExistingAuthorCopy(entry.uri.toString(), entry.name))
                    }
            }
        }
        val plan = planAuthorImport(records, comics, sourceCollection = collectionName, destinationCopies = destinationCopies)
        if (directory == null) return plan
        val files = comics.associateBy { it.uri }
        return plan.map { item ->
            val file = files[item.source]
            if (file == null || item.duplicate != null) item
            else item.copy(importSource = AuthorImportSource(file.fileName, directory.uri.toString()))
        }
    }

    internal suspend fun move(item: AuthorImportItem, root: Uri, destinations: MutableMap<String, LocalComic>) {
        val source = checkNotNull(item.source)
        if (item.duplicate != null) {
            discardDuplicate(item, root)
            return
        }
        val target = destinations[item.author] ?: resolveCollection(root, item.author).also {
            destinations[item.author] = it
        }
        val entry = checkNotNull(item.importSource) { "源漫画信息已变化，请重新预览" }
        relocator.move(source, target, entry.fileName, manuallyAssigned = false,
            sourceParent = Uri.parse(entry.parentUri))
    }

    private suspend fun discardDuplicate(item: AuthorImportItem, root: Uri) {
        val sourceUri = Uri.parse(requireNotNull(item.source))
        val duplicate = requireNotNull(item.duplicate)
        val retainedUri = Uri.parse(duplicate.retained.uri)
        val directories = directoryReader.list(root).filter { it.isDirectory }
        val uncategorized = directories.singleOrNull { it.name == RootFolderScanner.UNCATEGORIZED_NAME }
            ?: error("未收录目录已变化，请重新预览")
        val safeName = authorDirectoryName(item.author)
        val author = directories.singleOrNull { it.name == item.author || it.name == safeName }
            ?: error("作者目录已变化，请重新预览")
        check(author.uri != uncategorized.uri && sourceUri != retainedUri)
        val source = directoryReader.list(uncategorized.uri, root).firstOrNull { it.uri == sourceUri }
        if (source != null) {
            check(source.isComic(item.id, sourceUri) && source.name == duplicate.sourceName) {
                "新副本的名称已变化，请重新预览"
            }
        }
        withContext(NonCancellable) {
            check(directoryReader.list(author.uri, root).any {
                it.isComic(item.id, retainedUri) && it.name == duplicate.retained.fileName
            }) {
                "作者目录里的原件已变化，未删除副本"
            }
            if (source != null) {
                check(directoryReader.list(uncategorized.uri, root).any { it.isComic(item.id, sourceUri) && it.name == source.name }) {
                    "新副本的位置已变化，请重新预览"
                }
                check(DocumentsContract.deleteDocument(context.contentResolver, sourceUri)) { "新副本删除失败" }
            }
            repository.deleteSubfolderByUri(sourceUri.toString())
        }
    }

    private fun DirectoryEntry.isComic(id: String, expectedUri: Uri): Boolean =
        uri == expectedUri && comicName == id && (isDirectory || isZip)

    internal fun savedRecords(): List<AuthorRecord> {
        val json = savedAuthors.getString("records", null) ?: error("请先导入作者 JSON 清单，再导入 ZIP")
        val rows = org.json.JSONArray(json)
        return List(rows.length()) { index ->
            val row = rows.getJSONObject(index)
            AuthorRecord(row.getString("id"), row.getString("author"))
        }
    }

    internal suspend fun resolveCollection(root: Uri, name: String): LocalComic {
        val folderName = authorDirectoryName(name)
        val entries = directoryReader.list(root)
        val registered = repository.findByName(name)
        val type = if (name == RootFolderScanner.UNCATEGORIZED_NAME) "UNCATEGORIZED" else "COLLECTION"
        if (registered != null) {
            check(registered.sourceType == type && entries.any {
                it.isDirectory && it.uri.toString() == registered.folderUri &&
                    (it.name == name || it.name == folderName)
            }) { "作者「$name」的文件夹已变化，请重新扫描" }
            return registered
        }
        val candidates = entries.filter { it.name.equals(folderName, ignoreCase = true) || it.name == name }
        val exact = candidates.filter { it.name == name || it.name == folderName }
        val matches = exact.ifEmpty { candidates }
        val existing = matches.singleOrNull()
        check(matches.isEmpty() || (existing?.isDirectory == true && (existing.name == folderName || existing.name == name))) {
            "根文件夹有同名项目，请检查「$name」"
        }
        if (existing != null) {
            check(directoryReader.list(existing.uri, root).none { it.isImage }) {
                "「$name」已有图片，请检查是否是单本漫画"
            }
            val previous = repository.findByName(folderName)
            if (previous?.folderUri == existing.uri.toString()) {
                repository.update(previous.id, name, previous.description)
                return previous.copy(name = name)
            }
            return registerCollection(name, existing.uri, type)
        }
        val rootFolder = DocumentFile.fromTreeUri(context, root) ?: error("无法访问根文件夹")
        val created = rootFolder.createDirectory(folderName) ?: error("无法创建作者文件夹「$name」")
        check(created.name == folderName) { "存储位置修改了文件夹名称，请检查「$folderName」" }
        return registerCollection(name, created.uri, type)
    }

    private suspend fun registerCollection(name: String, uri: Uri, type: String): LocalComic {
        val id = repository.create(name, "", uri.toString(), type)
        return LocalComic(id, name, "", uri.toString(), type, System.currentTimeMillis())
    }

    private fun readRecords(uri: Uri): List<AuthorRecord> {
        val contents = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { reader ->
            val buffer = CharArray(8192)
            val text = StringBuilder()
            while (true) {
                val count = reader.read(buffer)
                if (count < 0) break
                require(text.length + count <= MAX_IMPORT_CHARACTERS) { "作者清单文件过大" }
                text.append(buffer, 0, count)
            }
            text.toString().removePrefix("\uFEFF")
        } ?: error("无法读取作者清单")
        val reader = JSONTokener(contents)
        val document = reader.nextValue() as? JSONObject ?: error("作者清单格式无效")
        require(reader.nextClean() == '\u0000') { "作者清单格式无效" }
        require(document.opt("version") == 1) { "作者清单版本不受支持" }
        val rows = document.optJSONArray("records") ?: error("作者清单缺少记录")
        require(rows.length() > 0) { "作者清单为空" }
        val records = List(rows.length()) { index ->
            val row = rows.optJSONObject(index)
            val id = row?.opt("id") as? String
            val author = (row?.opt("author") as? String)?.trim().orEmpty()
            AuthorRecord(id.orEmpty(), author)
        }
        return records
    }

    private companion object {
        const val MAX_IMPORT_CHARACTERS = 2_000_000
    }
}
