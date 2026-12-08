package com.example.comiclibrary.ui.localcomics

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import com.example.comiclibrary.ui.component.BatchTagDialog
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.filled.FolderOff
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.ViewModule
import androidx.compose.material.icons.outlined.Sell
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.comiclibrary.domain.model.Comic
import com.example.comiclibrary.ui.component.ComicCoverCard
import com.example.comiclibrary.ui.component.ConfirmDeleteDialog
import com.example.comiclibrary.ui.component.EmptyStateView

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LocalComicDetailScreen(
    onBack: () -> Unit,
    onSubfolderClick: (folderUri: String, title: String) -> Unit,
    onEditTags: (String) -> Unit,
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
    val tagsByUsage by viewModel.tagsByUsage.collectAsStateWithLifecycle()
    val allTags by viewModel.allTags.collectAsStateWithLifecycle()
    val tagOperation by viewModel.tagOperation.collectAsStateWithLifecycle()
    val showBatchTagDialog by viewModel.showBatchTagDialog.collectAsStateWithLifecycle()
    val tagNames = remember(allTags) { allTags.associate { it.id to it.name } }
    val subfolderTagMap by viewModel.subfolderTagMap.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var order by rememberSaveable { mutableStateOf(ComicOrder.Rating) }
    var ratingUri by rememberSaveable { mutableStateOf<String?>(null) }
    val sortedComics = remember(subfolders, order) {
        subfolders.sortedWith(comicComparator(order, { it.rating }, { it.pageCount }, { it.name }))
    }
    subfolders.firstOrNull { it.uri.toString() == ratingUri }?.let { comic ->
        ComicRatingDialog(comic.name, comic.rating, onChoose = {
            viewModel.rateComic(comic.uri.toString(), it)
            ratingUri = null
        }, onDismiss = { ratingUri = null })
    }

    BackHandler(enabled = tagEditMode || selectionMode) {
        if (tagEditMode) viewModel.exitTagEditMode() else viewModel.exitSelectionMode()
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
                        ComicOrderControl(order, onOrderChange = { order = it })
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
                items(sortedComics, key = { it.uri.toString() }, contentType = { "comic" }) { subfolder ->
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
                                    tagEditMode -> onEditTags(uriStr)
                                    selectionMode -> viewModel.onToggleSelection(uriStr)
                                    else -> onSubfolderClick(uriStr, subfolder.name)
                                }
                            },
                            onLongClick = {
                                if (!selectionMode && !tagEditMode) viewModel.onLongPress(uriStr)
                            },
                            modifier = Modifier.fillMaxWidth(),
                            selectionMode = selectionMode, isSelected = uriStr in selectedUris,
                            tags = names,
                            rating = subfolder.rating,
                            onEditTags = if (selectionMode) null else ({ onEditTags(uriStr) }),
                            onRatingClick = if (selectionMode || tagEditMode) null else ({ ratingUri = uriStr })
                        )
                        if (!selectionMode) {
                            DropdownMenu(expanded = contextMenuUri == uriStr, onDismissRequest = viewModel::dismissContextMenu) {
                                DropdownMenuItem(text = { Text("编辑标签") }, onClick = {
                                    viewModel.dismissContextMenu()
                                    onEditTags(uriStr)
                                }, leadingIcon = { Icon(Icons.Outlined.Sell, null) })
                                DropdownMenuItem(text = { Text("评分") }, onClick = {
                                    viewModel.dismissContextMenu()
                                    ratingUri = uriStr
                                })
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
            comicCount = selectedUris.size, tags = tagsByUsage, operation = tagOperation,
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
}
