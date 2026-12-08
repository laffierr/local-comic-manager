package com.example.comiclibrary.ui.localcomics

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.saveable.rememberSaveable
import com.example.comiclibrary.domain.model.Comic
import com.example.comiclibrary.domain.model.LocalComic
import com.example.comiclibrary.util.RootFolderScanner
import androidx.compose.runtime.key
import com.example.comiclibrary.ui.component.ComicCoverCard
import java.util.Locale
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SdCard
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Sell
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.comiclibrary.ui.component.EmptyStateView
import com.example.comiclibrary.ui.component.TagSearchBar

private const val UNREGISTERED_UNCATEGORIZED_ID = -1L

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LocalComicsScreen(
    onClick: (Long) -> Unit,
    onReadComic: (Long, String) -> Unit,
    onEditComicTags: (String) -> Unit,
    onNavigateToTags: () -> Unit = {},
    onThemeSettings: () -> Unit = {},
    viewModel: LocalComicsViewModel = hiltViewModel()
) {
    val localComics by viewModel.localComics.collectAsStateWithLifecycle()
    val alphabeticalGroups by viewModel.groupedComics.collectAsStateWithLifecycle()
    val summaries by viewModel.authorSummaries.collectAsStateWithLifecycle()
    val filteredWorks by viewModel.filteredWorks.collectAsStateWithLifecycle()
    val band by viewModel.ratingBand.collectAsStateWithLifecycle()
    val order by viewModel.comicOrder.collectAsStateWithLifecycle()
    var sortAuthorsByRating by rememberSaveable { mutableStateOf(false) }
    var mode by rememberSaveable { mutableStateOf(FilterMode.Tags) }
    val groupedComics = remember(alphabeticalGroups, sortAuthorsByRating, summaries) {
        if (!sortAuthorsByRating) alphabeticalGroups
        else listOf(LocalComicsViewModel.LetterGroup("", alphabeticalGroups.flatMap { it.items }
            .sortedByDescending { summaries[it.id]?.average ?: -1.0 }))
    }
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val authorImport by viewModel.authorImport.collectAsStateWithLifecycle()
    val rootFolderName by viewModel.rootFolderName.collectAsStateWithLifecycle()
    val allTags by viewModel.allTags.collectAsStateWithLifecycle()
    val selectedTagIds by viewModel.selectedTagIds.collectAsStateWithLifecycle()
    val isFiltering = band != null || selectedTagIds.isNotEmpty()
    val tagComicCounts by viewModel.tagComicCounts.collectAsStateWithLifecycle()
    var scrollToLetter by remember { mutableStateOf<String?>(null) }
    // 删除作者时列表会临时切换为进度界面，滚动状态需保留在分支之外。
    val listState = rememberLazyListState()
    val context = androidx.compose.ui.platform.LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val authorFilePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.previewAuthorImport(uri)
    }

    authorImport?.let { state ->
        AuthorImportDialog(state, viewModel::executeAuthorImport, viewModel::stopAuthorImport,
            viewModel::dismissAuthorImport, viewModel::chooseAuthorTableAssignment)
    }

    // SAF 文件夹选择器（首次设置用）
    val setupFolderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri != null) {
            // 持久化权限，防止重启后无法访问
            context.contentResolver.takePersistableUriPermission(
                uri,
                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
            val doc = DocumentFile.fromTreeUri(context, uri)
            val name = doc?.name ?: "漫画库"
            viewModel.bindRootFolder(uri, name)
        }
    }

    // 更换根文件夹选择器
    val changeRootPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.dismissOverflowMenu()
            // 持久化新文件夹权限
            context.contentResolver.takePersistableUriPermission(
                uri,
                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
            val doc = DocumentFile.fromTreeUri(context, uri)
            val name = doc?.name ?: "漫画库"
            viewModel.changeRootFolder(uri, name)
        }
    }


    LaunchedEffect(uiState.snackbarMessage) {
        uiState.snackbarMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.dismissSnackbar()
        }
    }

    if (uiState.isInitializing) {
        // ========== 状态 A：正在初始化，显示加载画面 ==========
        // 避免闪现欢迎页——等到 DataStore 读取完成后再决定显示状态 B 还是 C
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator()
                Spacer(Modifier.height(16.dp))
                Text(
                    "正在加载…",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    } else if (!uiState.isSetupComplete) {
        // ========== 状态 B：未绑定根文件夹，显示引导页 ==========
        SetupRootFolderContent(
            isScanning = uiState.isScanning,
            scanProgress = uiState.scanProgress,
            onSelectFolder = { setupFolderPicker.launch(null) }
        )
    } else {
        // ========== 状态 C：已绑定根文件夹，显示合集列表 ==========
        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    title = { Text(rootFolderName ?: "本地漫画") },
                    actions = {
                        IconButton(
                            onClick = { viewModel.rescanRoot() },
                            enabled = !uiState.isScanning
                        ) {
                            if (uiState.isScanning) {
                                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Filled.Refresh, contentDescription = "重新扫描")
                            }
                        }
                        Box {
                            IconButton(onClick = { viewModel.toggleOverflowMenu() }) {
                                Icon(Icons.Filled.MoreVert, contentDescription = "更多选项")
                            }
                            DropdownMenu(
                                expanded = uiState.showOverflowMenu,
                                onDismissRequest = { viewModel.dismissOverflowMenu() }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("重新扫描") },
                                    onClick = {
                                        viewModel.dismissOverflowMenu()
                                        viewModel.rescanRoot()
                                    },
                                    leadingIcon = { Icon(Icons.Filled.Refresh, contentDescription = null) }
                                )
                                DropdownMenuItem(
                                    text = { Text("更换根文件夹") },
                                    onClick = { changeRootPicker.launch(null) },
                                    leadingIcon = { Icon(Icons.Filled.SwapHoriz, contentDescription = null) }
                                )
                            }
                        }
                    }
                )
            },
            floatingActionButton = {
                Box {
                    FloatingActionButton(
                        onClick = { viewModel.toggleAddMenu() }
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "添加")
                    }
                    DropdownMenu(
                        expanded = uiState.showAddMenu,
                        onDismissRequest = { viewModel.dismissAddMenu() }
                    ) {
                        if (viewModel.hasSavedAuthorTable()) DropdownMenuItem(
                            text = { Text("用已保存的作者清单刷新") },
                            enabled = !uiState.isScanning,
                            onClick = {
                                viewModel.dismissAddMenu()
                                viewModel.previewSavedAuthorTable()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(if (viewModel.hasSavedAuthorTable()) "更新作者清单" else "导入作者清单") },
                            enabled = !uiState.isScanning,
                            onClick = {
                                viewModel.dismissAddMenu()
                                authorFilePicker.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
                            }
                        )
                    }
                }
            }
        ) { innerPadding ->
            Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LibraryFilterMenu(mode, onSelect = {
                        if (mode != it) viewModel.selectRatingBand(null)
                        mode = it
                    })
                    if (isFiltering) ComicOrderControl(order, viewModel::setComicOrder)
                    else TextButton(onClick = { sortAuthorsByRating = !sortAuthorsByRating }) {
                        Text(if (sortAuthorsByRating) "作者按均分" else "作者按名称")
                    }
                }
                when (mode) {
                    FilterMode.Authors -> AuthorSearch(
                        localComics, onClick, Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                    )
                    FilterMode.Ratings -> RatingFilterMenu(band, viewModel::selectRatingBand)
                    FilterMode.Tags -> TagSearchBar(
                    allTags = allTags,
                    tagComicCounts = tagComicCounts,
                    selectedTagIds = selectedTagIds,
                    onTagToggled = { viewModel.toggleTagFilter(it) },
                    onClearSelection = { viewModel.clearTagFilter() },
                    onManageTags = onNavigateToTags,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                    )
                }

                if (uiState.isScanning) {
                    Column(
                        modifier = Modifier.fillMaxSize().padding(16.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        CircularProgressIndicator()
                        Spacer(Modifier.height(16.dp))
                        Text(uiState.scanProgress, style = MaterialTheme.typography.bodyMedium)
                    }
                } else if (isFiltering) {
                    if (filteredWorks.isEmpty()) {
                        EmptyStateView(Icons.Filled.Folder, "没有符合条件的漫画", "可以修改或清除筛选")
                    } else {
                        val tagNames = remember(allTags) { allTags.associate { it.id to it.name } }
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(120.dp),
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 88.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(filteredWorks, key = { it.comic.id }) { work ->
                                val comic = work.comic
                                ComicCoverCard(
                                    Comic(comic.id, comic.name, comic.folderUri, comic.coverUri,
                                        comic.pageCount, 0, null, false),
                                    onClick = { onReadComic(comic.localComicId, comic.folderUri) },
                                    tags = work.tagIds.mapNotNull(tagNames::get).sorted(),
                                    rating = comic.rating,
                                    onEditTags = { onEditComicTags(comic.folderUri) }
                                )
                            }
                        }
                    }
                } else if (localComics.isEmpty()) {
                    EmptyStateView(
                        icon = Icons.Filled.Folder,
                        title = "还没有合集",
                        subtitle = "在根文件夹中放入漫画文件夹或 ZIP，然后点击刷新"
                    )
                } else {
                    val letters = groupedComics.map { it.letter }

                    // 响应字母索引点击
                    LaunchedEffect(scrollToLetter) {
                        scrollToLetter?.let { letter ->
                            var lazyIndex = 0
                            for (group in groupedComics) {
                                if (group.letter == letter) break
                                lazyIndex += (if (group.letter.isEmpty()) 0 else 1) + group.items.size
                            }
                            listState.scrollToItem(lazyIndex)
                            scrollToLetter = null
                        }
                    }

                    Box(modifier = Modifier.weight(1f)) {
                        LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                        groupedComics.forEach { group ->
                            if (group.letter.isNotEmpty()) item(key = "header_${group.letter}") {
                                Text(
                                    text = group.letter,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                        .padding(horizontal = 16.dp, vertical = 6.dp),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            items(items = group.items, key = { it.id }) { item ->
                                val isUncategorized = item.sourceType == "UNCATEGORIZED"
                                ListItem(
                                    headlineContent = { Text(item.name) },
                                    supportingContent = {
                                        Column {
                                            if (item.description.isNotBlank()) Text(item.description, maxLines = 2)
                                            val summary = summaries[item.id]
                                            val average = summary?.average
                                            Text(if (average == null) "暂无评分" else
                                                "均分 ${String.format(Locale.getDefault(), "%.1f", average)} / 10")
                                            summary?.topTags?.takeIf { it.isNotEmpty() }?.let { Text(it.joinToString(" · ")) }
                                        }
                                    },
                                    leadingContent = {
                                        Icon(
                                            if (isUncategorized) Icons.Filled.SdCard else Icons.Filled.Folder,
                                            contentDescription = null,
                                            tint = if (isUncategorized)
                                                MaterialTheme.colorScheme.outline
                                            else
                                                MaterialTheme.colorScheme.primary
                                        )
                                    },
                                    trailingContent = {
                                        if (!isUncategorized) {
                                            IconButton(onClick = { viewModel.startEdit(item.id) }) {
                                                Icon(Icons.Outlined.Edit, contentDescription = "编辑")
                                            }
                                        }
                                    },
                                    modifier = @Suppress("DEPRECATION") @OptIn(ExperimentalFoundationApi::class)
                                        Modifier.combinedClickable(
                                            onClick = { onClick(item.id) },
                                            onLongClick = {
                                                if (!isUncategorized) {
                                                    viewModel.requestDelete(item.id)
                                                }
                                            }
                                        )
                                )
                            }
                        }
                    }

                    // 右侧字母索引条
                    if (letters.size > 1) {
                        Column(
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .padding(end = 4.dp, top = 8.dp, bottom = 8.dp),
                            verticalArrangement = Arrangement.Center
                        ) {
                            letters.forEach { letter ->
                                Text(
                                    text = letter,
                                    modifier = Modifier
                                        .clickable { scrollToLetter = letter }
                                        .padding(horizontal = 8.dp, vertical = 1.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }
            } // Column
        }

        // Edit dialog
        uiState.showEditDialogForId?.let { editId ->
            val target = localComics.find { it.id == editId }
            if (target != null) {
                var editedName by remember(target) { mutableStateOf(target.name) }
                var editedDesc by remember(target) { mutableStateOf(target.description) }
                AlertDialog(
                    onDismissRequest = { viewModel.cancelEdit() },
                    title = { Text("编辑合集") },
                    text = {
                        Column {
                            OutlinedTextField(
                                value = editedName,
                                onValueChange = { editedName = it },
                                label = { Text("名称") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = editedDesc,
                                onValueChange = { editedDesc = it },
                                label = { Text("描述") },
                                minLines = 3,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    },
                    confirmButton = {
                        TextButton(
                            onClick = { viewModel.updateLocalComic(editId, editedName, editedDesc) },
                            enabled = editedName.isNotBlank()
                        ) { Text("确认") }
                    },
                    dismissButton = { TextButton(onClick = { viewModel.cancelEdit() }) { Text("取消") } }
                )
            }
        }

        uiState.deleteConfirmId?.let { sourceId ->
            val author = localComics.find { it.id == sourceId }
            if (author != null) key(sourceId) {
                val uncategorized = localComics.firstOrNull { it.sourceType == "UNCATEGORIZED" }
                    ?: LocalComic(UNREGISTERED_UNCATEGORIZED_ID, RootFolderScanner.UNCATEGORIZED_NAME,
                        "", "", "UNCATEGORIZED", 0)
                val targets = listOf(uncategorized) + localComics.filter { it.id != sourceId && it.sourceType == "COLLECTION" }
                MoveComicsPanel(
                    state = MovePanelState(total = uiState.deleteComicNames.size, names = uiState.deleteComicNames),
                    sourceName = author.name,
                    collections = targets,
                    initialDestinationId = uncategorized.id,
                    deleteSourceAfterMove = true,
                    onMove = { destination -> viewModel.confirmDelete(destination.takeUnless { it == uncategorized.id }) },
                    onDismiss = viewModel::cancelDelete
                )
            }
        }

    }
}

/**
 * 首次使用引导页面
 */
@Composable
fun SetupRootFolderContent(
    isScanning: Boolean,
    scanProgress: String,
    onSelectFolder: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            Icons.Filled.Folder,
            contentDescription = null,
            modifier = Modifier.size(80.dp),
            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
        )
        Spacer(Modifier.height(24.dp))
        Text(
            text = "欢迎使用本地漫画管理",
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = "请选择一个文件夹作为漫画库的根目录。\n所有漫画将在此文件夹内统一管理。",
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(32.dp))

        if (isScanning) {
            CircularProgressIndicator()
            Spacer(Modifier.height(12.dp))
            Text(scanProgress, style = MaterialTheme.typography.bodyMedium)
        } else {
            Button(
                onClick = onSelectFolder,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Filled.FolderOpen, contentDescription = null)
                Spacer(Modifier.size(ButtonDefaults.IconSpacing))
                Text("选择根文件夹")
            }
        }
    }
}
