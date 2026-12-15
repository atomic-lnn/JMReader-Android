package com.jmreader.android.ui.screens

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.CheckBoxOutlineBlank
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jmreader.android.core.AlbumDetail
import com.jmreader.android.core.ChineseTextHelper
import com.jmreader.android.core.LocalStore
import com.jmreader.android.core.ReaderLaunchConfig
import com.jmreader.android.core.SearchScope
import com.jmreader.android.ui.AlbumDetailRouteState
import com.jmreader.android.ui.components.CoverImageView
import com.jmreader.android.ui.rememberRestorableLazyListState
import com.jmreader.android.ui.theme.LocalJMColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AlbumDetailScreen(
    albumId: String,
    store: LocalStore,
    state: AlbumDetailRouteState,
    onBack: () -> Unit,
    onOpenSearch: (String, SearchScope) -> Unit,
    onOpenReader: (ReaderLaunchConfig) -> Unit
) {
    val jm = LocalJMColors.current
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    val favorites by store.favorites.collectAsState()
    val favoriteAuthors by store.favoriteAuthors.collectAsState()
    val favoriteAuthorNames = remember(favoriteAuthors) { favoriteAuthors.map { it.name }.toSet() }
    val history by store.history.collectAsState()
    val downloadedAlbums by store.downloadedAlbums.collectAsState()
    val activeDownloads by store.activeDownloads.collectAsState()

    var isLoading by remember { mutableStateOf(state.detail == null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var selectingChapters by remember { mutableStateOf(false) }
    var selectedChapterIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showMenu by remember { mutableStateOf(false) }
    val listState = rememberRestorableLazyListState(state.scroll)

    fun copyAlbumId(id: String) {
        clipboard.setText(AnnotatedString(id))
        Toast.makeText(context, "已复制车号 $id", Toast.LENGTH_SHORT).show()
    }

    suspend fun load(forceRefresh: Boolean = false) {
        isLoading = true
        errorMsg = null
        try {
            state.detail = store.api.album(albumId, forceRefresh = forceRefresh)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            errorMsg = e.message ?: "加载详情失败"
        } finally {
            isLoading = false
        }
    }

    LaunchedEffect(albumId) {
        if (state.detail == null) {
            load(forceRefresh = false)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(jm.background)
            .statusBarsPadding()
    ) {
        val cur = state.detail
        when {
            isLoading && cur == null -> LoadingStateView("加载详情…")
            errorMsg != null && cur == null -> ErrorStateView(errorMsg!!) {
                scope.launch { load(forceRefresh = true) }
            }
            cur != null -> {
                val isFav = remember(favorites, cur.id) { store.isFavorite(cur.id) }
                val progress = remember(history, cur.id) { store.progress(cur.id) }
                val isDownloading = activeDownloads.any { it.albumId == cur.id && it.status == com.jmreader.android.core.DownloadTaskState.Status.RUNNING }
                val isDownloaded = downloadedAlbums.any { it.id == cur.id }

                val baseChapters = remember(cur.chapters, state.descending) {
                    if (state.descending) cur.chapters.reversed() else cur.chapters
                }
                val filteredChapters = remember(baseChapters, state.chapterFilter) {
                    val needle = state.chapterFilter.trim()
                    if (needle.isEmpty()) baseChapters else baseChapters.filter {
                        ChineseTextHelper.matches(it.title, needle) || it.index.toString().contains(needle)
                    }
                }

                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(top = 64.dp, bottom = 110.dp, start = 16.dp, end = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    // Header Info
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            CoverImageView(
                                albumId = cur.id,
                                store = store,
                                modifier = Modifier
                                    .width(114.dp)
                                    .height(154.dp)
                                    .clip(RoundedCornerShape(10.dp))
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                Text(
                                    text = cur.title,
                                    fontSize = 17.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = jm.text,
                                    lineHeight = 23.sp
                                )

                                if (cur.authors.isNotEmpty()) {
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        cur.authors.forEach { author ->
                                            val isFavAuthor = favoriteAuthorNames.contains(author.trim())
                                            Surface(
                                                shape = CircleShape,
                                                color = jm.card,
                                                border = BorderStroke(0.6.dp, jm.stroke)
                                            ) {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    Row(
                                                        modifier = Modifier
                                                            .clip(CircleShape)
                                                            .clickable { onOpenSearch(author, SearchScope.AUTHOR) }
                                                            .padding(start = 8.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                                                        verticalAlignment = Alignment.CenterVertically
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.Rounded.Person,
                                                            contentDescription = null,
                                                            tint = jm.textDim,
                                                            modifier = Modifier.size(13.dp)
                                                        )
                                                        Spacer(Modifier.width(4.dp))
                                                        Text(
                                                            text = author,
                                                            fontSize = 12.sp,
                                                            fontWeight = FontWeight.Medium,
                                                            color = jm.text,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                    }
                                                    Box(
                                                        modifier = Modifier
                                                            .clip(CircleShape)
                                                            .clickable {
                                                                val added = store.toggleFavoriteAuthor(author, cur.id)
                                                                Toast.makeText(
                                                                    context,
                                                                    if (added) "已收藏作者 $author" else "已取消收藏作者 $author",
                                                                    Toast.LENGTH_SHORT
                                                                ).show()
                                                            }
                                                            .padding(start = 4.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
                                                        contentAlignment = Alignment.Center
                                                    ) {
                                                        Icon(
                                                            imageVector = if (isFavAuthor) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                                            contentDescription = if (isFavAuthor) "取消收藏作者" else "收藏作者",
                                                            tint = if (isFavAuthor) jm.starAccent else jm.textDim,
                                                            modifier = Modifier.size(14.dp)
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Surface(
                                        shape = CircleShape,
                                        color = jm.card,
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .clickable { copyAlbumId(cur.id) }
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = "JM${cur.id}",
                                                fontSize = 11.5.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = jm.text
                                            )
                                            Spacer(Modifier.width(4.dp))
                                            Icon(
                                                imageVector = Icons.Rounded.ContentCopy,
                                                contentDescription = "复制车号",
                                                tint = jm.text,
                                                modifier = Modifier.size(12.dp)
                                            )
                                        }
                                    }

                                    Text(
                                        text = "· ${cur.chapters.size} 话" + if (cur.pageCount > 0) " · ${cur.pageCount} 页" else "",
                                        fontSize = 12.sp,
                                        color = jm.textDim
                                    )
                                }

                                if (cur.views.isNotBlank() || cur.likes.isNotBlank()) {
                                    Text(
                                        text = buildString {
                                            if (cur.views.isNotBlank()) append("浏览 ${cur.views}")
                                            if (cur.views.isNotBlank() && cur.likes.isNotBlank()) append(" · ")
                                            if (cur.likes.isNotBlank()) append("爱心 ${cur.likes}")
                                        },
                                        fontSize = 11.5.sp,
                                        color = jm.textDim
                                    )
                                }

                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Surface(
                                        shape = CircleShape,
                                        color = if (isFav) jm.accent else jm.card,
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .clickable {
                                                val added = store.toggleFavorite(cur.id, cur.title, cur.authors)
                                                Toast.makeText(
                                                    context,
                                                    if (added) "已加入书架" else "已移出书架",
                                                    Toast.LENGTH_SHORT
                                                ).show()
                                            }
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(
                                                imageVector = if (isFav) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                                contentDescription = null,
                                                tint = if (isFav) jm.starAccent else jm.text,
                                                modifier = Modifier.size(15.dp)
                                            )
                                            Spacer(Modifier.width(4.dp))
                                            Text(
                                                text = if (isFav) "已在书架" else "加入书架",
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = if (isFav) jm.accentForeground else jm.text
                                            )
                                        }
                                    }

                                    Surface(
                                        shape = CircleShape,
                                        color = jm.card,
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .clickable(enabled = !isDownloading) {
                                                if (selectingChapters) {
                                                    if (selectedChapterIds.isEmpty()) {
                                                        Toast.makeText(context, "请先勾选需要下载的章节", Toast.LENGTH_SHORT).show()
                                                    } else {
                                                        store.startDownload(cur, selectedChapterIds)
                                                        selectingChapters = false
                                                        selectedChapterIds = emptySet()
                                                        Toast.makeText(context, "已加入离线下载队列", Toast.LENGTH_SHORT).show()
                                                    }
                                                } else {
                                                    store.startDownload(cur)
                                                    Toast.makeText(context, "已开始整本离线下载", Toast.LENGTH_SHORT).show()
                                                }
                                            }
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Download,
                                                contentDescription = null,
                                                tint = jm.text,
                                                modifier = Modifier.size(15.dp)
                                            )
                                            Spacer(Modifier.width(4.dp))
                                            Text(
                                                text = when {
                                                    isDownloading -> "下载中"
                                                    selectingChapters -> "下载(${selectedChapterIds.size})"
                                                    isDownloaded -> "更新离线"
                                                    else -> "整本下载"
                                                },
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = jm.text
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Tags
                    if (cur.tags.isNotEmpty()) {
                        item {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                cur.tags.forEach { tag ->
                                    FilterChipPill(label = "#$tag", selected = false) {
                                        onOpenSearch(tag, SearchScope.TAG)
                                    }
                                }
                            }
                        }
                    }

                    // Description
                    if (cur.description.isNotBlank()) {
                        item {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = jm.card,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = cur.description,
                                    fontSize = 13.sp,
                                    lineHeight = 19.sp,
                                    color = jm.textDim,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }
                    }

                    // Chapter header + filter
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "目录（共 ${cur.chapters.size} 话）",
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = jm.text,
                                    modifier = Modifier.weight(1f)
                                )
                                Surface(
                                    shape = CircleShape,
                                    color = jm.card,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable { state.descending = !state.descending }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.SwapVert,
                                            contentDescription = null,
                                            tint = jm.text,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text(
                                            text = if (state.descending) "降序" else "升序",
                                            fontSize = 12.sp,
                                            color = jm.text
                                        )
                                    }
                                }
                            }

                            if (cur.chapters.size > 8) {
                                OutlinedTextField(
                                    value = state.chapterFilter,
                                    onValueChange = { state.chapterFilter = it },
                                    singleLine = true,
                                    placeholder = { Text("筛选章节名称或序号") },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }

                    // Chapters list
                    items(filteredChapters, key = { it.id }) { ch ->
                        val isCurrent = progress?.chapterId == ch.id || progress?.chapterIndex == ch.index
                        val checked = selectedChapterIds.contains(ch.id)

                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (isCurrent) jm.accent.copy(alpha = 0.12f) else jm.surface,
                            border = BorderStroke(0.6.dp, jm.stroke),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    if (selectingChapters) {
                                        selectedChapterIds = if (checked) {
                                            selectedChapterIds - ch.id
                                        } else {
                                            selectedChapterIds + ch.id
                                        }
                                    } else {
                                        val origIdx = cur.chapters.indexOfFirst { it.id == ch.id }.coerceAtLeast(0)
                                        val startPage = if (isCurrent && progress != null) progress.page else 1
                                        onOpenReader(ReaderLaunchConfig.online(cur, origIdx, startPage))
                                    }
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (selectingChapters) {
                                    Icon(
                                        imageVector = if (checked) Icons.Rounded.CheckBox else Icons.Rounded.CheckBoxOutlineBlank,
                                        contentDescription = null,
                                        tint = jm.text,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(Modifier.width(10.dp))
                                }
                                Text(
                                    text = "${ch.index}",
                                    fontSize = 12.sp,
                                    color = jm.textDim,
                                    modifier = Modifier.width(30.dp)
                                )
                                Text(
                                    text = ch.title,
                                    fontSize = 14.sp,
                                    fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                                    color = jm.text,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                if (isCurrent && progress != null) {
                                    Text(
                                        text = "第 ${progress.page}/${progress.count} 页",
                                        fontSize = 11.5.sp,
                                        color = jm.textDim
                                    )
                                }
                            }
                        }
                    }
                }

                // Sticky Bottom Read Bar
                Surface(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    shape = RoundedCornerShape(18.dp),
                    color = jm.glassSurface,
                    border = BorderStroke(0.8.dp, jm.glassBorder),
                    shadowElevation = 10.dp
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = cur.title,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = jm.text,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (progress != null) {
                                    "上次读到 第${progress.chapterIndex}话 ${progress.page}/${progress.count} 页"
                                } else {
                                    "共 ${cur.chapters.size} 话 · 点击开始流畅阅读"
                                },
                                fontSize = 11.5.sp,
                                color = jm.textDim,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Button(
                            onClick = {
                                val targetIdx = if (progress != null) {
                                    cur.chapters.indexOfFirst { it.id == progress.chapterId || it.index == progress.chapterIndex }
                                        .coerceAtLeast(0)
                                } else 0
                                val targetPage = progress?.page ?: 1
                                onOpenReader(ReaderLaunchConfig.online(cur, targetIdx, targetPage))
                            },
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = jm.accent,
                                contentColor = jm.accentForeground
                            )
                        ) {
                            Text(if (progress != null) "继续阅读" else "开始阅读")
                        }
                    }
                }
            }
        }

        // Top Floating Nav Bar
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = CircleShape,
                color = jm.glassSurface,
                border = BorderStroke(0.8.dp, jm.glassBorder),
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onBack)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "返回",
                        tint = jm.text,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            Surface(
                shape = CircleShape,
                color = jm.glassSurface,
                border = BorderStroke(0.8.dp, jm.glassBorder)
            ) {
                Text(
                    text = "作品详情",
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = jm.text,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                )
            }
            Spacer(Modifier.weight(1f))
            Box {
                Surface(
                    shape = CircleShape,
                    color = jm.glassSurface,
                    border = BorderStroke(0.8.dp, jm.glassBorder),
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .clickable(enabled = state.detail != null) { showMenu = true }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.MoreHoriz,
                            contentDescription = "更多",
                            tint = jm.text,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                DropdownMenu(
                    expanded = showMenu,
                    onDismissRequest = { showMenu = false }
                ) {
                    DropdownMenuItem(
                        text = { Text("刷新详情") },
                        onClick = {
                            showMenu = false
                            scope.launch { load(forceRefresh = true) }
                        }
                    )
                    if ((state.detail?.chapters?.size ?: 0) > 1) {
                        DropdownMenuItem(
                            text = { Text(if (selectingChapters) "退出选章" else "选章下载") },
                            onClick = {
                                showMenu = false
                                selectingChapters = !selectingChapters
                                if (!selectingChapters) selectedChapterIds = emptySet()
                            }
                        )
                    }
                    state.detail?.let { d ->
                        if (d.authors.isNotEmpty()) {
                            HorizontalDivider()
                            d.authors.forEach { author ->
                                val isFavAuthor = favoriteAuthorNames.contains(author.trim())
                                DropdownMenuItem(
                                    text = { Text("搜索同作者：$author") },
                                    onClick = {
                                        showMenu = false
                                        onOpenSearch(author, SearchScope.AUTHOR)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text(if (isFavAuthor) "取消收藏作者：$author" else "收藏作者：$author") },
                                    onClick = {
                                        showMenu = false
                                        val added = store.toggleFavoriteAuthor(author, d.id)
                                        Toast.makeText(
                                            context,
                                            if (added) "已收藏作者 $author" else "已取消收藏作者 $author",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                )
                            }
                        }
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text("复制车号 JM${d.id}") },
                            onClick = {
                                showMenu = false
                                copyAlbumId(d.id)
                            }
                        )
                    }
                }
            }
        }
    }
}
