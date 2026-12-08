package com.example.comiclibrary.ui.reader

import androidx.compose.runtime.Immutable
import com.example.comiclibrary.domain.model.Comic

enum class ReaderMode { SCROLL, PAGE }

@Immutable
data class ReaderUiState(
    val comic: Comic? = null,
    val imageUris: List<String> = emptyList(),
    val currentPage: Int = 0,
    val readingMode: ReaderMode = ReaderMode.SCROLL,
    val showOverlay: Boolean = false,
    val isLoading: Boolean = true,
    val error: String? = null,
    /** 所有页面是否已全部加载完毕（onComplete 已触发） */
    val isFullyLoaded: Boolean = false,
    /** 合集中下一本漫画名称，null 表示没有或不在合集中 */
    val nextComicName: String? = null,
    /** 合集中上一本漫画名称，null 表示没有或不在合集中 */
    val previousComicName: String? = null,
    val isCollectionReader: Boolean = false,
    val isNavigationLoading: Boolean = false,
    val comicPosition: Int = 0,
    val comicCount: Int = 0,
    val navigationError: String? = null,
    val navigationMessage: String? = null
)
