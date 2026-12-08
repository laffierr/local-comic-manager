package com.example.comiclibrary.ui.reader

import android.content.Context
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.comiclibrary.data.repository.ComicRepository
import com.example.comiclibrary.data.repository.LocalComicRepository
import com.example.comiclibrary.domain.model.Comic
import com.example.comiclibrary.util.ImageEnumerator
import com.example.comiclibrary.util.NaturalSort
import com.example.comiclibrary.util.ScannedSubfolder
import com.example.comiclibrary.util.SettingsManager
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import javax.inject.Inject

@HiltViewModel
class ReaderViewModel @Inject constructor(
    private val savedStateHandle: SavedStateHandle,
    private val comicRepository: ComicRepository,
    private val localComicRepository: LocalComicRepository,
    private val imageEnumerator: ImageEnumerator,
    private val settingsManager: SettingsManager,
    @ApplicationContext private val context: Context
) : ViewModel() {

    private val comicId: Long = savedStateHandle.get<Long>("comicId") ?: -1L
    private val localComicId: Long = savedStateHandle.get<Long>("localComicId") ?: -1L
    /** 当前阅读的文件夹 URI，可能随"下一本"切换而变化 */
    @Volatile private var currentFolderUri: String? = savedStateHandle.get<String>("folderUri")
    private var imageLoadJob: Job? = null
    private var navigationLoadJob: Job? = null

    private val _uiState = MutableStateFlow(ReaderUiState(
        isCollectionReader = localComicId > 0 && currentFolderUri != null
    ))
    val uiState: StateFlow<ReaderUiState> = _uiState.asStateFlow()

    /** 合集中所有子漫画列表（用于计算下一本/上一本） */
    @Volatile private var subfolderContext: List<ScannedSubfolder> = emptyList()

    init {
        val uri = currentFolderUri
        if (uri != null) {
            loadFromFolderUri(uri)
            if (localComicId > 0) {
                loadSubfolderContext(localComicId)
            }
        } else {
            loadComic()
        }
    }

    private fun loadFromFolderUri(uriStr: String) {
        imageLoadJob?.cancel()
        val uri = Uri.parse(uriStr)
        // 先设置标题，但保持 isLoading=true，等首批图片到达后再显示内容
        // 避免加载期间出现空白画面
        val folderName = subfolderContext.firstOrNull { it.uri.toString() == uriStr }?.name
            ?: "本地漫画"
        _uiState.update {
            it.copy(
                comic = Comic(
                    id = -1,
                    title = folderName,
                    folderUri = uriStr,
                    coverUri = null,
                    pageCount = 0,
                    addedAtMillis = 0,
                    lastReadAtMillis = null
                ),
                currentPage = 0,
                imageUris = emptyList(),
                isFullyLoaded = false,
                isLoading = true,
                error = null
            )
        }

        imageLoadJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                val requestContext = currentCoroutineContext()
                requestContext.ensureActive()
                // 获取根目录 tree URI（有 SAF 持久权限），
                // 用于 cursor 流式读取时构建正确的查询 URI
                val rootUriStr = settingsManager.rootFolderUri.first()
                val treeUri = rootUriStr?.let { Uri.parse(it) }
                imageEnumerator.listImageUrisBatched(
                    folderUri = uri,
                    firstBatchSize = 20,
                    treeUri = treeUri,
                    onFirstBatch = { firstBatch ->
                        requestContext.ensureActive()
                        _uiState.update {
                            it.copy(imageUris = firstBatch, isLoading = false)
                        }
                    },
                    onComplete = { allUris ->
                        requestContext.ensureActive()
                        _uiState.update {
                            if (allUris.isEmpty() && !it.isFullyLoaded) {
                                // 没有找到任何图片，可能是权限或路径问题
                                it.copy(
                                    isLoading = false,
                                    isFullyLoaded = true,
                                    error = "此漫画中没有找到可阅读的图片"
                                )
                            } else {
                                it.copy(
                                    comic = it.comic?.copy(pageCount = allUris.size),
                                    imageUris = allUris,
                                    isFullyLoaded = true
                                )
                            }
                        }
                    }
                )
            } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
                _uiState.update { it.copy(isLoading = false, error = "读取漫画超时，请重试") }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(isLoading = false, error = "加载失败: ${e.message}") }
            }
        }
    }

    private fun loadComic() {
        imageLoadJob?.cancel()
        _uiState.update { it.copy(isLoading = true, isFullyLoaded = false, imageUris = emptyList(), currentPage = 0, error = null) }
        imageLoadJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                val requestContext = currentCoroutineContext()
                val comic = withTimeout(2000L) {
                    comicRepository.observeComicById(comicId).first()
                }

                requestContext.ensureActive()
                if (comic == null) {
                    _uiState.update { it.copy(isLoading = false, error = "漫画未找到") }
                    return@launch
                }

                val folderUri = Uri.parse(comic.folderUri)
                imageEnumerator.listImageUrisBatched(
                    folderUri = folderUri,
                    firstBatchSize = 20,
                    treeUri = null, // 旧版漫画不使用大文件夹模式
                    onFirstBatch = { firstBatch ->
                        requestContext.ensureActive()
                        _uiState.update {
                            it.copy(comic = comic, imageUris = firstBatch, isLoading = false)
                        }
                    },
                    onComplete = { allUris ->
                        requestContext.ensureActive()
                        _uiState.update {
                            if (allUris.isEmpty()) {
                                it.copy(isLoading = false, isFullyLoaded = true,
                                    error = "此漫画中没有找到可阅读的图片")
                            } else {
                                it.copy(imageUris = allUris, isFullyLoaded = true)
                            }
                        }
                    }
                )
                if (_uiState.value.imageUris.isNotEmpty()) comicRepository.updateLastReadAt(comicId)
            } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
                _uiState.update { it.copy(isLoading = false, error = "读取漫画超时，请重试") }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(isLoading = false, error = e.message ?: "加载失败") }
            }
        }
    }

    fun setCurrentPage(page: Int) {
        _uiState.update {
            val bounded = page.coerceIn(0, it.imageUris.lastIndex.coerceAtLeast(0))
            if (bounded == it.currentPage) it else it.copy(currentPage = bounded)
        }
    }

    fun toggleReadingMode() {
        _uiState.update { it.copy(readingMode = if (it.readingMode == ReaderMode.SCROLL) ReaderMode.PAGE else ReaderMode.SCROLL) }
    }

    fun toggleOverlay() {
        _uiState.update { it.copy(showOverlay = !it.showOverlay) }
    }

    private val _ratingError = MutableStateFlow<String?>(null)
    val ratingError = _ratingError.asStateFlow()

    fun observeRating(folderUri: String): Flow<Int?> = localComicRepository.observeRating(folderUri)

    fun rateComic(folderUri: String, score: Int?) {
        viewModelScope.launch {
            try {
                localComicRepository.setRating(folderUri, score)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ratingError.value = e.message ?: "无法保存评分，请重试"
            }
        }
    }

    fun dismissRatingError() {
        _ratingError.value = null
    }

    // ---- 合集导航：下一本 / 上一本 ----

    private fun loadSubfolderContext(localId: Long) {
        navigationLoadJob?.cancel()
        _uiState.update { it.copy(isNavigationLoading = true, navigationError = null) }
        navigationLoadJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                subfolderContext = withTimeout(5_000) { localComicRepository.observeSubfolders(localId).first() }
                    .sortedWith(compareBy(NaturalSort.comparator()) { it.name })
                refreshNextPrevState()
            } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
                _uiState.update { it.copy(navigationError = "漫画列表读取超时，请重试") }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("Reader", "Cannot load adjacent comics", e)
                _uiState.update { it.copy(navigationError = "漫画列表读取失败，请重试") }
            } finally {
                _uiState.update { it.copy(isNavigationLoading = false) }
            }
        }
    }

    /** 根据 currentFolderUri 在 subfolderContext 中的位置，更新 next/prev 信息 */
    private fun refreshNextPrevState() {
        val uri = currentFolderUri ?: return
        val sorted = subfolderContext
        val index = sorted.indexOfFirst { it.uri.toString() == uri }
        _uiState.update {
            it.copy(
                comic = it.comic?.let { comic -> comic.copy(title = sorted.getOrNull(index)?.name ?: comic.title) },
                previousComicName = if (index >= 0) sorted.getOrNull(index - 1)?.name else null,
                nextComicName = if (index >= 0) sorted.getOrNull(index + 1)?.name else null,
                comicPosition = index + 1,
                comicCount = sorted.size,
                navigationError = if (index < 0) "当前漫画不在作者列表中，可能已移动或删除，请重新读取列表" else null
            )
        }
    }

    fun goToNextComic() = goToAdjacentComic(1)

    fun goToPreviousComic() = goToAdjacentComic(-1)

    private fun goToAdjacentComic(offset: Int) {
        val state = _uiState.value
        if (state.isNavigationLoading || state.isLoading) return
        if (state.navigationError != null) {
            _uiState.update { it.copy(navigationMessage = state.navigationError) }
            return
        }
        val sorted = subfolderContext
        val uri = currentFolderUri ?: return
        val index = sorted.indexOfFirst { it.uri.toString() == uri }
        if (index < 0) {
            _uiState.update { it.copy(navigationMessage = "无法确定当前漫画的位置，请重新读取列表") }
            return
        }
        val target = sorted.getOrNull(index + offset)
        if (target == null) {
            _uiState.update { it.copy(navigationMessage = if (offset > 0) "已经是此作者的最后一本漫画" else "已经是此作者的第一本漫画") }
            return
        }
        val targetUri = target.uri.toString()
        currentFolderUri = targetUri
        savedStateHandle["folderUri"] = targetUri
        loadFromFolderUri(targetUri)
        refreshNextPrevState()
    }

    fun retryNavigation() {
        if (localComicId > 0) loadSubfolderContext(localComicId)
    }

    fun dismissNavigationMessage() {
        _uiState.update { it.copy(navigationMessage = null) }
    }

    fun retry() {
        imageEnumerator.invalidateCache()
        currentFolderUri?.let { loadFromFolderUri(it) } ?: loadComic()
    }
}
