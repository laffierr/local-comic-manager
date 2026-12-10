package com.example.comiclibrary.ui.localcomics

import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.comiclibrary.domain.model.LocalComic
import java.text.Normalizer
import java.util.Locale

@Composable
internal fun ComicOrderControl(order: ComicOrder, onOrderChange: (ComicOrder) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = "漫画排序，当前${order.label}")
        }
        DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
            ComicOrder.entries.forEach { candidate ->
                DropdownMenuItem(
                    text = { Text(if (candidate == order) "${candidate.label} ✓" else candidate.label) },
                    onClick = { expanded = false; onOrderChange(candidate) }
                )
            }
        }
    }
}

@Composable
internal fun ComicRatingDialog(title: String, rating: Int?, onChoose: (Int?) -> Unit, onDismiss: () -> Unit) {
    var choice by rememberSaveable(title, rating) { mutableStateOf(rating) }
    AlertDialog(
        onDismissRequest = {
            if (choice != null && choice != rating) onChoose(choice) else onDismiss()
        },
        icon = { Icon(Icons.Default.Star, null, tint = MaterialTheme.colorScheme.primary) },
        title = { Text("漫画评分") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleSmall)
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.secondaryContainer
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(choice?.let { "$it / 10" } ?: "未评分", style = MaterialTheme.typography.headlineMedium)
                        LinearProgressIndicator(progress = { (choice ?: 0) / 10f }, modifier = Modifier.fillMaxWidth())
                    }
                }
                (1..10).chunked(5).forEach { scores ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        scores.forEach { score ->
                            FilterChip(selected = choice == score, onClick = { choice = score },
                                label = { Text("$score", maxLines = 1) }, modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onChoose(choice) }, enabled = choice != null && choice != rating) { Text("保存评分") }
        },
        dismissButton = {
            Row {
                if (rating != null) TextButton(onClick = { onChoose(null) }) { Text("清除评分") }
                TextButton(onClick = onDismiss) { Text("取消") }
            }
        }
    )
}

@Composable
internal fun AuthorSearch(authors: List<LocalComic>, onChoose: (Long) -> Unit, modifier: Modifier = Modifier) {
    var query by remember { mutableStateOf("") }
    val index = remember(authors) { authors.map { it to AuthorSearchKeys.forName(it.name) } }
    val key = AuthorSearchKeys.normalize(query)
    val matches = remember(index, key) {
        if (key.isBlank()) emptyList() else index.asSequence()
            .filter { (_, keys) -> keys.any { key in it } }.take(12).map { it.first }.toList()
    }
    Column(modifier) {
        OutlinedTextField(
            query, { query = it },
            label = { Text("搜索作者") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        if (matches.isNotEmpty()) {
            LazyColumn(Modifier.heightIn(max = 240.dp)) {
                items(matches, key = { it.id }) { author ->
                    ListItem(headlineContent = { Text(author.name) }, modifier = Modifier.clickable {
                        query = ""
                        onChoose(author.id)
                    })
                }
            }
        }
    }
}

internal enum class FilterMode(val label: String) {
    Tags("标签"), Authors("作者"), Ratings("星级")
}

@Composable
internal fun LibraryFilterMenu(mode: FilterMode, onSelect: (FilterMode) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { expanded = true }) { Text("筛选 · ${mode.label}") }
        DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
            FilterMode.entries.forEach { candidate ->
                DropdownMenuItem(text = { Text(candidate.label) }, onClick = {
                    expanded = false
                    onSelect(candidate)
                })
            }
        }
    }
}

@Composable
internal fun RatingFilterMenu(band: RatingBand?, onSelect: (RatingBand?) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { expanded = true }) { Text(band?.label ?: "选择评分档位") }
        DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
            (listOf(null) + RatingBand.entries).forEach { candidate ->
                DropdownMenuItem(text = { Text(candidate?.label ?: "全部评分") }, onClick = {
                    expanded = false
                    onSelect(candidate)
                })
            }
        }
    }
}

internal object AuthorSearchKeys {
    private val combiningMarks = Regex("\\p{M}+")
    private val nonLetters = Regex("[^\\p{L}\\p{N}]+")

    fun normalize(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFKD)
        .replace(combiningMarks, "").lowercase(Locale.ROOT).replace(nonLetters, "")

    fun forName(name: String): Set<String> = buildSet {
        add(normalize(name))
        val hira = Normalizer.normalize(name, Normalizer.Form.NFKC).map { char ->
            if (char in 'ァ'..'ヶ') (char.code - 0x60).toChar() else char
        }.joinToString("")
        add(normalize(hira))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) addAll(IcuKeys.forName(hira))
    }

    @android.annotation.TargetApi(Build.VERSION_CODES.Q)
    private object IcuKeys {
        private val pinyin by lazy { android.icu.text.Transliterator.getInstance("Han-Latin") }
        private val romaji by lazy { android.icu.text.Transliterator.getInstance("Hiragana-Latin") }

        @Synchronized
        fun forName(name: String): Set<String> = buildSet {
            val latin = pinyin.transliterate(name)
            add(normalize(latin))
            add(latin.split(' ').mapNotNull { normalize(it).firstOrNull() }.joinToString(""))
            val kanaLatin = romaji.transliterate(name)
            add(normalize(kanaLatin))
        }
    }
}
