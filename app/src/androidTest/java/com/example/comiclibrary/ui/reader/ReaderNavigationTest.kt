package com.example.comiclibrary.ui.reader

import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.comiclibrary.data.local.AppDatabase
import com.example.comiclibrary.data.local.entity.LocalComicEntity
import com.example.comiclibrary.data.local.entity.SubfolderEntity
import com.example.comiclibrary.data.repository.ComicRepositoryImpl
import com.example.comiclibrary.data.repository.LocalComicRepository
import com.example.comiclibrary.data.repository.LocalComicRepositoryImpl
import com.example.comiclibrary.util.DirectoryReader
import com.example.comiclibrary.util.ImageEnumerator
import com.example.comiclibrary.util.ScannedSubfolder
import com.example.comiclibrary.util.SettingsManager
import com.example.comiclibrary.util.SubfolderScanner
import com.example.comiclibrary.util.ZipComicSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(AndroidJUnit4::class)
class ReaderNavigationTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val authority = "com.example.comiclibrary.test.zipfiles"
    private val provider = Uri.parse("content://$authority")
    private val tree = DocumentsContract.buildTreeDocumentUri(authority, "root")
    private val settings = SettingsManager(context)
    private val enumerator = ImageEnumerator(context, DirectoryReader(context), ZipComicSource(context))
    private val readers = mutableListOf<ReaderViewModel>()
    private lateinit var db: AppDatabase
    private lateinit var repository: LocalComicRepositoryImpl
    private var authorId = 0L
    private var previousRoot: String? = null
    private var previousName: String? = null

    @Before
    fun prepare() = runBlocking {
        context.contentResolver.call(provider, "reset", null, null)
        previousRoot = settings.rootFolderUri.first()
        previousName = settings.rootFolderName.first()
        settings.setRootFolder(tree.toString(), "测试漫画库")
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        repository = LocalComicRepositoryImpl(db.localComicDao(), db.subfolderDao(), db, SubfolderScanner(enumerator))
        authorId = db.localComicDao().insert(LocalComicEntity(name = "作者", folderUri = tree.toString()))
    }

    @After
    fun cleanup(): Unit = runBlocking {
        withContext(Dispatchers.Main) { readers.forEach { it.viewModelScope.cancel() } }
        db.close()
        if (previousRoot == null) settings.clearRootFolder()
        else settings.setRootFolder(previousRoot!!, previousName ?: "漫画库")
        context.contentResolver.call(provider, "reset", null, null)
    }

    @Test
    fun ratingNeverChangesTheNextComicAndSwitchPersistsItsAddress() = runBlocking {
        book("Book1", 9)
        val second = book("Book2", 8)
        val last = book("Book10", 10)
        val saved = savedState(second)
        val reader = createReader(saved)
        awaitState(reader) { it.comicPosition == 2 && it.isFullyLoaded && !it.isNavigationLoading }
        assertEquals("Book10", reader.uiState.value.nextComicName)
        reader.rateComic(second, 1)
        withTimeout(5_000) { repository.observeRating(second).first { it == 1 } }
        assertEquals("Book10", reader.uiState.value.nextComicName)
        withContext(Dispatchers.Main) { reader.goToNextComic() }
        val state = awaitState(reader) { it.comic?.folderUri == last && it.isFullyLoaded }
        assertEquals(3, state.comicPosition)
        assertNull(state.nextComicName)
        assertEquals(last, saved.get<String>("folderUri"))
        assertEquals(0, state.currentPage)
    }

    @Test
    fun lastAndFirstComicGiveFeedbackWithoutChangingTheCurrentBook() = runBlocking {
        val first = book("1", null)
        val last = book("2", null)
        val reader = createReader(savedState(last))
        awaitState(reader) { it.comicPosition == 2 && it.isFullyLoaded && !it.isNavigationLoading }
        reader.goToNextComic()
        assertEquals("已经是此作者的最后一本漫画", reader.uiState.value.navigationMessage)
        assertEquals(last, reader.uiState.value.comic!!.folderUri)
        reader.dismissNavigationMessage()
        withContext(Dispatchers.Main) { reader.goToPreviousComic() }
        awaitState(reader) { it.comic?.folderUri == first && it.isFullyLoaded }
        reader.goToPreviousComic()
        assertEquals("已经是此作者的第一本漫画", reader.uiState.value.navigationMessage)
        assertEquals(first, reader.uiState.value.comic!!.folderUri)
    }

    @Test
    fun singleComicStillReportsTheLastComicBoundary() = runBlocking {
        val only = book("only", null)
        val reader = createReader(savedState(only))
        awaitState(reader) { it.comicPosition == 1 && it.isFullyLoaded && !it.isNavigationLoading }
        assertEquals(1, reader.uiState.value.comicCount)
        reader.goToNextComic()
        assertEquals("已经是此作者的最后一本漫画", reader.uiState.value.navigationMessage)
    }

    @Test
    fun listReadFailureIsVisibleAndCanBeRetried() = runBlocking {
        val first = book("1", null)
        book("2", null)
        val shouldFail = AtomicBoolean(true)
        val retryableRepository = object : LocalComicRepository by repository {
            override fun observeSubfolders(localComicId: Long): Flow<List<ScannedSubfolder>> = flow {
                if (shouldFail.get()) throw IOException("测试读取失败")
                emitAll(repository.observeSubfolders(localComicId))
            }
        }
        val reader = createReader(savedState(first), retryableRepository)
        awaitState(reader) { it.navigationError != null && !it.isNavigationLoading }
        assertEquals("漫画列表读取失败，请重试", reader.uiState.value.navigationError)
        shouldFail.set(false)
        withContext(Dispatchers.Main) { reader.retryNavigation() }
        awaitState(reader) { it.comicPosition == 1 && !it.isNavigationLoading }
        assertNull(reader.uiState.value.navigationError)
        assertEquals("2", reader.uiState.value.nextComicName)
    }

    @Test
    fun comicMissingFromTheIndexShowsAnExplicitError() = runBlocking {
        val uri = book("missing", null)
        repository.deleteSubfolderByUri(uri)
        val reader = createReader(savedState(uri))
        val state = awaitState(reader) { it.navigationError != null && !it.isNavigationLoading }
        assertTrue(state.navigationError!!.contains("可能已移动或删除"))
        assertEquals(0, state.comicPosition)
    }

    private suspend fun createReader(
        saved: SavedStateHandle,
        source: LocalComicRepository = repository
    ): ReaderViewModel = withContext(Dispatchers.Main) {
        ReaderViewModel(saved, ComicRepositoryImpl(db.comicDao(), enumerator), source, enumerator, settings, context)
            .also { readers.add(it) }
    }

    private suspend fun awaitState(reader: ReaderViewModel, ready: (ReaderUiState) -> Boolean): ReaderUiState =
        withTimeout(10_000) { reader.uiState.first(ready) }

    private fun savedState(uri: String): SavedStateHandle =
        SavedStateHandle(mapOf("localComicId" to authorId, "folderUri" to uri))

    private suspend fun book(name: String, rating: Int?): String {
        val seeded = context.contentResolver.call(provider, "seed", name, null)!!
        val id = seeded.getString("id")!!
        val uri = DocumentsContract.buildDocumentUriUsingTree(tree, id)
        context.contentResolver.call(provider, "seed", "1.png", Bundle().apply {
            putString("parent", id)
            putByteArray("bytes", byteArrayOf(1, 2, 3))
        })
        db.subfolderDao().insertAll(listOf(SubfolderEntity(localComicId = authorId, name = name,
            folderUri = uri.toString(), coverUri = null, pageCount = 1, rating = rating)))
        return uri.toString()
    }
}
