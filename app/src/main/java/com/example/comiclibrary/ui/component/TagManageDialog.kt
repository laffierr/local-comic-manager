package com.example.comiclibrary.ui.component

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.comiclibrary.data.local.entity.TagEntity

@Composable
fun TagManageDialog(
    tags: List<TagEntity>, operation: TagOperationState,
    onCreateTag: (String) -> Unit, onRenameTag: (Long, String) -> Unit,
    onDeleteTag: (Long) -> Unit, onDismiss: () -> Unit
) {
    var newTagName by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<TagEntity?>(null) }
    var renameName by remember { mutableStateOf("") }
    var deleting by remember { mutableStateOf<TagEntity?>(null) }
    var pending by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(operation.completedVersion) {
        if (pending != operation.completedAction) return@LaunchedEffect
        when (pending) {
            "create" -> newTagName = ""
            "rename" -> editing = null
            "delete" -> deleting = null
        }
        pending = null
    }
    AlertDialog(
        onDismissRequest = { if (!operation.isBusy) onDismiss() },
        title = { Text("管理标签") },
        text = {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(newTagName, { newTagName = it }, label = { Text("新标签名") },
                        singleLine = true, enabled = !operation.isBusy, modifier = Modifier.weight(1f))
                    TextButton(onClick = { pending = "create"; onCreateTag(newTagName.trim()) },
                        enabled = newTagName.isNotBlank() && !operation.isBusy) { Text("创建") }
                }
                TagOperationFeedback(operation)
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                if (tags.isEmpty()) Text("暂无标签")
                LazyColumn(Modifier.heightIn(max = 240.dp)) {
                    items(tags, key = { it.id }) { tag ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(tag.name, modifier = Modifier.weight(1f))
                            IconButton(onClick = { editing = tag; renameName = tag.name }, enabled = !operation.isBusy) {
                                Icon(Icons.Outlined.Edit, contentDescription = "重命名 ${tag.name}")
                            }
                            IconButton(onClick = { deleting = tag }, enabled = !operation.isBusy) {
                                Icon(Icons.Filled.Delete, contentDescription = "删除 ${tag.name}", tint = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss, enabled = !operation.isBusy) { Text("完成") } }
    )
    editing?.let { tag ->
        AlertDialog(
            onDismissRequest = { if (!operation.isBusy) editing = null },
            title = { Text("重命名标签") },
            text = { Column {
                OutlinedTextField(renameName, { renameName = it }, label = { Text("标签名称") }, singleLine = true, enabled = !operation.isBusy)
                TagOperationFeedback(operation)
            } },
            confirmButton = { TextButton(onClick = { pending = "rename"; onRenameTag(tag.id, renameName.trim()) },
                enabled = renameName.isNotBlank() && !operation.isBusy) { Text("保存") } },
            dismissButton = { TextButton(onClick = { editing = null }, enabled = !operation.isBusy) { Text("取消") } }
        )
    }
    deleting?.let { tag ->
        AlertDialog(
            onDismissRequest = { if (!operation.isBusy) deleting = null },
            title = { Text("删除标签") },
            text = { Column { Text("删除「${tag.name}」及所有关联？漫画文件会保留。"); TagOperationFeedback(operation) } },
            confirmButton = { TextButton(onClick = { pending = "delete"; onDeleteTag(tag.id) }, enabled = !operation.isBusy) { Text("删除") } },
            dismissButton = { TextButton(onClick = { deleting = null }, enabled = !operation.isBusy) { Text("取消") } }
        )
    }
}

@Composable
fun TagOperationFeedback(operation: TagOperationState) {
    if (operation.isBusy) {
        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            Text("正在保存…", Modifier.padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
        }
    } else if (operation.error != null) {
        Text(operation.error, Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    } else if (operation.successMessage != null) {
        Text(operation.successMessage, Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
    }
}
