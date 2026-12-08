package com.example.comiclibrary.ui.localcomics

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.example.comiclibrary.data.repository.LocalComicRepository
import com.example.comiclibrary.domain.model.LocalComic
import com.example.comiclibrary.util.ComicRelocator
import com.example.comiclibrary.util.DirectoryReader
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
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

    internal suspend fun preview(file: Uri, root: Uri): List<AuthorImportItem> {
        val records = readRecords(file)
        val json = org.json.JSONArray().apply {
            records.forEach { put(JSONObject().put("id", it.id).put("author", it.author)) }
        }
        check(savedAuthors.edit().putString("records", json.toString()).commit()) { "作者清单保存失败，请重试" }
        val rootDirectories = directoryReader.list(root).filter { it.isDirectory }
        val directoryNames = rootDirectories.associate { it.uri.toString() to it.name }
        val comics = repository.observeManaged().first().flatMap { collection ->
            val directoryName = directoryNames[collection.folderUri] ?: return@flatMap emptyList()
            repository.observeSubfolders(collection.id).first().map {
                IndexedComic(it.name, it.uri.toString(), directoryName)
            }
        }
        return planAuthorImport(records, comics)
    }

    internal suspend fun move(item: AuthorImportItem, root: Uri, destinations: MutableMap<String, LocalComic>) {
        val source = checkNotNull(item.source)
        val target = destinations[item.author] ?: resolveCollection(root, item.author).also {
            destinations[item.author] = it
        }
        val sourceName = DocumentFile.fromSingleUri(context, Uri.parse(source))?.name
            ?: error("无法读取源漫画名称")
        relocator.move(source, target, if (sourceName.endsWith(".zip", true)) sourceName else item.id)
    }

    internal fun savedRecords(): List<AuthorRecord> {
        val json = savedAuthors.getString("records", null) ?: error("请先导入作者 JSON 清单，再导入 ZIP")
        val rows = org.json.JSONArray(json)
        return List(rows.length()) { index ->
            val row = rows.getJSONObject(index)
            AuthorRecord(row.getString("id"), row.getString("author"))
        }
    }

    internal suspend fun resolveCollection(root: Uri, name: String): LocalComic {
        val matches = directoryReader.list(root).filter { it.name.equals(name, ignoreCase = true) }
        val existing = matches.singleOrNull()
        check(matches.isEmpty() || (existing?.isDirectory == true && existing.name == name)) {
            "根文件夹有同名项目，请检查「$name」"
        }
        val registered = repository.findByName(name)
        if (registered != null) {
            check(registered.sourceType == "COLLECTION" && registered.folderUri == existing?.uri?.toString()) {
                "合集「$name」与根文件夹不一致，请重新扫描"
            }
            return registered
        }
        if (existing != null) {
            check(directoryReader.list(existing.uri, root).none { it.isImage }) {
                "「$name」已有图片，请检查是否是单本漫画"
            }
            return registerCollection(name, existing.uri)
        }
        val rootFolder = DocumentFile.fromTreeUri(context, root) ?: error("无法访问根文件夹")
        val created = rootFolder.createDirectory(name) ?: error("无法创建合集「$name」")
        check(created.name == name) { "合集「$name」名称冲突，请重新预览" }
        return registerCollection(name, created.uri)
    }

    private suspend fun registerCollection(name: String, uri: Uri): LocalComic {
        val id = repository.create(name, "", uri.toString(), "COLLECTION")
        return LocalComic(id, name, "", uri.toString(), "COLLECTION", System.currentTimeMillis())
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
