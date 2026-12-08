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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CreateNewFolder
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
import com.example.comiclibrary.ui.component.ConfirmDeleteDialog
import com.example.comiclibrary.ui.component.EmptyStateView
import com.example.comiclibrary.ui.component.TagManageDialog
import com.example.comiclibrary.ui.component.TagSearchBar

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LocalComicsScreen(
    onClick: (Long) -> Unit,
    onNavigateToTags: () -> Unit = {},
    onThemeSettings: () -> Unit = {},
    viewModel: LocalComicsViewModel = hiltViewModel()
) {
    val localComics by viewModel.localComics.collectAsStateWithLifecycle()
    val filteredGroupedComics by viewModel.filteredGroupedComics.collectAsStateWithLifecycle()
    val groupedComics = filteredGroupedComics
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val authorImport by viewModel.authorImport.collectAsStateWithLifecycle()
    val isZipImport by viewModel.isZipImport.collectAsStateWithLifecycle()
    val rootFolderName by viewModel.rootFolderName.collectAsStateWithLifecycle()
    val allTags by viewModel.allTags.collectAsStateWithLifecycle()
    val tagOperation by viewModel.tagOperation.collectAsStateWithLifecycle()
    val selectedTagIds by viewModel.selectedTagIds.collectAsStateWithLifecycle()
    val tagComicCounts by viewModel.tagComicCounts.collectAsStateWithLifecycle()
    var scrollToLetter by remember { mutableStateOf<String?>(null) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val authorFilePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.previewAuthorImport(uri)
    }
    val zipFolderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) viewModel.previewZipImport(uri)
    }
    val zipFilePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.onAddZip(uri)
    }

    authorImport?.let { state ->
        AuthorImportDialog(state, viewModel::executeAuthorImport, viewModel::stopAuthorImport,
            viewModel::dismissAuthorImport, isZipImport)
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

    // 添加单本漫画选择器
    val singleComicPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.onAddSingleComic(uri)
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
                        DropdownMenuItem(
                            text = { Text("添加合集") },
                            onClick = { viewModel.showCreateCollectionDialog() },
                            leadingIcon = { Icon(Icons.Filled.CreateNewFolder, contentDescription = null) }
                        )
                        DropdownMenuItem(
                            text = { Text("添加单本漫画") },
                            onClick = {
                                viewModel.dismissAddMenu()
                                singleComicPicker.launch(null)
                            },
                            leadingIcon = { Icon(Icons.Filled.FolderOpen, contentDescription = null) }
                        )
                        DropdownMenuItem(
                            text = { Text("导入作者清单") },
                            enabled = !uiState.isScanning,
                            onClick = {
                                viewModel.dismissAddMenu()
                                authorFilePicker.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("添加 ZIP（直接阅读）") },
                            enabled = !uiState.isScanning,
                            onClick = {
                                viewModel.dismissAddMenu()
                                zipFilePicker.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream"))
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("ZIP 按作者解压导入") },
                            enabled = !uiState.isScanning,
                            onClick = {
                                viewModel.dismissAddMenu()
                                zipFolderPicker.launch(null)
                            }
                        )
                    }
                }
            }
        ) { innerPadding ->
            Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                // 标签搜索栏
                TagSearchBar(
                    allTags = allTags,
                    tagComicCounts = tagComicCounts,
                    selectedTagIds = selectedTagIds,
                    onTagToggled = { viewModel.toggleTagFilter(it) },
                    onClearSelection = { viewModel.clearTagFilter() },
                    onManageTags = { viewModel.showTagManageDialog() },
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                )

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
                } else if (localComics.isEmpty()) {
                    EmptyStateView(
                        icon = Icons.Filled.Folder,
                        title = "还没有合集",
                        subtitle = "在根文件夹中放入漫画文件夹后点击刷新，或点击 + 添加"
                    )
                } else {
                    val listState = rememberLazyListState()
                    val letters = groupedComics.map { it.letter }

                    // 响应字母索引点击
                    LaunchedEffect(scrollToLetter) {
                        scrollToLetter?.let { letter ->
                            var lazyIndex = 0
                            for (group in groupedComics) {
                                if (group.letter == letter) break
                                lazyIndex += 1 + group.items.size
                            }
                            listState.scrollToItem(lazyIndex)
                            scrollToLetter = null
                        }
                    }

                    Box(modifier = Modifier.weight(1f)) {
                        LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                        groupedComics.forEach { group ->
                            item(key = "header_${group.letter}") {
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
                                        if (item.description.isNotBlank()) {
                                            Text(text = item.description, maxLines = 2)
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

        // Delete confirm
        uiState.deleteConfirmId?.let {
            ConfirmDeleteDialog(
                title = "删除合集",
                message = "确定要删除这个合集吗？\n文件夹本身不会被删除。",
                onConfirm = { viewModel.confirmDelete() },
                onDismiss = { viewModel.cancelDelete() }
            )
        }

        // 创建新合集对话框
        if (uiState.showCreateCollectionDialog) {
            var newCollectionName by remember { mutableStateOf("") }
            AlertDialog(
                onDismissRequest = { viewModel.dismissCreateCollectionDialog() },
                title = { Text("创建新合集") },
                text = {
                    OutlinedTextField(
                        value = newCollectionName,
                        onValueChange = { newCollectionName = it },
                        label = { Text("合集名称") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = { viewModel.createCollection(newCollectionName) },
                        enabled = newCollectionName.isNotBlank()
                    ) { Text("创建") }
                },
                dismissButton = {
                    TextButton(onClick = { viewModel.dismissCreateCollectionDialog() }) { Text("取消") }
                }
            )
        }

        // 添加单本漫画 - 选择目标合集对话框
        if (uiState.showAddToCollectionDialog) {
            val targets = localComics.filter { it.sourceType != "UNCATEGORIZED" }
            var selectedId by remember { mutableStateOf<Long?>(null) }
            var showCreateNew by remember { mutableStateOf(false) }
            var newName by remember { mutableStateOf("") }

            if (showCreateNew) {
                AlertDialog(
                    onDismissRequest = { showCreateNew = false },
                    title = { Text("新建合集并添加") },
                    text = {
                        OutlinedTextField(
                            value = newName,
                            onValueChange = { newName = it },
                            label = { Text("合集名称") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                if (newName.isNotBlank()) {
                                    viewModel.createCollection(newName)
                                    viewModel.dismissAddToCollectionDialog()
                                    showCreateNew = false
                                }
                            },
                            enabled = newName.isNotBlank()
                        ) { Text("创建") }
                    },
                    dismissButton = {
                        TextButton(onClick = { showCreateNew = false }) { Text("返回") }
                    }
                )
            } else {
                AlertDialog(
                    onDismissRequest = { viewModel.dismissAddToCollectionDialog() },
                    title = { Text("选择目标合集") },
                    text = {
                        if (targets.isEmpty()) {
                            Text("没有可用的合集，请先创建合集再添加漫画")
                        } else {
                            LazyColumn(modifier = Modifier.fillMaxWidth().height(300.dp)) {
                                item(key = "create_new") {
                                    TextButton(onClick = { showCreateNew = true }) {
                                        Icon(Icons.Filled.CreateNewFolder, contentDescription = null, modifier = Modifier.size(20.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text("新建合集并添加", color = MaterialTheme.colorScheme.primary)
                                    }
                                }
                                items(targets, key = { it.id }) { collection ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth()
                                            .clickable { selectedId = collection.id },
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        RadioButton(
                                            selected = selectedId == collection.id,
                                            onClick = { selectedId = collection.id }
                                        )
                                        Text(collection.name, modifier = Modifier.padding(start = 8.dp))
                                    }
                                }
                            }
                        }
                    },
                    confirmButton = {
                        TextButton(
                            onClick = { selectedId?.let { viewModel.addComicToCollection(it) } },
                            enabled = selectedId != null
                        ) { Text("添加") }
                    },
                    dismissButton = {
                        TextButton(onClick = { viewModel.dismissAddToCollectionDialog() }) { Text("取消") }
                    }
                )
            }
        }

        // 标签管理对话框
        if (uiState.showTagManageDialog) {
            TagManageDialog(
                tags = allTags,
                operation = tagOperation,
                onRenameTag = viewModel::renameTag,
                onCreateTag = { viewModel.createTag(it) },
                onDeleteTag = { viewModel.deleteTag(it) },
                onDismiss = { viewModel.dismissTagManageDialog() }
            )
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
