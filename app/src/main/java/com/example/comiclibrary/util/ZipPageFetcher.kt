package com.example.comiclibrary.util

import android.net.Uri
import coil3.ImageLoader
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okio.buffer
import okio.source

class ZipPageFetcher(private val uri: Uri, private val options: Options, private val archives: ZipComicSource) : Fetcher {
    override suspend fun fetch(): SourceFetchResult {
        val job = currentCoroutineContext()
        return withContext(Dispatchers.IO) {
            val stream = archives.imageStream(uri) { job.ensureActive() }
            try {
                job.ensureActive()
                SourceFetchResult(ImageSource(stream.source().buffer(), options.fileSystem), null, DataSource.DISK)
            } catch (error: Exception) { stream.close(); throw error }
        }
    }

    class Factory(private val archives: ZipComicSource) : Fetcher.Factory<coil3.Uri> {
        override fun create(data: coil3.Uri, options: Options, imageLoader: ImageLoader): Fetcher? =
            if (data.scheme == ZipComicSource.PAGE_SCHEME) ZipPageFetcher(Uri.parse(data.toString()), options, archives) else null
    }
}
