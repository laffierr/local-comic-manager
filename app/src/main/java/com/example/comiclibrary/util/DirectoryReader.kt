package com.example.comiclibrary.util

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

data class DirectoryEntry(val uri: Uri, val name: String, val mimeType: String) {
    val isDirectory: Boolean get() = mimeType == DocumentsContract.Document.MIME_TYPE_DIR
    val isImage: Boolean get() = !isDirectory && Constants.SUPPORTED_IMAGE_EXTENSIONS.contains("." + name.substringAfterLast('.', "").lowercase(Locale.ROOT))
    val isZip: Boolean get() = !isDirectory && name.endsWith(".zip", ignoreCase = true)
    val comicName: String get() = if (isZip) name.dropLast(4) else name
}

/** 一次查询取得文件名、类型和 URI，避免对每个文件重复发起 IPC。 */
@Singleton
class DirectoryReader @Inject constructor(@ApplicationContext private val context: Context) {
    fun list(uri: Uri, rootTreeUri: Uri? = null): List<DirectoryEntry> {
        try {
            val tree = rootTreeUri ?: treeUri(uri)
            val documentId = if (DocumentsContract.isDocumentUri(context, uri))
                DocumentsContract.getDocumentId(uri) else DocumentsContract.getTreeDocumentId(uri)
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, documentId)
            val projection = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE)
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idIndex = cursor.getColumnIndexOrThrow(projection[0])
                val nameIndex = cursor.getColumnIndexOrThrow(projection[1])
                val mimeIndex = cursor.getColumnIndexOrThrow(projection[2])
                val entries = ArrayList<DirectoryEntry>(cursor.count)
                while (cursor.moveToNext()) {
                    val name = cursor.getString(nameIndex) ?: continue
                    val childUri = DocumentsContract.buildDocumentUriUsingTree(tree, cursor.getString(idIndex))
                    entries.add(DirectoryEntry(childUri, name, cursor.getString(mimeIndex) ?: ""))
                }
                return entries
            }
        } catch (_: Exception) {
            // 某些 provider 不支持 children 查询，保留目录树遍历回退。
        }
        val folder = resolveDirectory(uri, rootTreeUri) ?: throw IOException("无法访问文件夹，请重新授权")
        if (!folder.exists() || !folder.canRead()) throw IOException("文件夹不存在或读取权限失效")
        return folder.listFiles().mapNotNull { child ->
            val name = child.name ?: return@mapNotNull null
            val mimeType = if (child.isDirectory) DocumentsContract.Document.MIME_TYPE_DIR else child.type ?: ""
            DirectoryEntry(child.uri, name, mimeType)
        }
    }

    fun resolveDirectory(uri: Uri, rootTreeUri: Uri? = null): DocumentFile? {
        if (!DocumentsContract.isDocumentUri(context, uri)) return DocumentFile.fromTreeUri(context, uri)
        val tree = rootTreeUri ?: treeUri(uri)
        var current = DocumentFile.fromTreeUri(context, tree) ?: return null
        val rootId = DocumentsContract.getTreeDocumentId(tree).trimEnd('/')
        val targetId = DocumentsContract.getDocumentId(uri).trimEnd('/')
        if (targetId == rootId) return current
        if (!targetId.startsWith("$rootId/")) return null
        for (name in targetId.removePrefix("$rootId/").split('/')) {
            current = current.findFile(name) ?: return null
        }
        return current
    }

    private fun treeUri(uri: Uri): Uri {
        val treeId = DocumentsContract.getTreeDocumentId(uri)
        return DocumentsContract.buildTreeDocumentUri(requireNotNull(uri.authority), treeId)
    }
}
