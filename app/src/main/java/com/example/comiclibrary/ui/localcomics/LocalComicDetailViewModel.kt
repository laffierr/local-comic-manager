package com.example.comiclibrary.ui.localcomics

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.comiclibrary.data.repository.LocalComicRepository
import com.example.comiclibrary.data.repository.LocalComicTagRepository
import com.example.comiclibrary.data.local.entity.TagEntity
import com.example.comiclibrary.domain.model.LocalComic
import com.example.comiclibrary.util.CoverScanner
import com.example.comiclibrary.util.FolderMover
import com.example.comiclibrary.util.ComicRelocator
import com.example.comiclibrary.util.NaturalSort
import com.example.comiclibrary.util.RootFolderScanner
import com.example.comiclibrary.util.ScannedSubfolder
import com.example.comiclibrary.util.SettingsManager
import com.example.comiclibrary.ui.component.TagOperationState
import com.example.comiclibrary.ui.component.tagErrorMessage
import kotlinx.coroutines.CancellationException
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class LocalComicDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: LocalComicRepository,
    private val tagRepository: LocalComicTagRepository,
    private val folderMover: FolderMover,
    private val comicRelocator: ComicRelocator,
    private val coverScanner: CoverScanner,
    private val settingsManager: SettingsManager,
    private val rootFolderScanner: RootFolderScanner,
    @ApplicationContext private val context: Context
) : ViewModel() {
    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

    private val localComicId: Long = savedStateHandle.get<Long>("localComicId") ?: -1L

    val localComic: StateFlow<LocalComic?> = repository.observeById(localComicId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    private var sortedFolderKeys = emptyList<Pair<String, String>>()
    private var sortedFolderUris = emptyList<String>()
    val subfolders: StateFlow<List<ScannedSubfolder>> = repository.observeSubfolders(localComicId)
        .map { list ->
            val unique = list.distinctBy { it.uri.toString() }
            val keys = unique.map { it.uri.toString() to it.name }
            if (keys != sortedFolderKeys) {
                sortedFolderKeys = keys
                sortedFolderUris = unique.sortedWith(compareBy(NaturalSort.comparator()) { it.name }).map { it.uri.toString() }
            }
            val byUri = unique.associateBy { it.uri.toString() }
            sortedFolderUris.mapNotNull { byUri[it] }
        }
        .flowOn(Dispatchers.Default)
        .catch { e ->
            android.util.Log.e("ComicDetail", "Cannot load collection entries", e)
            _snackbarMessage.value = "合集读取失败，请返回重试"
            emit(emptyList())
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val otherCollections: StateFlow<List<LocalComic>> = repository.observeManaged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val gridColumns: StateFlow<Int> = settingsManager.gridColumns
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 3)

    // 打开合集详情时，后台填充封面和页数（仅填充未填充的条目）
    private val hydrationStarted = MutableStateFlow(false)

    init {
        viewModelScope.launch(Dispatchers.IO) {
            if (hydrationStarted.compareAndSet(false, true)) {
                try { rootFolderScanner.hydrateCollectionMetadata(localComicId) }
                catch (e: CancellationException) { throw e }
                catch (e: Exception) {
                    android.util.Log.e("ComicDetail", "Metadata hydration failed", e)
                    _snackbarMessage.value = "部分封面加载失败，仍可打开漫画；请检查文件夹权限"
                }
            }
        }
    }

    fun setGridColumns(columns: Int) {
        viewModelScope.launch {
            settingsManager.setGridColumns(columns)
        }
    }



    private val _tagOperation = MutableStateFlow(TagOperationState())
    val tagOperation: StateFlow<TagOperationState> = _tagOperation.asStateFlow()
    private val _showBatchTagDialog = MutableStateFlow(false)
    val showBatchTagDialog: StateFlow<Boolean> = _showBatchTagDialog.asStateFlow()
    private var batchTagTargets: List<String> = emptyList()

    private fun runTagOperation(actionName: String, action: suspend () -> String) {
        if (_tagOperation.value.isBusy) return
        _tagOperation.value = _tagOperation.value.copy(isBusy = true, error = null, successMessage = null)
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val message = action()
                _tagOperation.value = _tagOperation.value.copy(successMessage = message, completedVersion = _tagOperation.value.completedVersion + 1, completedAction = actionName)
                _snackbarMessage.value = message
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _tagOperation.value = _tagOperation.value.copy(error = tagErrorMessage(e))
                _snackbarMessage.value = tagErrorMessage(e)
            } finally {
                _tagOperation.value = _tagOperation.value.copy(isBusy = false)
            }
        }
    }

    fun showBatchTagDialog() {
        if (_selectedUris.value.isEmpty() || _tagOperation.value.isBusy) return
        batchTagTargets = _selectedUris.value.toList()
        _tagOperation.value = TagOperationState()
        _showBatchTagDialog.value = true
    }

    fun dismissBatchTagDialog() {
        if (!_tagOperation.value.isBusy) _showBatchTagDialog.value = false
    }

    fun applyBatchTags(tagIds: Set<Long>, add: Boolean) {
        val targets = batchTagTargets.toList()
        val ids = tagIds.toList()
        runTagOperation("batch") {
            require(targets.isNotEmpty() && ids.isNotEmpty()) { "请先选择漫画和标签" }
            val changed = tagRepository.applySubfolderTags(targets, ids, add)
            _showBatchTagDialog.value = false
            if (changed == 0) "没有需要${if (add) "添加" else "移除"}的标签"
            else "已为 ${targets.size} 本漫画${if (add) "添加" else "移除"}标签（$changed 处）"
        }
    }

    // 长按菜单状态
    private val _contextMenuUri = MutableStateFlow<String?>(null)
    val contextMenuUri: StateFlow<String?> = _contextMenuUri.asStateFlow()

    // 移动对话框状态
    private val _showMoveDialog = MutableStateFlow(false)
    val showMoveDialog: StateFlow<Boolean> = _showMoveDialog.asStateFlow()
    private val _moveState = MutableStateFlow(MovePanelState())
    val moveState = _moveState.asStateFlow()
    private var moveTargets = emptyList<String>()
    private var activeDestination: LocalComic? = null
    @Volatile private var stopMoves = false
    // Keep completed physical moves recoverable when indexing fails or the panel is reopened.

    // 移动进行中
    private val _isMoving = MutableStateFlow(false)
    val isMoving: StateFlow<Boolean> = _isMoving.asStateFlow()

    // 删除确认状态
    private val _deleteConfirmUri = MutableStateFlow<String?>(null)
    val deleteConfirmUri: StateFlow<String?> = _deleteConfirmUri.asStateFlow()
    private val _isDeleting = MutableStateFlow(false)
    val isDeleting: StateFlow<Boolean> = _isDeleting.asStateFlow()

    // ---- 标签编辑模式 ----

    private val _tagEditMode = MutableStateFlow(false)
    val tagEditMode: StateFlow<Boolean> = _tagEditMode.asStateFlow()

    /** 正在编辑标签的子漫画 folderUri，null 表示对话框关闭 */
    private val _tagDialogFor = MutableStateFlow<String?>(null)
    val tagDialogFor: StateFlow<String?> = _tagDialogFor.asStateFlow()

    /** 所有标签列表 */
    val allTags: StateFlow<List<TagEntity>> = tagRepository.observeAllTags()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** folderUri → tagIds 映射 */
    val subfolderTagMap: StateFlow<Map<String, Set<Long>>> = tagRepository.observeSubfolderTagPairs(localComicId)
        .map { pairs ->
            pairs.groupBy({ it.folderUri }, { it.tagId }).mapValues { it.value.toSet() }
        }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    fun enterTagEditMode() {
        _tagEditMode.value = true
    }

    fun exitTagEditMode() {
        _tagEditMode.value = false
        _tagDialogFor.value = null
    }

    fun showTagDialog(folderUri: String) {
        if (!_tagEditMode.value || _tagOperation.value.isBusy) return
        _tagOperation.value = TagOperationState()
        _tagDialogFor.value = folderUri
    }

    fun dismissTagDialog() {
        if (!_tagOperation.value.isBusy) _tagDialogFor.value = null
    }

    fun createTag(name: String) {
        val targetFolderUri = _tagDialogFor.value
        runTagOperation("create") {
            tagRepository.createAndAssignTag(name, targetFolderUri)
            "已添加标签「${name.trim()}」"
        }
    }

    fun toggleSubfolderTag(folderUri: String, tagId: Long) {
        runTagOperation("toggle") {
            tagRepository.toggleSubfolderTag(folderUri, tagId)
            "标签已更新"
        }
    }

    fun addComicFolder(sourceUri: Uri) {
        val targetUriStr = localComic.value?.folderUri?.takeIf { it.isNotBlank() } ?: run {
            _snackbarMessage.value = "加载失败，请返回重试"
            return
        }
        val targetUri = Uri.parse(targetUriStr)

        viewModelScope.launch(Dispatchers.IO) {
            try {
                val scanResult = coverScanner.scanFolder(sourceUri)
                if (scanResult.pageCount == 0) {
                    _snackbarMessage.value = "所选文件夹中没有图片，不是有效的漫画文件夹"
                    return@launch
                }
                val movedName = folderMover.moveFolder(sourceUri, targetUri)
                if (movedName != null) {
                    repository.refreshSubfolders(localComicId, targetUriStr)
                    _snackbarMessage.value = "已添加「$movedName」"
                } else {
                    _snackbarMessage.value = "移动失败，请重试"
                }
            } catch (e: Exception) {
                _snackbarMessage.value = "添加失败，请重试"
            }
        }
    }

    // ---- 批量选择 ----

    private val _selectionMode = MutableStateFlow(false)
    val selectionMode: StateFlow<Boolean> = _selectionMode.asStateFlow()

    private val _selectedUris = MutableStateFlow<Set<String>>(emptySet())
    val selectedUris: StateFlow<Set<String>> = _selectedUris.asStateFlow()

    fun enterBatchMode(uri: String) {
        _contextMenuUri.value = null
        _selectionMode.value = true
        _selectedUris.value = setOf(uri)
    }

    fun onToggleSelection(uri: String) {
        if (!_selectionMode.value) return
        val newSet = _selectedUris.value.toMutableSet()
        if (newSet.contains(uri)) newSet.remove(uri) else newSet.add(uri)
        if (newSet.isEmpty()) {
            _selectionMode.value = false
        }
        _selectedUris.value = newSet
    }

    fun onSelectAll() {
        _selectedUris.value = subfolders.value.map { it.uri.toString() }.toSet()
    }

    fun exitSelectionMode() {
        _selectionMode.value = false
        _selectedUris.value = emptySet()
    }

    // ---- 长按菜单 ----

    fun onLongPress(subfolderUri: String) {
        _contextMenuUri.value = subfolderUri
    }

    fun dismissContextMenu() {
        _contextMenuUri.value = null
    }

    fun requestMove(subfolderUri: String) {
        _contextMenuUri.value = null
        openMovePanel(listOf(subfolderUri))
    }

    private fun openMovePanel(uris: List<String>) {
        if (_isMoving.value || uris.isEmpty()) return
        moveTargets = uris.toList()
        activeDestination = null
        _moveState.value = MovePanelState(total = uris.size,
            names = uris.map { uri -> subfolders.value.find { it.uri.toString() == uri }?.name ?: "漫画" })
        _showMoveDialog.value = true
    }

    fun dismissMoveDialog() {
        if (_isMoving.value) return
        _showMoveDialog.value = false
    }

    fun showBatchMoveDialog() = openMovePanel(_selectedUris.value.toList())

    fun stopMoveQueue() { stopMoves = true; _moveState.value = _moveState.value.copy(stopping = true) }

    fun retryFailedMoves() {
        val destination = activeDestination ?: return
        startMoves { destination }
    }

    fun moveComicToCollection(targetCollectionId: Long) {
        if (targetCollectionId == localComicId) return
        startMoves {
            repository.observeById(targetCollectionId).first()
                ?.takeIf { it.folderUri.isNotBlank() } ?: error("目标合集不存在，请重新选择")
        }
    }

    fun moveToNewCollection(newName: String) {
        startMoves {
            val name = newName.trim()
            require(validCollectionName(name)) { "名称不能为空，不能包含 /、\\ 或控制字符" }
            require(repository.findByName(name) == null) { "同名合集已存在，请直接选择该合集" }
            val root = DocumentFile.fromTreeUri(context, Uri.parse(cachedRootUri ?: error("请先绑定根文件夹")))
                ?: error("无法访问根文件夹，请重新授权")
            require(root.findFile(name) == null) { "根文件夹已存在同名项目，请重新扫描或更换名称" }
            val dir = root.createDirectory(name) ?: error("创建合集失败，请检查写入权限")
            val id = try { repository.create(name, "", dir.uri.toString(), "COLLECTION") }
                catch (e: Exception) { dir.delete(); throw e }
            LocalComic(id, name, "", dir.uri.toString(), "COLLECTION", 0)
        }
    }

    private fun startMoves(destination: suspend () -> LocalComic) {
        if (_isMoving.value || moveTargets.isEmpty()) return
        val pending = moveTargets.toList()
        stopMoves = false
        _isMoving.value = true
        _moveState.value = _moveState.value.copy(busy = true, completed = false, error = null, failures = emptyList(), stopping = false, processed = _moveState.value.succeeded)
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val target = destination()
                activeDestination = target
                val result = runMoveBatch(pending, { stopMoves }, { uri ->
                    val name = subfolders.value.find { it.uri.toString() == uri }?.name ?: "漫画"
                    _moveState.value = _moveState.value.copy(current = name, destination = target.name)
                    comicRelocator.move(uri, target)
                }, { uri, success, count ->
                    if (success) {
                        _moveState.value = _moveState.value.copy(succeeded = _moveState.value.succeeded + 1)
                        _selectedUris.value = _selectedUris.value - uri
                    }
                    _moveState.value = _moveState.value.copy(processed = _moveState.value.total - pending.size + count)
                })
                val remaining = result.remaining
                val failures = result.failures.map { (uri, error) ->
                    val name = subfolders.value.find { it.uri.toString() == uri }?.name ?: "漫画"
                    "$name：${moveError(error)}"
                }
                moveTargets = remaining
                _selectionMode.value = _selectedUris.value.isNotEmpty()
                _moveState.value = _moveState.value.copy(completed = true, failures = failures,
                    remaining = remaining.size, current = "", processed = _moveState.value.succeeded,
                    error = if (stopMoves) "已停止后续任务，当前漫画已处理完毕" else null)
                _snackbarMessage.value = "已移动 ${_moveState.value.succeeded}/${_moveState.value.total} 本到「${target.name}」"
                if (remaining.isEmpty()) _showMoveDialog.value = false
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { _moveState.value = _moveState.value.copy(error = moveError(e)) }
            finally {
                _isMoving.value = false
                _moveState.value = _moveState.value.copy(busy = false, stopping = false)
            }
        }
    }

    private fun moveError(e: Exception): String = when (e) {
        is SecurityException -> "文件夹权限失效，请重新授权"
        else -> e.message?.takeIf { it.isNotBlank() } ?: "操作失败，请重试"
    }

    private var cachedRootUri: String? = null
    init {
        viewModelScope.launch { settingsManager.rootFolderUri.collect { cachedRootUri = it } }
    }

    fun requestDeleteComic(subfolderUri: String) {
        _contextMenuUri.value = null
        _deleteConfirmUri.value = subfolderUri
    }

    fun showBatchDeleteConfirm() {
        if (_selectedUris.value.isEmpty()) return
        _deleteConfirmUri.value = "BATCH"
    }

    fun confirmBatchDelete() {
        val uris = _selectedUris.value.toList()
        if (uris.isEmpty() || _isDeleting.value) return
        _isDeleting.value = true
        viewModelScope.launch(Dispatchers.IO) {
            try {
                var success = 0
                val failed = mutableSetOf<String>()
                for (uriStr in uris) {
                    if (deletePhysicalFolder(uriStr)) {
                        repository.deleteSubfolderByUri(uriStr)
                        success++
                    } else failed.add(uriStr)
                }
                _deleteConfirmUri.value = null
                _selectedUris.value = failed
                _selectionMode.value = failed.isNotEmpty()
                _snackbarMessage.value = if (failed.isEmpty()) "已删除 $success 项"
                    else "已删除 $success 项，${failed.size} 项失败；保留失败项，请检查写入权限"
            } catch (e: Exception) {
                _deleteConfirmUri.value = null
                _snackbarMessage.value = "批量删除失败，请重试"
            } finally {
                _isDeleting.value = false
            }
        }
    }

    private fun deletePhysicalFolder(uriStr: String): Boolean {
        return try {
            val uri = Uri.parse(uriStr)
            val doc = DocumentFile.fromSingleUri(context, uri)
            doc?.delete() == true
        } catch (_: SecurityException) {
            false
        } catch (_: Exception) {
            false
        }
    }

    fun cancelDeleteComic() {
        _deleteConfirmUri.value = null
    }

    fun confirmDeleteComic() {
        val uriStr = _deleteConfirmUri.value ?: return
        // 批量删除走单独逻辑
        if (uriStr == "BATCH") {
            confirmBatchDelete()
            return
        }
        if (_isDeleting.value) return
        _isDeleting.value = true
        viewModelScope.launch(Dispatchers.IO) {
            try {
                if (!deletePhysicalFolder(uriStr)) {
                    _deleteConfirmUri.value = null
                    _snackbarMessage.value = "删除失败，记录已保留；请检查写入权限或重新扫描"
                    return@launch
                }
                _deleteConfirmUri.value = null
                repository.deleteSubfolderByUri(uriStr)
                _snackbarMessage.value = "已删除"
            } catch (e: SecurityException) {
                _deleteConfirmUri.value = null
                _snackbarMessage.value = "删除失败：权限不足"
            } catch (e: Exception) {
                _deleteConfirmUri.value = null
                _snackbarMessage.value = "删除失败，请重试"
            } finally {
                _isDeleting.value = false
            }
        }
    }

    fun dismissSnackbar() {
        _snackbarMessage.value = null
    }
}
