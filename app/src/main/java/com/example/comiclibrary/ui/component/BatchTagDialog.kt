package com.example.comiclibrary.ui.component

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.comiclibrary.data.local.entity.TagEntity
import com.example.comiclibrary.ui.tags.TagNameSearch

@Composable
fun BatchTagDialog(
    comicCount: Int, tags: List<TagEntity>, operation: TagOperationState,
    onApply: (Set<Long>, Boolean) -> Unit, onDismiss: () -> Unit
) {
    var selected by remember { mutableStateOf(emptySet<Long>()) }
    var query by remember { mutableStateOf("") }
    val index = remember(tags) { TagNameSearch(tags) }
    val filtered = remember(index, query) { index.filter(query) }
    val validSelection = selected.intersect(tags.map { it.id }.toSet())
    AlertDialog(
        onDismissRequest = { if (!operation.isBusy) onDismiss() },
        title = { Text("批量标签 · $comicCount 本漫画") },
        text = {
            Column {
                Text("只修改选中的标签，其他标签保留。", style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(query, { query = it }, label = { Text("查找标签") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (tags.isEmpty()) Text("暂无标签，请先在管理标签中创建。", Modifier.padding(top = 8.dp))
                else if (filtered.isEmpty()) Text("没有匹配的标签", Modifier.padding(top = 8.dp))
                LazyColumn(Modifier.heightIn(max = 240.dp)) {
                    items(filtered, key = { it.id }) { tag ->
                        Row(
                            Modifier.fillMaxWidth().clickable(enabled = !operation.isBusy) {
                                selected = if (tag.id in selected) selected - tag.id else selected + tag.id
                            }, verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(checked = tag.id in selected, onCheckedChange = null, enabled = !operation.isBusy)
                            Text(tag.name, Modifier.padding(start = 8.dp))
                        }
                    }
                }
                TagOperationFeedback(operation)
            }
        },
        confirmButton = {
            Row {
                TextButton(onClick = { onApply(validSelection, false) }, enabled = validSelection.isNotEmpty() && !operation.isBusy) { Text("移除") }
                TextButton(onClick = { onApply(validSelection, true) }, enabled = validSelection.isNotEmpty() && !operation.isBusy) { Text("添加") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !operation.isBusy) { Text("取消") } }
    )
}
