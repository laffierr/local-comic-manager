package com.example.comiclibrary.ui.localcomics

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import com.example.comiclibrary.ui.component.BatchTagDialog
import com.example.comiclibrary.ui.component.TagOperationState
import com.example.comiclibrary.ui.component.TagOperationFeedback
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.FolderOff
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.ViewModule
import androidx.compose.material.icons.outlined.Sell
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.comiclibrary.data.local.entity.TagEntity
import com.example.comiclibrary.domain.model.Comic
import com.example.comiclibrary.domain.model.LocalComic
import com.example.comiclibrary.ui.component.ComicCoverCard
import com.example.comiclibrary.ui.component.ConfirmDeleteDialog
import com.example.comiclibrary.ui.component.EmptyStateView

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LocalComicDetailScreen(
    onBack: () -> Unit,
    onSubfolderClick: (folderUri: String, title: String) -> Unit,
    viewModel: LocalComicDetailViewModel = hiltViewModel()
) {
    val localComic by viewModel.localComic.collectAsStateWithLifecycle()
    val subfolders by viewModel.subfolders.collectAsStateWithLifecycle()
    val snackbarMessage by viewModel.snackbarMessage.collectAsStateWithLifecycle()
    val contextMenuUri by viewModel.contextMenuUri.collectAsStateWithLifecycle()
    val showMoveDialog by viewModel.showMoveDialog.collectAsStateWithLifecycle()
    val deleteConfirmUri by viewModel.deleteConfirmUri.collectAsStateWithLifecycle()
    val isDeleting by viewModel.isDeleting.collectAsStateWithLifecycle()
    val otherCollections by viewModel.otherCollections.collectAsStateWithLifecycle()
    val gridColumns by viewModel.gridColumns.collectAsStateWithLifecycle()
    val selectionMode by viewModel.selectionMode.collectAsStateWithLifecycle()
    val selectedUris by viewModel.selectedUris.collectAsStateWithLifecycle()
    val moveState by viewModel.moveState.collectAsStateWithLifecycle()
    val tagEditMode by viewModel.tagEditMode.collectAsStateWithLifecycle()
    val tagDialogFor by viewModel.tagDialogFor.collectAsStateWithLifecycle()
    val allTags by viewModel.allTags.collectAsStateWithLifecycle()
    val tagOperation by viewModel.tagOperation.collectAsStateWithLifecycle()
    val showBatchTagDialog by viewModel.showBatchTagDialog.collectAsStateWithLifecycle()
    val tagNames = remember(allTags) { allTags.associate { it.id to it.name } }
    val subfolderTagMap by viewModel.subfolderTagMap.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    val addFolderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.addComicFolder(uri)
        }
    }

    LaunchedEffect(snackbarMessage) {
        snackbarMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.dismissSnackbar()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            if (selectionMode) {
                TopAppBar(
                    title = { Text("已选 ${selectedUris.size} 项") },
                    navigationIcon = {
                        IconButton(onClick = { viewModel.exitSelectionMode() }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "取消选择")
                        }
                    },
                    actions = {
                        IconButton(onClick = viewModel::showBatchTagDialog, enabled = !tagOperation.isBusy) {
                            Icon(Icons.Outlined.Sell, contentDescription = "批量添加或移除标签")
                        }
                        TextButton(onClick = { viewModel.onSelectAll() }) { Text("全选") }
                        TextButton(onClick = { viewModel.showBatchMoveDialog() }) { Text("移动") }
                        TextButton(
                            onClick = { viewModel.showBatchDeleteConfirm() },
                            colors = androidx.compose.material3.ButtonDefaults.textButtonColors(
                                contentColor = androidx.compose.ui.graphics.Color(0xFFE53935)
                            )
                        ) { Text("删除") }
                    }
                )
            } else if (tagEditMode) {
                TopAppBar(
                    title = { Text("编辑标签 — 点击漫画添加") },
                    navigationIcon = {
                        IconButton(onClick = { viewModel.exitTagEditMode() }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "退出标签编辑")
                        }
                    }
                )
            } else {
                TopAppBar(
                    title = { Text(localComic?.name ?: "") },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                        }
                    },
                    actions = {
                        // 标签编辑模式入口
                        IconButton(onClick = { viewModel.enterTagEditMode() }) {
                            Icon(
                                Icons.Outlined.Sell,
                                contentDescription = "编辑标签"
                            )
                        }
                        // 网格列数切换按钮
                        IconButton(onClick = {
                            viewModel.setGridColumns(if (gridColumns >= 5) 2 else gridColumns + 1)
                        }) {
                            Icon(
                                if (gridColumns <= 2) Icons.Filled.ViewModule else Icons.Filled.GridView,
                                contentDescription = "调整列数 ($gridColumns)"
                            )
                        }
                        IconButton(onClick = { addFolderPicker.launch(null) }) {
                            Icon(Icons.Filled.Add, contentDescription = "添加漫画文件夹")
                        }
                    }
                )
            }
        }
    ) { innerPadding ->
        if (subfolders.isEmpty()) {
            EmptyStateView(
                icon = Icons.Filled.FolderOff,
                title = "未发现漫画",
                subtitle = "未发现包含图片的漫画文件夹或 ZIP，可尝试重新扫描",
                modifier = Modifier.padding(innerPadding)
            )
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(gridColumns),
                modifier = Modifier.fillMaxSize().padding(innerPadding),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 88.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(subfolders, key = { it.uri.toString() }, contentType = { "comic" }) { subfolder ->
                    val uriStr = subfolder.uri.toString()
                    val fakeComic = remember(subfolder) {
                        Comic(id = 0, title = subfolder.name, folderUri = uriStr,
                            coverUri = subfolder.coverUri, pageCount = subfolder.pageCount,
                            addedAtMillis = 0, lastReadAtMillis = null, isFavorite = false)
                    }
                    val names = remember(subfolderTagMap[uriStr], tagNames) {
                        subfolderTagMap[uriStr].orEmpty().mapNotNull { tagNames[it] }.sorted()
                    }
                    Box {
                        ComicCoverCard(
                            comic = fakeComic,
                            onClick = {
                                when {
                                    tagEditMode -> viewModel.showTagDialog(uriStr)
                                    selectionMode -> viewModel.onToggleSelection(uriStr)
                                    else -> onSubfolderClick(uriStr, subfolder.name)
                                }
                            },
                            onLongClick = {
                                if (!selectionMode && !tagEditMode) viewModel.onLongPress(uriStr)
                            },
                            modifier = Modifier.fillMaxWidth(),
                            selectionMode = selectionMode, isSelected = uriStr in selectedUris,
                            tags = names
                        )
                        if (!selectionMode) {
                            DropdownMenu(expanded = contextMenuUri == uriStr, onDismissRequest = viewModel::dismissContextMenu) {
                                DropdownMenuItem(text = { Text("移动到其他合集") }, onClick = { viewModel.requestMove(uriStr) },
                                    leadingIcon = { Icon(Icons.AutoMirrored.Filled.DriveFileMove, contentDescription = null) })
                                DropdownMenuItem(text = { Text("删除漫画") }, onClick = { viewModel.requestDeleteComic(uriStr) },
                                    leadingIcon = { Icon(Icons.Filled.FolderOff, contentDescription = null, tint = MaterialTheme.colorScheme.error) })
                                DropdownMenuItem(text = { Text("选择多个") }, onClick = { viewModel.enterBatchMode(uriStr) },
                                    leadingIcon = { Icon(Icons.Filled.ViewModule, contentDescription = null) })
                            }
                        }
                    }
                }
            }
        }
    }
    // 移动到其他合集对话框
    if (showBatchTagDialog) {
        BatchTagDialog(
            comicCount = selectedUris.size, tags = allTags, operation = tagOperation,
            onApply = viewModel::applyBatchTags, onDismiss = viewModel::dismissBatchTagDialog
        )
    }

    // 移动到其他合集对话框
    if (showMoveDialog) {
        MoveComicsPanel(
            state = moveState, sourceName = localComic?.name.orEmpty(),
            collections = otherCollections.filter { it.id != localComic?.id },
            onMove = viewModel::moveComicToCollection, onCreate = viewModel::moveToNewCollection,
            onRetry = viewModel::retryFailedMoves, onStop = viewModel::stopMoveQueue,
            onDismiss = viewModel::dismissMoveDialog
        )
    }
    // 删除确认对话框
    deleteConfirmUri?.let {
        val isBatch = it == "BATCH"
        ConfirmDeleteDialog(
            title = if (isBatch) "批量删除漫画" else "删除漫画",
            message = if (isBatch)
                "确定要删除选中的 ${selectedUris.size} 个漫画吗？\n此操作会删除对应的 ZIP 文件或漫画文件夹及其内容。"
            else
                "确定要删除这个漫画吗？\n此操作会删除对应的 ZIP 文件或漫画文件夹及其内容。",
            onConfirm = { viewModel.confirmDeleteComic() },
            isBusy = isDeleting,
            onDismiss = { viewModel.cancelDeleteComic() }
        )
    }

    // 标签分配对话框（标签编辑模式下点击漫画弹出）
    tagDialogFor?.let { folderUri ->
        val subfolderName = subfolders.find { it.uri.toString() == folderUri }?.name ?: "漫画"
        val assignedIds = subfolderTagMap[folderUri] ?: emptySet()
        TagAssignDialog(
            subfolderName = subfolderName,
            tags = allTags,
            operation = tagOperation,
            assignedIds = assignedIds,
            onToggle = { tagId -> viewModel.toggleSubfolderTag(folderUri, tagId) },
            onCreateTag = { name -> viewModel.createTag(name) },
            onDismiss = { viewModel.dismissTagDialog() }
        )
    }
}

/** 标签分配对话框：标签以圆角小 chip 展示，点击切换选中；+ chip 创建新标签 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun TagAssignDialog(
    subfolderName: String,
    tags: List<TagEntity>,
    operation: TagOperationState,
    assignedIds: Set<Long>,
    onToggle: (Long) -> Unit,
    onCreateTag: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var showCreateInput by remember { mutableStateOf(false) }
    var newTagName by remember { mutableStateOf("") }
    var pendingCreate by remember { mutableStateOf(false) }
    LaunchedEffect(operation.completedVersion) {
        if (pendingCreate && operation.completedAction == "create") {
            newTagName = ""
            showCreateInput = false
            pendingCreate = false
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(subfolderName) },
        text = {
            Column(modifier = Modifier.fillMaxWidth().heightIn(max = 280.dp).verticalScroll(rememberScrollState())) {
                TagOperationFeedback(operation)
                androidx.compose.foundation.layout.FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    // 已有标签 chips
                    tags.forEach { tag ->
                        val isAssigned = tag.id in assignedIds
                        androidx.compose.material3.FilterChip(
                            selected = isAssigned,
                            enabled = !operation.isBusy,
                            onClick = { onToggle(tag.id) },
                            label = {
                                Text(tag.name, style = MaterialTheme.typography.bodySmall)
                            }
                        )
                    }
                    // + 创建新标签
                    if (showCreateInput) {
                        Row(
                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                            modifier = Modifier.heightIn(min = 56.dp)
                        ) {
                            OutlinedTextField(
                                value = newTagName,
                                onValueChange = { newTagName = it },
                                singleLine = true,
                                enabled = !operation.isBusy,
                                modifier = Modifier.width(150.dp).heightIn(min = 56.dp),
                                textStyle = MaterialTheme.typography.bodySmall,
                                placeholder = { Text("新标签", style = MaterialTheme.typography.bodySmall) },
                                colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                                    unfocusedBorderColor = MaterialTheme.colorScheme.outline
                                )
                            )
                            IconButton(
                                onClick = {
                                    val trimmed = newTagName.trim()
                                    if (trimmed.isNotBlank()) {
                                        pendingCreate = true
                                        onCreateTag(trimmed)
                                    }
                                },
                                enabled = newTagName.isNotBlank() && !operation.isBusy,
                                modifier = Modifier.size(40.dp)
                            ) {
                                Icon(
                                    Icons.Filled.Add,
                                    contentDescription = "确认创建",
                                    modifier = Modifier.size(18.dp),
                                    tint = if (newTagName.isNotBlank())
                                        MaterialTheme.colorScheme.primary
                                    else
                                        MaterialTheme.colorScheme.outline
                                )
                            }
                            // 取消按钮
                            IconButton(
                                onClick = {
                                    newTagName = ""
                                    showCreateInput = false
                                    pendingCreate = false
                                },
                                enabled = !operation.isBusy,
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "取消",
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    } else {
                        // + 号 chip（只有图标，无文字避免双+号）
                        androidx.compose.material3.FilterChip(
                            selected = false,
                            enabled = !operation.isBusy,
                            onClick = { showCreateInput = true },
                            label = { Text("+", style = MaterialTheme.typography.bodySmall) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, enabled = !operation.isBusy) { Text("完成") }
        }
    )
}
