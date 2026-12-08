package com.example.comiclibrary.util

import android.content.Context
import android.net.Uri
import com.example.comiclibrary.data.repository.LocalComicRepository
import com.example.comiclibrary.domain.model.LocalComic
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ComicRelocator @Inject constructor(
    @ApplicationContext context: Context,
    private val folderMover: FolderMover,
    private val directoryReader: DirectoryReader,
    private val repository: LocalComicRepository
) {
    private val journal = context.getSharedPreferences("pending_comic_moves", Context.MODE_PRIVATE)
    private val unsaved = mutableMapOf<String, JSONObject>()
    private val mutex = Mutex()

    suspend fun move(
        source: String, target: LocalComic, expectedName: String? = null, manuallyAssigned: Boolean? = null,
        sourceParent: Uri? = null
    ) {
        mutex.withLock {
            val saved = unsaved[source] ?: journal.getString(source, null)?.let { JSONObject(it) }
            if (saved != null) {
                check(saved.getLong("targetId") == target.id) {
                    "此漫画已有未完成移动，请选择「${saved.getString("targetName")}」重试"
                }
            }
            val sourceUri = Uri.parse(source)
            val targetUri = Uri.parse(target.folderUri)
            val strictName = saved?.optString("expectedName")?.takeIf { it.isNotEmpty() } ?: expectedName
            var result = saved?.takeIf { it.has("uri") }?.let {
                FolderMover.Result(it.getString("name"), Uri.parse(it.getString("uri")), it.getBoolean("sourceDeleted"))
            }
            val isRecovering = result != null
            if (result == null) {
                if (strictName != null) {
                    check(directoryReader.list(targetUri).none { it.name.equals(strictName, ignoreCase = true) }) {
                        "目标已存在同名项目，请检查源和目标文件夹"
                    }
                    save(source, moveRecord(target, strictName))
                }
                result = folderMover.moveFolderDetailed(sourceUri, targetUri, strictName, sourceParent)
                    ?: error("移动失败，请检查文件夹权限和可用空间")
                save(source, moveRecord(target, strictName, result))
            }
            val destination = result.uri
            if (strictName != null || !result.sourceDeleted) {
                val entry = if (isRecovering || strictName == null)
                    directoryReader.list(targetUri).firstOrNull { it.uri == destination }
                else directoryReader.describe(destination)
                check(entry != null && (entry.isDirectory || entry.isZip) &&
                    (strictName == null || entry.name == strictName)) {
                    "无法确认目标文件夹，请检查后重试"
                }
            }
            if (!result.sourceDeleted) {
                unsaved[source]?.let { save(source, it) }
                check(folderMover.finishCopy(sourceUri)) { "已复制，但源文件夹删除失败，请重试" }
                result = result.copy(sourceDeleted = true)
                save(source, moveRecord(target, strictName, result))
            }
            val comicName = if (result.name.endsWith(".zip", true)) result.name.dropLast(4) else result.name
            repository.relocateSubfolder(source, target.id, comicName, result.uri.toString(), manuallyAssigned)
            check(journal.edit().remove(source).commit()) { "无法清除移动恢复记录，请重试" }
            unsaved.remove(source)
        }
    }

    private fun moveRecord(target: LocalComic, expectedName: String? = null, result: FolderMover.Result? = null) =
        JSONObject().put("targetId", target.id).put("targetName", target.name).apply {
            put("expectedName", expectedName)
            if (result != null) {
                put("name", result.name)
                put("uri", result.uri.toString())
                put("sourceDeleted", result.sourceDeleted)
            }
        }

    private fun save(source: String, record: JSONObject) {
        unsaved[source] = record
        check(journal.edit().putString(source, record.toString()).commit()) {
            "无法保存移动恢复记录，请重试"
        }
        unsaved.remove(source)
    }
}
