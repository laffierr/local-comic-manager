package com.example.comiclibrary.ui.tags

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Sell
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.comiclibrary.ui.component.TagOperationFeedback

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LocalComicTagsScreen(onBack: () -> Unit, viewModel: LocalComicTagsViewModel = hiltViewModel()) {
    val content by viewModel.content.collectAsStateWithLifecycle()
    val operation by viewModel.operation.collectAsStateWithLifecycle()
    var search by rememberSaveable { mutableStateOf("") }
    var creating by rememberSaveable { mutableStateOf(false) }
    var newTag by rememberSaveable { mutableStateOf("") }
    var editingId by rememberSaveable { mutableStateOf<Long?>(null) }
    var editedName by rememberSaveable { mutableStateOf("") }
    var deletingId by rememberSaveable { mutableStateOf<Long?>(null) }
    val isLibrary = viewModel.isLibrary
    val index = remember(content.tags) { TagNameSearch(content.tags) }
    val matches = remember(index, search) { index.filter(search) }
    BackHandler(enabled = operation.isBusy) {}
    LaunchedEffect(operation.completedVersion) {
        when (operation.completedAction) {
            "create" -> { newTag = ""; creating = false }
            "rename" -> editingId = null
            "delete" -> deletingId = null
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (isLibrary) "标签管理" else "漫画标签") },
                navigationIcon = {
                    IconButton(onClick = onBack, enabled = !operation.isBusy) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, if (isLibrary) "返回书库" else "返回漫画")
                    }
                }
            )
        },
        bottomBar = {
            if (!isLibrary) Surface(tonalElevation = 2.dp) {
                Row(
                    Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.End
                ) {
                    Button(onClick = onBack, enabled = !operation.isBusy) { Text("完成") }
                }
            }
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).imePadding().padding(horizontal = 16.dp)) {
            val title = content.comicName
            if (content.loading || content.error != null || (!isLibrary && title == null)) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    if (content.loading) CircularProgressIndicator()
                    else Text(content.error ?: "漫画已移动或删除")
                }
            } else {
                if (title != null) Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.secondaryContainer
                ) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Sell, null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text("已添加 ${content.assigned.size} 个标签", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                OutlinedTextField(
                    value = search, onValueChange = { search = it }, singleLine = true,
                    label = { Text("搜索标签") }, leadingIcon = { Icon(Icons.Default.Search, null) },
                    trailingIcon = {
                        if (search.isNotEmpty()) IconButton(onClick = { search = "" }) {
                            Icon(Icons.Default.Close, "清除搜索")
                        }
                    },
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp)
                )
                Row(
                    Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(if (search.isBlank()) "全部标签 · 按使用次数" else "找到 ${matches.size} 个标签",
                        modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                    TextButton(onClick = { newTag = search.trim(); creating = true }, enabled = !operation.isBusy) {
                        Icon(Icons.Default.Add, null, Modifier.size(18.dp))
                        Text("新建标签")
                    }
                }
                if (!creating && deletingId == null && (operation.isBusy || operation.error != null)) TagOperationFeedback(operation)
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    contentPadding = PaddingValues(bottom = 12.dp)
                ) {
                    if (matches.isEmpty()) item {
                        Text(if (search.isBlank()) "暂无标签" else "没有匹配的标签", Modifier.padding(vertical = 20.dp))
                    }
                    items(matches, key = { it.id }) { tag ->
                        val checked = tag.id in content.assigned
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.medium,
                            color = if (checked) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer
                        ) {
                            Row(
                                Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (editingId == tag.id) {
                                    OutlinedTextField(
                                        editedName, { editedName = it }, singleLine = true,
                                        label = { Text("标签名") }, modifier = Modifier.weight(1f),
                                        enabled = !operation.isBusy
                                    )
                                    IconButton(onClick = { viewModel.rename(tag.id, editedName) },
                                        enabled = !operation.isBusy && editedName.isNotBlank() && editedName.trim() != tag.name) {
                                        Icon(Icons.Default.Check, "保存标签名")
                                    }
                                    IconButton(onClick = { editingId = null }, enabled = !operation.isBusy) {
                                        Icon(Icons.Default.Close, "取消编辑")
                                    }
                                } else {
                                    val labelModifier = if (isLibrary) Modifier else Modifier.toggleable(
                                        value = checked, enabled = !operation.isBusy, role = Role.Checkbox,
                                        onValueChange = { viewModel.toggle(tag.id) }
                                    )
                                    Row(Modifier.weight(1f).then(labelModifier).heightIn(min = 48.dp),
                                        verticalAlignment = Alignment.CenterVertically) {
                                        if (!isLibrary) Checkbox(checked = checked, onCheckedChange = null, enabled = !operation.isBusy)
                                        Column(Modifier.padding(start = if (isLibrary) 0.dp else 8.dp, end = 4.dp)) {
                                            Text(tag.name)
                                            Text("${content.counts[tag.id] ?: 0} 本漫画", style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                    IconButton(onClick = { editedName = tag.name; editingId = tag.id }, enabled = !operation.isBusy) {
                                        Icon(Icons.Outlined.Edit, "重命名 ${tag.name}")
                                    }
                                    IconButton(onClick = { deletingId = tag.id }, enabled = !operation.isBusy) {
                                        Icon(Icons.Outlined.Delete, "删除 ${tag.name}", tint = MaterialTheme.colorScheme.error)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (creating) {
        AlertDialog(
            onDismissRequest = { if (!operation.isBusy) creating = false },
            title = { Text(if (isLibrary) "新建标签" else "新建并添加标签") },
            text = {
                Column {
                    OutlinedTextField(newTag, { newTag = it }, label = { Text("标签名") },
                        singleLine = true, enabled = !operation.isBusy, modifier = Modifier.fillMaxWidth())
                    TagOperationFeedback(operation)
                }
            },
            confirmButton = {
                Button(onClick = { viewModel.create(newTag) }, enabled = newTag.isNotBlank() && !operation.isBusy) {
                    Text(if (isLibrary) "创建" else "创建并添加")
                }
            },
            dismissButton = { TextButton(onClick = { creating = false }, enabled = !operation.isBusy) { Text("取消") } }
        )
    }
    content.tags.firstOrNull { it.id == deletingId }?.let { tag ->
        AlertDialog(
            onDismissRequest = { if (!operation.isBusy) deletingId = null },
            title = { Text("删除标签") },
            text = {
                Column {
                    Text("删除「${tag.name}」后，它会从所有漫画上移除。漫画文件会保留。")
                    TagOperationFeedback(operation)
                }
            },
            confirmButton = {
                TextButton(onClick = { viewModel.delete(tag.id) }, enabled = !operation.isBusy) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { deletingId = null }, enabled = !operation.isBusy) { Text("取消") } }
        )
    }
}
