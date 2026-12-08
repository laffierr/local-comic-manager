package com.example.comiclibrary.ui.component

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog

/** All tags remain reachable: swipe the strip or tap it to see the full names. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ComicTagStrip(title: String, tags: List<String>) {
    var expanded by remember(title, tags) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            tags.forEach { tag ->
                Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.extraSmall,
                    modifier = Modifier.clickable { expanded = true }) {
                    Text(tag, Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                        color = MaterialTheme.colorScheme.onSecondaryContainer, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        TextButton(onClick = { expanded = true }, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
            modifier = Modifier.fillMaxWidth().heightIn(min = 36.dp)) {
            Text("全部标签 (${tags.size})", style = MaterialTheme.typography.labelSmall)
        }
    }
    if (expanded) Dialog(onDismissRequest = { expanded = false }) {
        Surface(shape = RoundedCornerShape(24.dp), tonalElevation = 6.dp) {
            Column(Modifier.padding(20.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text("全部 ${tags.size} 个标签", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 8.dp))
                FlowRow(Modifier.fillMaxWidth().heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    tags.forEach { tag ->
                        Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
                            Text(tag, Modifier.padding(10.dp), color = MaterialTheme.colorScheme.onSecondaryContainer)
                        }
                    }
                }
                TextButton(onClick = { expanded = false }, modifier = Modifier.fillMaxWidth()) { Text("关闭") }
            }
        }
    }
}
