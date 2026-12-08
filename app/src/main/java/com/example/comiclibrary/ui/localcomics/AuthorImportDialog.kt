package com.example.comiclibrary.ui.localcomics

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
    isZipImport: Boolean = false
) {
    val busy = state.isReading || state.isMoving
    val canMove = !busy && state.remaining.isNotEmpty() && state.error == null
    val completedAction = if (isZipImport) "已导入" else "已移动"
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
                    else -> Text("${if (isZipImport) "将解压" else "将移动"} ${state.remaining.size} 本，跳过 ${state.items.size - state.remaining.size} 项")
                }
                if (busy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                if (!state.hasStarted && state.items.isNotEmpty()) {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 280.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(state.items) { item ->
                            Text("${item.id.ifBlank { "无编号" }} · ${item.issue ?: "${if (isZipImport) "解压到" else "移入"}「${item.author}」"}")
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
                    Text(if (state.hasStarted) "重试剩余" else if (isZipImport) "确认解压" else "确认移动")
                }
                !busy -> TextButton(onClick = onDismiss) { Text("关闭") }
            }
        },
        dismissButton = {
            if (state.isMoving) {
                TextButton(onClick = onStop, enabled = !state.isStopping) {
                    Text(if (state.isStopping) "正在停止…" else if (isZipImport) "停止后续解压" else "停止后续移动")
                }
            } else if (canMove) {
                TextButton(onClick = onDismiss) { Text(if (state.hasStarted) "关闭" else "取消") }
            }
        }
    )
}
