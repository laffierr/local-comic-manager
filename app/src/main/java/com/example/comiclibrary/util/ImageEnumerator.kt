package com.example.comiclibrary.util

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import androidx.documentfile.provider.DocumentFile
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ImageEnumerator @Inject constructor(
    @ApplicationContext private val context: Context,
    private val directoryReader: DirectoryReader,
    private val zipSource: ZipComicSource
) {
    private val cache = TimedPageCache<DirectoryEntry>(clock = SystemClock::elapsedRealtime)
    private val queryLocks = Array(16) { Any() }
    fun invalidateCache() { cache.clear(); zipSource.invalidate() }

    fun listChildren(folderUri: Uri, treeUri: Uri? = null): List<DirectoryEntry> =
        directoryReader.list(folderUri, treeUri, requireComplete = true)

    fun listImages(folderUri: Uri, treeUri: Uri? = null, sort: Boolean = true): List<DirectoryEntry> {
        val key = folderUri.toString()
        val images = cache.get(key) ?: synchronized(queryLocks[(key.hashCode() and Int.MAX_VALUE) % queryLocks.size]) {
            val generation = cache.version()
            cache.get(key) ?: (if (zipSource.isZip(folderUri)) zipSource.pages(folderUri)
                else listChildren(folderUri, treeUri).filter { it.isImage }).distinctBy { it.uri }
                .also { cache.putIfCurrent(key, it, generation) }
        }
        return if (sort) images.sortedWith(compareBy(NaturalSort.comparator()) { it.name }) else images
    }

    fun cover(images: List<DirectoryEntry>): DirectoryEntry? {
        val comparison = compareBy(NaturalSort.comparator()) { entry: DirectoryEntry -> entry.name }
        val candidates = images.filter { entry ->
            val name = entry.name.substringBeforeLast('.').lowercase(Locale.ROOT)
            Constants.COVER_NAMES.any { name == it || name.startsWith(it) }
        }
        return (if (candidates.isNotEmpty()) candidates else images).minWithOrNull(comparison)
    }

    fun listImageFilesFromDoc(folderDoc: DocumentFile): List<DocumentFile> =
        listImages(folderDoc.uri).mapNotNull { DocumentFile.fromSingleUri(context, it.uri) }

    fun listImageFiles(folderUri: Uri): List<DocumentFile> =
        listImages(folderUri).mapNotNull { DocumentFile.fromSingleUri(context, it.uri) }

    fun listImageUris(folderUri: Uri): List<String> = imageUris(folderUri, null)

    private fun imageUris(folderUri: Uri, treeUri: Uri?): List<String> =
        listImages(folderUri, treeUri).map { it.uri.toString() }

    fun getImageCount(folderUri: Uri): Int = listImages(folderUri).size

    fun findFirstImage(folderUri: Uri): DocumentFile? =
        cover(listImages(folderUri, sort = false))?.let { DocumentFile.fromSingleUri(context, it.uri) }

    fun findFirstImage(folderUri: Uri, rootTreeUri: Uri): DocumentFile? =
        cover(listImages(folderUri, rootTreeUri, sort = false))?.let { DocumentFile.fromSingleUri(context, it.uri) }

    /** 一次读取元数据并完成自然排序，避免首批和最终页码顺序变化。 */
    fun listImageUrisBatched(
        folderUri: Uri, firstBatchSize: Int = 20, treeUri: Uri? = null,
        onFirstBatch: (List<String>) -> Unit, onComplete: (List<String>) -> Unit
    ) {
        val uris = imageUris(folderUri, treeUri)
        onFirstBatch(uris.take(firstBatchSize.coerceAtLeast(1)))
        onComplete(uris)
    }
}
