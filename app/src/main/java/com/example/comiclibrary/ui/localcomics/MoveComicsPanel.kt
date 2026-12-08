package com.example.comiclibrary.ui.localcomics

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.comiclibrary.domain.model.LocalComic
import com.example.comiclibrary.util.NaturalSort

@Composable
fun MoveComicsPanel(
    state: MovePanelState, sourceName: String, collections: List<LocalComic>,
    onMove: (Long) -> Unit, onCreate: ((String) -> Unit)? = null, onRetry: (() -> Unit)? = null,
    onStop: (() -> Unit)? = null, onDismiss: () -> Unit,
    initialDestinationId: Long? = null, deleteSourceAfterMove: Boolean = false
) {
    var query by rememberSaveable { mutableStateOf("") }
    var selected by rememberSaveable(initialDestinationId) { mutableStateOf(initialDestinationId) }

    val matches = remember(collections, query) {
        collections.filter { it.name.contains(query.trim(), ignoreCase = true) }
            .sortedWith(compareBy(NaturalSort.comparator()) { it.name })
    }
    val destination = collections.find { it.id == selected }
    val duplicate = collections.any { it.name.equals(query.trim(), ignoreCase = true) }
    val validName = validCollectionName(query.trim()) && !duplicate && !query.trim().equals(sourceName, ignoreCase = true)
    Dialog(onDismissRequest = { if (!state.busy) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false,
            dismissOnBackPress = !state.busy)) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(16.dp).imePadding(), contentAlignment = Alignment.Center) {
            Surface(Modifier.widthIn(max = 560.dp).fillMaxWidth().heightIn(max = maxHeight),
                shape = RoundedCornerShape(28.dp), tonalElevation = 6.dp) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                            Icon(Icons.Default.Folder, null, Modifier.padding(12.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
                        }
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text(if (deleteSourceAfterMove) "迁移并删除合集" else "移动漫画", style = MaterialTheme.typography.titleLarge)
                            Text("${state.total} 本 · 来自「$sourceName」", style = MaterialTheme.typography.bodySmall,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        IconButton(onClick = onDismiss, enabled = !state.busy) { Icon(Icons.Default.Close, "关闭移动面板") }
                    }
                    if (state.busy || state.completed) {
                        Text(if (state.busy) "正在移入「${state.destination}」" else "已移动 ${state.succeeded}/${state.total} 本",
                            style = MaterialTheme.typography.titleMedium)
                        LinearProgressIndicator(progress = { state.processed.toFloat() / state.total.coerceAtLeast(1) }, Modifier.fillMaxWidth())
                        if (state.busy) {
                            Text(state.current.ifEmpty { "准备目标合集…" }, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text("${state.processed}/${state.total} 已处理 · 请等待当前漫画完成", style = MaterialTheme.typography.bodySmall)
                        }
                        LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(max = 260.dp)) {
                            items(state.failures) { Text(it, Modifier.padding(vertical = 6.dp), color = MaterialTheme.colorScheme.error) }
                        }
                    } else {
                        Text(state.names.take(3).joinToString("、") + if (state.total > 3) " 等 ${state.total} 本" else "",
                            maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                            OutlinedTextField(value = query, onValueChange = { query = it; selected = null }, singleLine = true,
                                modifier = Modifier.fillMaxWidth(), label = { Text(if (deleteSourceAfterMove) "搜索作者" else "搜索合集") },
                                leadingIcon = { Icon(Icons.Default.Search, null) }, trailingIcon = {
                                    if (query.isNotEmpty()) IconButton(onClick = { query = ""; selected = null }) { Icon(Icons.Default.Close, "清除搜索") }
                                })
                            LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(max = 320.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (matches.isEmpty()) item {
                                    Text(if (collections.isEmpty()) "暂无其他合集" else "没有匹配的合集", Modifier.padding(16.dp))
                                    if (onCreate != null && query.isNotBlank()) {
                                        Button(onClick = { onCreate(query.trim()) }, enabled = validName, modifier = Modifier.fillMaxWidth()) {
                                            Icon(Icons.Default.CreateNewFolder, null, Modifier.size(18.dp))
                                            Text("新建「${query.trim()}」并移动", Modifier.padding(start = 8.dp))
                                        }
                                        if (!validName) Text("名称重复或包含非法字符，请修改搜索内容", color = MaterialTheme.colorScheme.error)
                                    } else if (onCreate != null) {
                                        Text("输入合集名称，搜索无结果时可直接新建", Modifier.padding(horizontal = 16.dp))
                                    }
                                }
                                items(matches, key = { it.id }) { collection ->
                                    val picked = selected == collection.id
                                    Surface(shape = RoundedCornerShape(14.dp),
                                        color = if (picked) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                                        modifier = Modifier.fillMaxWidth().selectable(picked, role = Role.RadioButton,
                                            onClick = { selected = collection.id })) {
                                        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Icon(Icons.Default.Folder, null)
                                            Text(collection.name, Modifier.weight(1f).padding(horizontal = 12.dp), maxLines = 2,
                                                overflow = TextOverflow.Ellipsis)
                                            if (picked) Icon(Icons.Default.CheckCircle, "已选择")
                                        }
                                    }
                                }
                            }
                            Text(destination?.let { "目标：${it.name}" } ?: "请选择目标合集", style = MaterialTheme.typography.bodySmall)
                        Text(if (deleteSourceAfterMove) "全部漫画迁移成功后删除原合集文件夹。"
                            else "同名漫画自动追加编号，标签随漫画一起移动。", style = MaterialTheme.typography.bodySmall)
                    }
                    state.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        when {
                            state.busy -> if (onStop != null) {
                                OutlinedButton(onClick = onStop, enabled = !state.stopping, modifier = Modifier.fillMaxWidth()) {
                                    Text(if (state.stopping) "等待当前漫画完成…" else "停止后续移动")
                                }
                            }
                            state.completed -> {
                                OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f)) { Text("完成") }
                                if (state.remaining > 0 && onRetry != null) Button(onClick = onRetry, modifier = Modifier.weight(1f)) { Text("重试剩余 ${state.remaining} 本") }
                            }
                            else -> Button(onClick = { selected?.let(onMove) },
                                enabled = destination != null, modifier = Modifier.fillMaxWidth()) {
                                Text(if (deleteSourceAfterMove) "迁移 ${state.total} 本并删除合集" else "移动 ${state.total} 本")
                            }
                        }
                    }
                }
            }
        }
    }
}
