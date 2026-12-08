package com.example.comiclibrary.util

import android.net.Uri
import com.example.comiclibrary.data.local.entity.SubfolderEntity
import javax.inject.Inject
import javax.inject.Singleton

data class ScannedSubfolder(
    val name: String,
    val uri: Uri,
    val coverUri: String?,
    val pageCount: Int,
    val rating: Int? = null,
    val manuallyAssigned: Boolean = false
)

@Singleton
class SubfolderScanner @Inject constructor(private val imageEnumerator: ImageEnumerator) {
    fun scan(parentUri: Uri, cached: List<SubfolderEntity> = emptyList()): List<ScannedSubfolder> {
        imageEnumerator.invalidateCache()
        val byUri = cached.associateBy { it.folderUri }
        return imageEnumerator.listChildren(parentUri)
        .filter { it.isDirectory || it.isZip }.mapNotNull { dir ->
            val existing = byUri[dir.uri.toString()]
            if (existing != null && !existing.coverUri.isNullOrBlank() && existing.pageCount > 0 && !dir.isZip) {
                return@mapNotNull ScannedSubfolder(dir.comicName, dir.uri, existing.coverUri, existing.pageCount)
            }
            val images = try { imageEnumerator.listImages(dir.uri, sort = false) }
            catch (error: Exception) {
                if (!dir.isZip) throw error
                android.util.Log.w("SubfolderScanner", "ZIP 无法读取：${dir.name}", error)
                return@mapNotNull ScannedSubfolder(dir.comicName, dir.uri, null, 0)
            }
            if (images.isEmpty()) null else ScannedSubfolder(dir.comicName, dir.uri,
                imageEnumerator.cover(images)?.uri?.toString(), images.size)
        }.sortedWith(compareBy(NaturalSort.comparator()) { it.name })
    }
}
