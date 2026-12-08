package com.example.comiclibrary.ui.localcomics

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.Alignment
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

internal data class AuthorImportState(
    val items: List<AuthorImportItem> = emptyList(),
    val isReading: Boolean = false,
    val isMoving: Boolean = false,
    val isStopping: Boolean = false,
    val hasStarted: Boolean = false,
    val succeeded: Int = 0,
    val remaining: List<String> = emptyList(),
    val failures: List<String> = emptyList(),
    val current: String? = null,
    val error: String? = null
)

@Composable
internal fun AuthorImportDialog(
    state: AuthorImportState,
    onMove: () -> Unit,
    onStop: () -> Unit,
    onDismiss: () -> Unit,
    onChooseAssignment: (String, Boolean) -> Unit,
    isZipImport: Boolean = false
) {
    val busy = state.isReading || state.isMoving
    val canMove = !busy && state.remaining.isNotEmpty() && state.error == null
    val selectedSources = remember(state.remaining) { state.remaining.toSet() }
    val reviewItems = remember(state.items, isZipImport) {
        if (isZipImport) state.items else state.items.filter { it.duplicate != null || it.manualCollection != null }
            .sortedBy { it.duplicate == null }
    }
    val deletions = state.items.count { it.duplicate != null && it.source in selectedSources }
    val completedAction = if (isZipImport) "已导入" else "已处理"
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(if (isZipImport) "导入 ZIP" else "导入作者清单") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    state.isReading -> Text(if (isZipImport) "正在检查 ZIP 文件夹…" else "正在读取清单…")
                    state.error != null -> Text(state.error)
                    state.hasStarted -> {
                        val summary = if (state.isMoving) "$completedAction ${state.succeeded} 本"
                            else "$completedAction ${state.succeeded} 本，剩余 ${state.remaining.size} 本"
                        Text(summary)
                        state.current?.let { Text(it) }
                    }
                    else -> Text("${if (isZipImport) "将解压" else "将移动"} ${state.remaining.size - deletions} 本，跳过 ${state.items.size - state.remaining.size} 项")
                }
                if (deletions > 0 && !busy) {
                    Text("将删除你选中的 $deletions 个未收录副本。")
                }
                if (!isZipImport && !state.hasStarted && !state.isReading && state.error == null) {
                    Text("只匹配「未收录至合集」里的漫画")
                }
                if (busy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                if (!state.hasStarted && reviewItems.isNotEmpty()) {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 280.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(reviewItems) { item ->
                            val manual = item.manualCollection
                            val source = item.source
                            val duplicate = item.duplicate
                            if (duplicate != null && source != null) {
                                Column {
                                    Text("${item.id} · 同编号漫画")
                                    Text("作者「${item.author}」 · ${duplicate.retained.fileName}")
                                    Text("未收录 · ${duplicate.sourceName}")
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Checkbox(source in selectedSources, onCheckedChange = { onChooseAssignment(source, it) })
                                        Text("删除未收录的副本")
                                    }
                                }
                            } else if (manual != null && source != null) {
                                val useTable = source in selectedSources
                                Column {
                                    Text("${item.id} · 当前「$manual」／对应表「${item.author}」")
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Checkbox(useTable, onCheckedChange = { onChooseAssignment(source, it) })
                                        Text(if (useTable) "使用对应表的作者" else "保留手动迁移")
                                    }
                                }
                            } else Text("${item.id.ifBlank { "无编号" }} · ${item.issue ?: "${if (isZipImport) "解压到" else "移入"}「${item.author}」"}")
                        }
                    }
                }
                if (isZipImport && !state.hasStarted && !state.isReading) Text("使用最近导入的作者清单，原 ZIP 保留。")
                if (state.failures.isNotEmpty()) {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 200.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(state.failures) { failure -> Text(failure) }
                    }
                }
            }
        },
        confirmButton = {
            when {
                canMove -> Button(onClick = onMove) {
                    Text(when {
                        state.hasStarted -> "重试剩余"
                        isZipImport -> "确认解压"
                        deletions > 0 -> "确认删除副本"
                        else -> "确认移动"
                    })
                }
                !busy -> TextButton(onClick = onDismiss) { Text("关闭") }
            }
        },
        dismissButton = {
            if (state.isMoving) {
                TextButton(onClick = onStop, enabled = !state.isStopping) {
                    Text(if (state.isStopping) "正在停止…" else if (isZipImport) "停止后续解压" else "停止后续处理")
                }
            } else if (canMove) {
                TextButton(onClick = onDismiss) { Text(if (state.hasStarted) "关闭" else "取消") }
            }
        }
    )
}
