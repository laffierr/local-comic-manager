package com.example.comiclibrary.ui.reader

import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.Toc
import androidx.compose.material.icons.outlined.Sell
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.request.crossfade
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import com.example.comiclibrary.ui.component.ErrorStateView
import com.example.comiclibrary.ui.component.LoadingIndicator
import com.example.comiclibrary.ui.localcomics.ComicRatingDialog

@Composable
fun ReaderScreen(onBack: () -> Unit, onEditTags: ((String) -> Unit)? = null, viewModel: ReaderViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val ratingError by viewModel.ratingError.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(state.navigationMessage) {
        state.navigationMessage?.let {
            snackbar.showSnackbar(it)
            viewModel.dismissNavigationMessage()
        }
    }
    LaunchedEffect(ratingError) {
        ratingError?.let {
            snackbar.showSnackbar(it)
            viewModel.dismissRatingError()
        }
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        when {
            state.isLoading -> LoadingIndicator()
            state.error != null -> ErrorStateView(state.error!!, onRetry = viewModel::retry)
            state.comic != null && state.imageUris.isNotEmpty() -> key(state.comic!!.folderUri) {
                ReaderContent(state, viewModel, onBack, onEditTags)
            }
        }
        if (state.isLoading || state.error != null) IconButton(onClick = onBack,
            modifier = Modifier.statusBarsPadding().align(Alignment.TopStart)) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回", tint = Color.White)
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReaderContent(
    state: ReaderUiState, viewModel: ReaderViewModel, onBack: () -> Unit, onEditTags: ((String) -> Unit)?
) {
    val comic = requireNotNull(state.comic)
    val total = state.imageUris.size
    val list = rememberLazyListState(initialFirstVisibleItemIndex = 0)
    val pager = rememberPagerState(initialPage = 0, pageCount = { total })
    val scope = rememberCoroutineScope()
    var sliderPage by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    var switching by remember { mutableStateOf(false) }
    var initialPositionSet by remember { mutableStateOf(false) }
    var pendingSeek by remember { mutableIntStateOf(-1) }
    // One observer for the active mode. No competing initial seek/mode/page effects.
    LaunchedEffect(state.readingMode) {
        val target = if (!initialPositionSet) state.currentPage.coerceIn(0, total - 1) else pendingSeek
        if (target >= 0) {
            if (state.readingMode == ReaderMode.SCROLL) list.scrollToItem(target) else pager.scrollToPage(target)
            viewModel.setCurrentPage(target)
            initialPositionSet = true
            pendingSeek = -1
        }
        switching = false
        if (state.readingMode == ReaderMode.SCROLL) {
            snapshotFlow { list.firstVisibleItemIndex }.distinctUntilChanged().collect(viewModel::setCurrentPage)
        } else {
            snapshotFlow { pager.settledPage }.distinctUntilChanged().collect(viewModel::setCurrentPage)
        }
    }
    LaunchedEffect(state.currentPage) { if (!dragging) sliderPage = state.currentPage.toFloat() }
    val config = LocalConfiguration.current
    val density = LocalDensity.current.density
    val width = (config.screenWidthDp * density).toInt().coerceIn(1, 1600)
    val height = (config.screenHeightDp * density).toInt().coerceAtLeast(1)
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().pointerInput(viewModel) {
            detectTapGestures(onTap = { viewModel.toggleOverlay() })
        }) {
            if (state.readingMode == ReaderMode.SCROLL) {
                LazyColumn(state = list, modifier = Modifier.fillMaxSize()) {
                    itemsIndexed(state.imageUris, key = { _, uri -> uri }, contentType = { _, _ -> "page" }) { index, uri ->
                        ReaderPage(uri, index, width, height, scrolling = true)
                    }
                }
            } else {
                HorizontalPager(state = pager, modifier = Modifier.fillMaxSize(), beyondViewportPageCount = 0) { index ->
                    ReaderPage(state.imageUris[index], index, width, height, scrolling = false)
                }
            }
        }
        // Only the bars take input; the centre stays available for vertical scrolling.
        AnimatedVisibility(state.showOverlay, modifier = Modifier.align(Alignment.TopCenter)) {
            TopAppBar(title = { Text(comic.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回") } },
                actions = {
                    if (onEditTags != null) {
                        IconButton(onClick = { onEditTags(comic.folderUri) }) {
                            Icon(Icons.Outlined.Sell, "编辑漫画标签", tint = Color.White)
                        }
                        ReaderRatingButton(comic.folderUri, comic.title, viewModel)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Black.copy(alpha = .85f),
                    titleContentColor = Color.White, navigationIconContentColor = Color.White))
        }
        AnimatedVisibility(state.showOverlay, modifier = Modifier.align(Alignment.BottomCenter)) {
            Surface(color = Color.Black.copy(alpha = .85f), contentColor = Color.White) {
                Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp)) {
                    if (total > 1) Slider(value = sliderPage.coerceIn(0f, (total - 1).toFloat()),
                        valueRange = 0f..(total - 1).toFloat(),
                        onValueChange = { dragging = true; sliderPage = it },
                        onValueChangeFinished = {
                            val target = sliderPage.toInt().coerceIn(0, total - 1)
                            scope.launch {
                                if (state.readingMode == ReaderMode.SCROLL) list.scrollToItem(target) else pager.scrollToPage(target)
                                viewModel.setCurrentPage(target); dragging = false
                            }
                        })
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("${state.currentPage + 1} / $total 页", Modifier.weight(1f))
                        IconButton(enabled = !switching, onClick = {
                            switching = true
                            // Change mode first: the inactive pager/list has no layout to scroll yet.
                            pendingSeek = if (state.readingMode == ReaderMode.SCROLL) list.firstVisibleItemIndex else pager.settledPage
                            viewModel.setCurrentPage(pendingSeek)
                            viewModel.toggleReadingMode()
                        }) {
                            Icon(if (state.readingMode == ReaderMode.SCROLL) Icons.AutoMirrored.Filled.MenuBook
                                else Icons.AutoMirrored.Filled.Toc, "切换阅读模式")
                        }
                    }
                    if (state.isCollectionReader) {
                        when {
                            state.isNavigationLoading -> Text("正在读取漫画列表…")
                            state.navigationError != null -> {
                                Text(state.navigationError)
                                TextButton(onClick = viewModel::retryNavigation) { Text("重新读取列表") }
                            }
                            else -> Text("按名称顺序 · 第 ${state.comicPosition} / ${state.comicCount} 本")
                        }
                    }
                    if (state.isCollectionReader && !state.isNavigationLoading && state.navigationError == null) Row(Modifier.fillMaxWidth()) {
                        TextButton(onClick = viewModel::goToPreviousComic, enabled = !state.isLoading,
                            modifier = Modifier.weight(1f)) {
                            Text(if (state.previousComicName != null) "上一本" else "已是第一本", color = Color.White)
                        }
                        TextButton(onClick = viewModel::goToNextComic, enabled = !state.isLoading,
                            modifier = Modifier.weight(1f)) {
                            Text(if (state.nextComicName != null) "下一本" else "已是最后一本", color = Color.White)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReaderPage(uri: String, index: Int, width: Int, height: Int, scrolling: Boolean) {
    val context = LocalPlatformContext.current
    var ratio by remember(uri) { mutableFloatStateOf(.7071f) }
    var loaded by remember(uri) { mutableStateOf(false) }
    var failed by remember(uri) { mutableStateOf(false) }
    var retry by remember(uri) { mutableIntStateOf(0) }
    // A real placeholder height prevents LazyColumn from laying out/loading the entire book.
    val modifier = if (scrolling) Modifier.fillMaxWidth().aspectRatio(ratio) else Modifier.fillMaxSize()
    Box(modifier, contentAlignment = Alignment.Center) {
        key(retry) {
            AsyncImage(model = remember(uri, width, height, scrolling, context) {
                ImageRequest.Builder(context).data(Uri.parse(uri)).crossfade(false)
                    .size(width, if (scrolling) (height.toLong() * 3).coerceAtMost(minOf(8192L, 8_000_000L / width)).toInt() else height).build()
            }, contentDescription = "第 ${index + 1} 页", modifier = Modifier.fillMaxSize(),
                contentScale = if (scrolling) ContentScale.FillWidth else ContentScale.Fit,
                onSuccess = {
                    val image = it.result.image
                    if (image.width > 0 && image.height > 0) ratio = (image.width.toFloat() / image.height).coerceIn(.02f, 10f)
                    loaded = true; failed = false
                }, onError = { failed = true; loaded = false })
        }
        if (!loaded && !failed) Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(Modifier.size(24.dp), color = Color.White, strokeWidth = 2.dp)
            Text("第 ${index + 1} 页", color = Color.Gray, modifier = Modifier.padding(top = 8.dp))
        }
        if (failed) Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("第 ${index + 1} 页加载失败", color = Color.White)
            TextButton(onClick = { failed = false; loaded = false; retry++ }) { Text("重试此页") }
        }
    }
}

@Composable
private fun ReaderRatingButton(folderUri: String, title: String, viewModel: ReaderViewModel) {
    val scoreFlow = remember(folderUri, viewModel) { viewModel.observeRating(folderUri) }
    val score by scoreFlow.collectAsStateWithLifecycle(initialValue = null)
    var open by rememberSaveable(folderUri) { mutableStateOf(false) }

    IconButton(onClick = { open = true }) {
        Icon(
            imageVector = if (score == null) Icons.Outlined.StarBorder else Icons.Filled.Star,
            contentDescription = score?.let { "漫画评分，当前 $it 分" } ?: "给漫画评分",
            tint = if (score == null) Color.White else Color(0xFFFFD76A)
        )
    }
    if (open) ComicRatingDialog(title = title, rating = score, onChoose = {
        viewModel.rateComic(folderUri, it)
        open = false
    }, onDismiss = { open = false })
}
