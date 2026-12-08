package com.example.comiclibrary.ui.localcomics

import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.comiclibrary.data.local.entity.TagEntity
import com.example.comiclibrary.data.local.dao.SubfolderDao
import com.example.comiclibrary.util.ComicRelocator
import com.example.comiclibrary.util.DirectoryReader
import com.example.comiclibrary.util.DirectoryEntry
import com.example.comiclibrary.data.repository.LocalComicRepository
import com.example.comiclibrary.data.repository.LocalComicTagRepository
import com.example.comiclibrary.domain.model.LocalComic
import com.example.comiclibrary.util.CoverScanner
import com.example.comiclibrary.util.FolderMover
import com.example.comiclibrary.util.NaturalSort
import com.example.comiclibrary.util.RootFolderScanner
import com.example.comiclibrary.util.SettingsManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

@HiltViewModel
class LocalComicsViewModel @Inject constructor(
    private val repository: LocalComicRepository,
    private val tagRepository: LocalComicTagRepository,
    private val settingsManager: SettingsManager,
    private val rootFolderScanner: RootFolderScanner,
    private val coverScanner: CoverScanner,
    private val folderMover: FolderMover,
    private val authorImporter: AuthorImporter,
    private val zipImporter: ZipComicImporter,
    private val subfolderDao: SubfolderDao,
    private val directoryReader: DirectoryReader,
    private val relocator: ComicRelocator,
    @ApplicationContext private val context: Context
) : ViewModel() {

    private val _uiState = MutableStateFlow(LocalComicsUiState())
    val uiState: StateFlow<LocalComicsUiState> = _uiState.asStateFlow()

    private val _authorImport = MutableStateFlow<AuthorImportState?>(null)
    internal val authorImport = _authorImport.asStateFlow()
    private val _isZipImport = MutableStateFlow(false)
    internal val isZipImport = _isZipImport.asStateFlow()
    private var authorImportRoot: String? = null

    internal fun previewAuthorImport(file: Uri) {
        previewImport(file, isZip = false)
    }

    internal fun hasSavedAuthorTable(): Boolean = authorImporter.hasSavedRecords()

    internal fun previewSavedAuthorTable() {
        previewImport(null, isZip = false)
    }

    internal fun previewZipImport(folder: Uri) {
        previewImport(folder, isZip = true)
    }

    private fun previewImport(file: Uri?, isZip: Boolean) {
        val root = cachedRootUri ?: return
        if (_uiState.value.isScanning || _authorImport.value != null) return
        _isZipImport.value = isZip
        authorImportRoot = root
        _authorImport.value = AuthorImportState(isReading = true)
        viewModelScope.launch(Dispatchers.IO) {
            try {
                if (isZip) context.contentResolver.takePersistableUriPermission(
                    requireNotNull(file), android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                val rootUri = Uri.parse(root)
                val items = rootFolderScanner.withStableIndex {
                    when {
                        isZip -> zipImporter.preview(requireNotNull(file), rootUri)
                        file == null -> authorImporter.previewSaved(rootUri)
                        else -> authorImporter.preview(file, rootUri)
                    }
                }
                _authorImport.value = AuthorImportState(items = items,
                    remaining = items.filter { it.manualCollection == null && it.duplicate == null }.mapNotNull { it.source })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _authorImport.value = AuthorImportState(error = authorImportError(e))
            }
        }
    }

    internal fun chooseAuthorTableAssignment(source: String, useTable: Boolean) {
        _authorImport.update { state ->
            if (state == null || state.isReading || state.hasStarted ||
                state.items.none { it.source == source && (it.manualCollection != null || it.duplicate != null) }) state
            else state.copy(remaining = if (useTable) (state.remaining + source).distinct()
                else state.remaining - source)
        }
    }

    internal fun executeAuthorImport() {
        val state = _authorImport.value ?: return
        val root = authorImportRoot ?: return
        if (state.isReading || state.isMoving || state.remaining.isEmpty() || _uiState.value.isScanning) return
        _authorImport.value = state.copy(isMoving = true, hasStarted = true, failures = emptyList())
        viewModelScope.launch(Dispatchers.IO) {
            rootFolderScanner.withStableIndex { runAuthorImport(state, root) }
        }
    }

    private suspend fun runAuthorImport(state: AuthorImportState, root: String) {
        val bySource = state.items.associateBy { it.source }
        val destinations = mutableMapOf<String, LocalComic>()
        var succeeded = state.succeeded
        try {
            check(settingsManager.rootFolderUri.first() == root) { "根文件夹已更换，请重新导入" }
            val result = runMoveBatch(state.remaining, { _authorImport.value?.isStopping == true }, { source ->
                val item = bySource.getValue(source)
                val description = if (item.duplicate == null) "${item.id} → ${item.author}"
                    else "正在删除「未收录至合集」中的 ${item.duplicate.sourceName}"
                _authorImport.update { it?.copy(current = description) }
                if (_isZipImport.value) zipImporter.import(item, Uri.parse(root))
                else authorImporter.move(item, Uri.parse(root), destinations)
            }, { _, success, _ ->
                if (success) {
                    succeeded++
                    _authorImport.update { it?.copy(succeeded = succeeded) }
                }
            })
            val failures = result.failures.map { (source, error) ->
                "${bySource.getValue(source).id} · ${authorImportError(error)}"
            }
            _authorImport.update { it?.copy(remaining = result.remaining, failures = failures) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _authorImport.update { it?.copy(error = authorImportError(e)) }
        } finally {
            _authorImport.update { it?.copy(isMoving = false, isStopping = false, current = null) }
        }
    }

    internal fun stopAuthorImport() {
        _authorImport.update { it?.copy(isStopping = true) }
    }

    internal fun dismissAuthorImport() {
        val state = _authorImport.value ?: return
        if (!state.isReading && !state.isMoving) {
            _authorImport.value = null
            authorImportRoot = null
        }
    }

    private fun authorImportError(error: Exception): String = when (error) {
        is SecurityException -> "文件访问权限失效，请重新选择文件或授权文件夹"
        is java.util.zip.ZipException -> "ZIP 损坏、加密或包含不安全路径，请检查压缩包"
        is org.json.JSONException -> "作者清单 JSON 格式无效"
        else -> error.message ?: "操作失败，请重试"
    }

    val localComics: StateFlow<List<LocalComic>> = combine(
        settingsManager.rootFolderUri,
        repository.observeManaged()
    ) { rootUri, managed ->
        if (rootUri == null) {
            emptyList()
        } else {
            managed
        }
    }.catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** 按首字母分组后的合集列表，用于字母索引快速定位 */
    data class LetterGroup(val letter: String, val items: List<LocalComic>)

    val groupedComics: StateFlow<List<LetterGroup>> = localComics.map { comics: List<LocalComic> ->
        // 自然排序：数字按数值比较，文字用 Collator 多语言排序
        comics.sortedWith(compareBy(NaturalSort.comparator()) { it.name })
            .groupBy { comic: LocalComic -> getGroupLetter(comic.name) }
            .entries
            .sortedWith { (letterA, _), (letterB, _) ->
                // A-Z 排前面，按自然顺序；CJK 字符排后面，按 Unicode 码点
                val aIsLatin = letterA.length == 1 && letterA[0] in 'A'..'Z'
                val bIsLatin = letterB.length == 1 && letterB[0] in 'A'..'Z'
                when {
                    aIsLatin && bIsLatin -> letterA.compareTo(letterB)
                    !aIsLatin && !bIsLatin -> letterA.compareTo(letterB)
                    aIsLatin -> -1
                    else -> 1
                }
            }
            .map { (letter: String, items: List<LocalComic>) -> LetterGroup(letter, items) }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // ---- 标签相关 ----

    private val _selectedTagIds = MutableStateFlow<Set<Long>>(emptySet())
    val allTags: StateFlow<List<TagEntity>> = tagRepository.observeAllTags()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val selectedTagIds = combine(_selectedTagIds, allTags) { selected, tags ->
        val available = tags.mapTo(hashSetOf()) { it.id }
        selected.intersect(available)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    private val libraryComics = subfolderDao.observeManagedComics()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val comicTagMap = tagRepository.observeAllSubfolderTagPairs()
        .map { pairs -> pairs.groupBy({ it.folderUri }, { it.tagId }).mapValues { it.value.toSet() } }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    val tagComicCounts = combine(libraryComics, comicTagMap) { comics, tags ->
        comics.flatMap { tags[it.folderUri].orEmpty() }.groupingBy { it }.eachCount()
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    internal val authorSummaries = combine(libraryComics, comicTagMap, allTags) { comics, tags, names ->
        val byId = names.associate { it.id to it.name }
        comics.groupBy { it.localComicId }.mapValues { (_, works) ->
            val topTags = works.flatMap { tags[it.folderUri].orEmpty() }
                .mapNotNull(byId::get).groupingBy { it }.eachCount().entries
                .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
                .take(3).map { it.key }
            AuthorSummary(topTags, works.mapNotNull { it.rating }.takeIf { it.isNotEmpty() }?.average())
        }
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    internal val ratingBand = MutableStateFlow<RatingBand?>(null)
    internal val comicOrder = MutableStateFlow(ComicOrder.Rating)

    internal val filteredWorks = combine(libraryComics, comicTagMap, selectedTagIds, ratingBand, comicOrder) {
        comics, tags, selectedTags, band, order ->
        if (selectedTags.isEmpty() && band == null) emptyList()
        else comics.asSequence().filter { comic ->
            if (band != null) band.matches(comic.rating) else tags[comic.folderUri].orEmpty().containsAll(selectedTags)
        }.sortedWith(comicComparator(order, { it.rating }, { it.pageCount }, { it.name }))
            .map { FilteredWork(it, tags[it.folderUri].orEmpty()) }.toList()
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    internal fun selectRatingBand(band: RatingBand?) {
        clearTagFilter()
        ratingBand.value = band
    }

    internal fun setComicOrder(order: ComicOrder) {
        comicOrder.value = order
        if (order == ComicOrder.Pages) hydratePageCounts()
    }

    internal fun hydratePageCounts() {
        viewModelScope.launch {
            try {
                rootFolderScanner.hydrateLibraryMetadata()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(snackbarMessage = "无法统计部分漫画页数") }
            }
        }
    }

    fun toggleTagFilter(tagId: Long) {
        ratingBand.value = null
        _selectedTagIds.update { current ->
            if (tagId in current) current - tagId else current + tagId
        }
    }

    fun clearTagFilter() {
        _selectedTagIds.value = emptySet()
    }

    // ---- 多语言首字母分组 ----

    /** 拼音 Transliterator 实例（懒加载，可能不可用） */
    private val pinyinTransliterator by lazy {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                android.icu.text.Transliterator.getInstance("Han-Latin")
            } else null
        } catch (_: Exception) {
            null
        }
    }

    /** 获取名称的首字母分组键，支持中文/日文/英文 */
    private fun getGroupLetter(name: String): String {
        val first = name.firstOrNull() ?: return "#"

        // ASCII 大写字母直接返回
        if (first in 'A'..'Z') return first.toString()
        // ASCII 小写字母转大写
        if (first in 'a'..'z') return first.uppercase()
        // 数字归入 #
        if (first.isDigit()) return "#"

        // 日文平假名 → 罗马字首字母
        if (first in '぀'..'ゟ') {
            return kanaToRomajiInitial(first) ?: first.toString()
        }
        // 日文片假名 → 转平假名 → 罗马字首字母
        if (first in '゠'..'ヿ') {
            val hiragana = (first.code - 0x60).toChar()
            return kanaToRomajiInitial(hiragana) ?: first.toString()
        }

        // 中文/韩文等 CJK 字符：尝试用 Transliterator 转拼音取首字母
        if (Character.isIdeographic(first.code) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            pinyinTransliterator?.let { t ->
                try {
                    val latin = t.transliterate(first.toString())
                    val initial = latin.firstOrNull()
                    if (initial != null && initial.isLetter()) {
                        return initial.uppercase()
                    }
                } catch (_: Exception) { }
            }
        }

        // 其他 Unicode 字母：直接用字符本身作为分组
        if (first.isLetter()) return first.toString()

        return "#"
    }

    /** 平假名 → 罗马字首字母映射（五十音图） */
    private fun kanaToRomajiInitial(c: Char): String? = when (c) {
        'あ', 'い', 'う', 'え', 'お' -> "A"
        'か', 'き', 'く', 'け', 'こ' -> "K"
        'さ', 'し', 'す', 'せ', 'そ' -> "S"
        'た', 'ち', 'つ', 'て', 'と' -> "T"
        'な', 'に', 'ぬ', 'ね', 'の' -> "N"
        'は', 'ひ', 'ふ', 'へ', 'ほ' -> "H"
        'ま', 'み', 'む', 'め', 'も' -> "M"
        'や', 'ゆ', 'よ' -> "Y"
        'ら', 'り', 'る', 'れ', 'ろ' -> "R"
        'わ', 'を' -> "W"
        'ん' -> "N"
        else -> null
    }

    val rootFolderName: StateFlow<String?> = settingsManager.rootFolderName
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    // 缓存根文件夹 URI，用于 rescanRoot
    private var cachedRootUri: String? = null

    // 跟踪设置完成状态，并验证已存储的 URI 是否仍可访问
    init {
        viewModelScope.launch {
            settingsManager.rootFolderUri.collect { uri ->
                cachedRootUri = uri
                if (uri != null) {
                    // 验证 URI 是否仍可访问（重装后 SAF 权限可能丢失）
                    val doc = withContext(Dispatchers.IO) {
                        DocumentFile.fromTreeUri(context, Uri.parse(uri))
                    }
                    if (doc == null) {
                        // URI 不可访问，清除绑定，让用户重新设置
                        settingsManager.clearRootFolder()
                        _uiState.update { it.copy(isInitializing = false, isSetupComplete = false, snackbarMessage = "文件夹权限已失效，请重新绑定") }
                        return@collect
                    }
                    // 数据库升级后 fallbackToDestructiveMigration 会清空数据，
                    // 但 DataStore 中的根目录 URI 仍然有效，需要自动重新扫描
                    val comicCount = withContext(Dispatchers.IO) { repository.count() }
                    if (comicCount == 0) {
                        // 数据库为空但有有效根目录 → 自动后台扫描
                        rescanRoot()
                    }
                }
                _uiState.update { it.copy(isInitializing = false, isSetupComplete = uri != null) }
            }
        }
    }

    // ---- 根文件夹绑定（首次使用） ----

    fun bindRootFolder(uri: Uri, name: String) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                _uiState.update { it.copy(isScanning = true, scanProgress = "正在扫描文件夹...") }
                settingsManager.setRootFolder(uri.toString(), name)
                val result = rootFolderScanner.scanAndSync(
                    rootUri = uri,
                    onProgress = { msg ->
                        _uiState.update { it.copy(scanProgress = msg) }
                    }
                )
                val msg = buildString {
                    append("已绑定「${name}」，发现 ${result.collectionsCreated} 个合集、移入 ${result.uncategorizedMoved} 本单本漫画")
                    if (result.errors.isNotEmpty()) {
                        append("，${result.errors.size} 个错误: ${result.errors.take(2).joinToString("; ")}")
                    }
                }
                _uiState.update {
                    it.copy(
                        isSetupComplete = true,
                        isScanning = false,
                        scanProgress = "",
                        snackbarMessage = msg
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isScanning = false,
                        scanProgress = "",
                        snackbarMessage = "扫描失败，请重试"
                    )
                }
            }
        }
    }

    fun rescanRoot() {
        if (_uiState.value.isScanning || _authorImport.value != null) return
        val uriStr = cachedRootUri ?: return
        _uiState.update { it.copy(isScanning = true, scanProgress = "正在重新扫描…") }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                _uiState.update { it.copy(isScanning = true, scanProgress = "正在重新扫描...") }
                val result = rootFolderScanner.scanAndSync(
                    rootUri = Uri.parse(uriStr),
                    quick = false,
                    onProgress = { msg -> _uiState.update { it.copy(scanProgress = msg) } }
                )
                val msg = buildString {
                    append("扫描完成：${result.collectionsCreated} 个合集，${result.uncategorizedMoved} 本移入未收录")
                    if (result.errors.isNotEmpty()) {
                        append("，${result.errors.size} 个错误: ${result.errors.take(2).joinToString("; ")}")
                    }
                }
                _uiState.update {
                    it.copy(
                        isScanning = false,
                        scanProgress = "",
                        snackbarMessage = msg
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(isScanning = false, scanProgress = "", snackbarMessage = "扫描失败，请重试")
                }
            }
        }
    }

    fun changeRootFolder(newUri: Uri, newName: String) {
        if (_uiState.value.isScanning || _authorImport.value != null) return
        _uiState.update { it.copy(isScanning = true, scanProgress = "正在扫描新文件夹...") }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                // 清除旧的合集数据
                repository.deleteAllManaged()
                // 绑定新文件夹
                settingsManager.setRootFolder(newUri.toString(), newName)
                // 扫描
                val result = rootFolderScanner.scanAndSync(
                    rootUri = newUri,
                    onProgress = { msg -> _uiState.update { it.copy(scanProgress = msg) } }
                )
                _uiState.update {
                    it.copy(
                        isScanning = false,
                        scanProgress = "",
                        snackbarMessage = "已切换到「${newName}」，发现 ${result.collectionsCreated} 个合集"
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(isScanning = false, scanProgress = "", snackbarMessage = "切换失败，请重试")
                }
            }
        }
    }

    // ---- FAB 菜单 ----

    fun toggleAddMenu() {
        _uiState.update { it.copy(showAddMenu = !it.showAddMenu) }
    }

    fun dismissAddMenu() {
        _uiState.update { it.copy(showAddMenu = false) }
    }

    fun toggleOverflowMenu() {
        _uiState.update { it.copy(showOverflowMenu = !it.showOverflowMenu) }
    }

    fun dismissOverflowMenu() {
        _uiState.update { it.copy(showOverflowMenu = false) }
    }

    // ---- 创建新合集 ----

    fun showCreateCollectionDialog() {
        _uiState.update { it.copy(showAddMenu = false, showCreateCollectionDialog = true) }
    }

    fun dismissCreateCollectionDialog() {
        _uiState.update { it.copy(showCreateCollectionDialog = false) }
    }

    fun createCollection(name: String) {
        val rootUriStr = cachedRootUri ?: run {
            _uiState.update { it.copy(snackbarMessage = "根文件夹未绑定") }
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val rootUri = Uri.parse(rootUriStr)
                val rootDoc = DocumentFile.fromTreeUri(context, rootUri)
                if (rootDoc == null) {
                    _uiState.update { it.copy(showCreateCollectionDialog = false, snackbarMessage = "无法访问根文件夹") }
                    return@launch
                }
                val newDir = rootDoc.createDirectory(name)
                if (newDir == null) {
                    _uiState.update { it.copy(showCreateCollectionDialog = false, snackbarMessage = "创建文件夹失败，可能已存在同名文件夹") }
                    return@launch
                }
                // 创建 DB 条目
                repository.create(
                    name = name,
                    description = "",
                    folderUri = newDir.uri.toString(),
                    sourceType = "COLLECTION"
                )
                _uiState.update { it.copy(showCreateCollectionDialog = false, snackbarMessage = "已创建合集「$name」") }
            } catch (e: Exception) {
                _uiState.update { it.copy(showCreateCollectionDialog = false, snackbarMessage = "创建失败: ${e.message}") }
            }
        }
    }

    // ---- 旧 CRUD 方法 ----

    fun createLocalComic(name: String, description: String, folderUri: String) {
        viewModelScope.launch {
            try {
                val id = repository.create(
                    name = name.ifBlank { "未命名" },
                    description = description,
                    folderUri = folderUri
                )
                _uiState.update { it.copy(snackbarMessage = "已添加") }
                launch {
                    try { repository.refreshSubfolders(id, folderUri) } catch (_: Exception) { }
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(snackbarMessage = "创建失败: ${e.message}") }
            }
        }
    }

    fun requestDelete(id: Long) {
        if (_uiState.value.deleteConfirmId != null) return
        runAuthorDeletion(id) { root, source, comics ->
            if (comics.isEmpty()) {
                deleteEmptyAuthor(id, root, source)
                _uiState.update { it.copy(snackbarMessage = "已删除空作者文件夹") }
            } else {
                _uiState.update { state ->
                    state.copy(deleteConfirmId = id, deleteComicNames = comics.map { it.comicName })
                }
            }
        }
    }

    fun cancelDelete() {
        if (!_uiState.value.isScanning) {
            _uiState.update { it.copy(deleteConfirmId = null, deleteComicNames = emptyList()) }
        }
    }

    fun confirmDelete(targetId: Long?) {
        val sourceId = _uiState.value.deleteConfirmId ?: return
        runAuthorDeletion(sourceId) { root, source, comics ->
            if (comics.isNotEmpty()) {
                val target = if (targetId == null) authorImporter.resolveCollection(
                    root, RootFolderScanner.UNCATEGORIZED_NAME
                ) else repository.observeById(targetId).first() ?: error("目标作者已不存在")
                check(target.id != sourceId && directoryReader.list(root).any {
                    it.isDirectory && it.uri.toString() == target.folderUri
                }) { "目标作者文件夹无法访问" }
                val indexed = repository.observeSubfolders(sourceId).first()
                val sources = (comics.map { it.uri.toString() } + indexed.map { it.uri.toString() }).distinct()
                sources.forEachIndexed { index, comicUri ->
                    _uiState.update { it.copy(scanProgress = "正在迁移漫画 ${index + 1}/${sources.size}…") }
                    relocator.move(comicUri, target, manuallyAssigned = true)
                }
            }
            deleteEmptyAuthor(sourceId, root, source)
            _uiState.update {
                it.copy(snackbarMessage = if (comics.isEmpty()) "已删除空作者文件夹" else "已迁移漫画并删除作者文件夹")
            }
        }
    }

    private fun runAuthorDeletion(
        id: Long, operation: suspend (root: Uri, source: Uri, comics: List<DirectoryEntry>) -> Unit
    ) {
        val root = cachedRootUri ?: return
        if (_uiState.value.isScanning || _authorImport.value != null) return
        _uiState.update {
            it.copy(deleteConfirmId = null, deleteComicNames = emptyList(), isScanning = true,
                scanProgress = "正在检查作者文件夹…")
        }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                rootFolderScanner.withStableIndex {
                    check(settingsManager.rootFolderUri.first() == root) { "根文件夹已更换，请重试" }
                    val collection = repository.observeById(id).first() ?: error("作者已不存在")
                    check(collection.sourceType == "COLLECTION") { "请选择作者合集" }
                    val rootUri = Uri.parse(root)
                    val sourceUri = Uri.parse(collection.folderUri)
                    check(directoryReader.list(rootUri, requireComplete = true).any {
                        it.uri == sourceUri && it.isDirectory
                    }) { "作者文件夹已变化，请刷新后重试" }
                    val children = directoryReader.list(sourceUri, rootUri, requireComplete = true)
                    check(children.all { it.isDirectory || it.isZip }) { "作者文件夹包含其他文件，请先移出这些文件" }
                    operation(rootUri, sourceUri, children)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(snackbarMessage = "删除未完成：${e.message ?: "请重试"}") }
            } finally {
                _uiState.update { it.copy(isScanning = false, scanProgress = "") }
            }
        }
    }

    private suspend fun deleteEmptyAuthor(id: Long, root: Uri, source: Uri) = withContext(NonCancellable) {
        check(directoryReader.list(source, root, requireComplete = true).isEmpty()) { "作者文件夹仍有内容，未删除" }
        check(android.provider.DocumentsContract.deleteDocument(context.contentResolver, source)) {
            "文件夹删除失败，请检查写入权限"
        }
        repository.delete(id)
    }

    fun startEdit(id: Long) {
        _uiState.update { it.copy(showEditDialogForId = id) }
    }

    fun cancelEdit() {
        _uiState.update { it.copy(showEditDialogForId = null) }
    }

    fun updateLocalComic(id: Long, name: String, description: String) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                // 获取当前条目以比较名称和获取 folderUri
                val current = repository.observeById(id).first()
                if (current == null) {
                    _uiState.update { it.copy(showEditDialogForId = null, snackbarMessage = "合集不存在") }
                    return@launch
                }

                // 如果名称变化且 folderUri 有效，尝试重命名物理文件夹
                var newFolderUri: String? = null
                if (name != current.name && current.folderUri.isNotBlank()) {
                    try {
                        val docUri = android.net.Uri.parse(current.folderUri)
                        val renamedUri = android.provider.DocumentsContract.renameDocument(
                            context.contentResolver, docUri, name
                        )
                        if (renamedUri != null) {
                            newFolderUri = renamedUri.toString()
                        }
                    } catch (_: Exception) {
                        // 物理重命名失败（如权限不足、非本地存储），仅改 DB 名称
                    }
                }

                // 更新 DB
                repository.update(id, name, description)
                if (newFolderUri != null) {
                    repository.updateFolderUri(id, newFolderUri)
                }

                _uiState.update { it.copy(showEditDialogForId = null, snackbarMessage = "已更新") }
            } catch (e: Exception) {
                _uiState.update { it.copy(showEditDialogForId = null, snackbarMessage = "更新失败，请重试") }
            }
        }
    }

    // ---- 添加单本漫画到合集 ----

    fun onAddZip(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                require(DocumentFile.fromSingleUri(context, uri)?.name?.endsWith(".zip", true) == true) { "请选择 ZIP 压缩包" }
                onAddSingleComic(uri)
            } catch (error: Exception) {
                _uiState.update { it.copy(snackbarMessage = error.message ?: "无法读取 ZIP") }
            }
        }
    }

    fun onAddSingleComic(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val coverResult = coverScanner.scanFolder(uri)
                if (coverResult.pageCount == 0) {
                    _uiState.update { it.copy(snackbarMessage = "所选文件夹中没有图片") }
                    return@launch
                }
                _uiState.update { it.copy(
                    showAddToCollectionDialog = true,
                    pendingComicUri = uri.toString()
                ) }
            } catch (e: Exception) {
                _uiState.update { it.copy(snackbarMessage = "读取漫画失败：${e.message ?: "请检查文件权限"}") }
            }
        }
    }

    fun dismissAddToCollectionDialog() {
        _uiState.update { it.copy(showAddToCollectionDialog = false, pendingComicUri = null) }
    }

    fun addComicToCollection(collectionId: Long) {
        val uriStr = _uiState.value.pendingComicUri ?: return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val targetCollection = repository.observeById(collectionId).first()
                if (targetCollection == null || targetCollection.folderUri.isBlank()) {
                    _uiState.update { it.copy(showAddToCollectionDialog = false, snackbarMessage = "目标合集不存在") }
                    return@launch
                }
                val sourceUri = Uri.parse(uriStr)
                val sourceName = if (android.provider.DocumentsContract.isDocumentUri(context, sourceUri))
                    DocumentFile.fromSingleUri(context, sourceUri)?.name else null
                val movedName = if (sourceName?.endsWith(".zip", true) == true)
                    folderMover.copyZip(sourceUri, Uri.parse(targetCollection.folderUri)).name
                else folderMover.moveFolder(sourceUri, Uri.parse(targetCollection.folderUri))
                if (movedName != null) {
                    repository.refreshSubfolders(collectionId, targetCollection.folderUri)
                    _uiState.update { it.copy(showAddToCollectionDialog = false, snackbarMessage = "已添加到「${targetCollection.name}」") }
                } else {
                    _uiState.update { it.copy(showAddToCollectionDialog = false, snackbarMessage = "添加失败，请重试") }
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(showAddToCollectionDialog = false, snackbarMessage = "添加失败，请重试") }
            }
        }
    }

    fun dismissSnackbar() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }
}
