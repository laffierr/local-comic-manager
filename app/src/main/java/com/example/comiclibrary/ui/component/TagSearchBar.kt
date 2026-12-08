package com.example.comiclibrary.ui.component

import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Sell
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.comiclibrary.data.local.entity.TagEntity
import com.example.comiclibrary.ui.tags.TagNameSearch

/**
 * 标签搜索下拉框。点击输入框弹出标签列表，选择标签后触发过滤。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TagSearchBar(
    allTags: List<TagEntity>,
    tagComicCounts: Map<Long, Int>,
    selectedTagIds: Set<Long>,
    onTagToggled: (Long) -> Unit,
    onClearSelection: () -> Unit,
    onManageTags: () -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val index = remember(allTags) { TagNameSearch(allTags) }
    val matches = remember(index, query) { index.filter(query) }
    val selectedTags = allTags.filter { it.id in selectedTagIds }
    val placeholder = if (selectedTags.isEmpty()) "按标签筛选…"
    else selectedTags.joinToString(", ") { it.name }

    Box(modifier = modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = "",
            onValueChange = { },
            readOnly = true,
            placeholder = { Text(placeholder, maxLines = 1) },
            leadingIcon = {
                Icon(
                    Icons.Outlined.Sell,
                    contentDescription = null,
                    tint = if (selectedTagIds.isNotEmpty())
                        MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            trailingIcon = {
                if (selectedTagIds.isNotEmpty()) {
                    IconButton(onClick = onClearSelection) {
                        Icon(Icons.Filled.Close, contentDescription = "清除筛选")
                    }
                }
            },
            modifier = Modifier.fillMaxWidth(),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = if (selectedTagIds.isNotEmpty())
                    MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.outline
            )
        )
        // TextField 会消费点击，用覆盖层作为菜单入口，保留右侧清除按钮。
        Box(Modifier.matchParentSize()
            .padding(end = if (selectedTagIds.isNotEmpty()) 48.dp else 0.dp)
            .clickable { expanded = true })

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.fillMaxWidth(0.92f).heightIn(max = 400.dp)
        ) {
            if (allTags.isNotEmpty()) {
                OutlinedTextField(
                    value = query, onValueChange = { query = it }, singleLine = true,
                    label = { Text("搜索标签") },
                    trailingIcon = {
                        if (query.isNotEmpty()) IconButton(onClick = { query = "" }) {
                            Icon(Icons.Filled.Close, "清除搜索")
                        }
                    },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
                )
            }
            if (allTags.isEmpty()) {
                DropdownMenuItem(
                    text = { Text("暂无标签，点击管理创建") },
                    onClick = {
                        expanded = false
                        onManageTags()
                    }
                )
            } else if (matches.isEmpty()) {
                Text("没有匹配的标签", Modifier.padding(16.dp))
            } else {
                Column(modifier = Modifier.heightIn(max = 240.dp).verticalScroll(rememberScrollState())) {
                    matches.forEach { tag ->
                        val count = tagComicCounts[tag.id] ?: 0
                        val isSelected = tag.id in selectedTagIds
                        DropdownMenuItem(
                            text = {
                                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                    Text(
                                        tag.name,
                                        modifier = Modifier.weight(1f),
                                        color = if (isSelected) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurface
                                    )
                                    if (count > 0) {
                                        Text(
                                            "($count)",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            },
                            onClick = { onTagToggled(tag.id) },
                            leadingIcon = if (isSelected) {
                                { Icon(Icons.Filled.Close, contentDescription = null, modifier = Modifier.size(18.dp)) }
                            } else null
                        )
                    }
                }
            }
            HorizontalDivider()
            DropdownMenuItem(
                text = { Text("管理标签…", color = MaterialTheme.colorScheme.primary) },
                onClick = {
                    expanded = false
                    onManageTags()
                }
            )
        }
    }
}
