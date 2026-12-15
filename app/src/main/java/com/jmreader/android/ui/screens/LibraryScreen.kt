package com.jmreader.android.ui.screens

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.jmreader.android.core.AlbumSummary
import com.jmreader.android.core.ChineseTextHelper
import com.jmreader.android.core.DownloadTaskState
import com.jmreader.android.core.DownloadedAlbum
import com.jmreader.android.core.LocalStore
import com.jmreader.android.core.OfflineExportHelper
import com.jmreader.android.core.ReaderLaunchConfig
import com.jmreader.android.ui.LibraryRouteState
import com.jmreader.android.ui.components.AlbumGridCard
import com.jmreader.android.ui.components.CoverImageView
import com.jmreader.android.ui.rememberRestorableLazyGridState
import com.jmreader.android.ui.rememberRestorableLazyListState
import com.jmreader.android.ui.theme.LocalJMColors
import com.jmreader.android.ui.theme.formatBytes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun LibraryScreen(
    store: LocalStore,
    state: LibraryRouteState,
    onOpenAlbum: (String) -> Unit,
    onOpenAuthor: (String) -> Unit,
    onOpenReader: (ReaderLaunchConfig) -> Unit
) {
    val jm = LocalJMColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val favorites by store.favorites.collectAsState()
    val favoriteAuthors by store.favoriteAuthors.collectAsState()
    val history by store.history.collectAsState()
    val downloads by store.downloadedAlbums.collectAsState()
    val activeDownloads by store.activeDownloads.collectAsState()

    var dialogMessage by remember { mutableStateOf<String?>(null) }

    val favGridState = rememberRestorableLazyGridState(state.favScroll)
    val authorListState = rememberRestorableLazyListState(state.authorScroll)
    val histListState = rememberRestorableLazyListState(state.histScroll)
    val dlListState = rememberRestorableLazyListState(state.dlScroll)

    val filteredFavs = remember(favorites, state.filterQuery) {
        if (state.filterQuery.isBlank()) favorites else favorites.filter {
            ChineseTextHelper.matches("${it.title} ${it.authors.joinToString(" ")} ${it.id}", state.filterQuery)
        }
    }
    val filteredAuthors = remember(favoriteAuthors, state.filterQuery) {
        if (state.filterQuery.isBlank()) favoriteAuthors else favoriteAuthors.filter {
            ChineseTextHelper.matches(it.name, state.filterQuery)
        }
    }
    val filteredHist = remember(history, state.filterQuery) {
        if (state.filterQuery.isBlank()) history else history.filter {
            ChineseTextHelper.matches("${it.title} ${it.chapterTitle} ${it.id}", state.filterQuery)
        }
    }
    val filteredDownloads = remember(downloads, state.filterQuery) {
        if (state.filterQuery.isBlank()) downloads else downloads.filter {
            ChineseTextHelper.matches("${it.title} ${it.id}", state.filterQuery)
        }
    }

    if (dialogMessage != null) {
        AlertDialog(
            onDismissRequest = { dialogMessage = null },
            title = { Text("提示") },
            text = { Text(dialogMessage ?: "") },
            confirmButton = {
                TextButton(onClick = { dialogMessage = null }) { Text("好") }
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(jm.background)
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "书架",
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                color = jm.text,
                modifier = Modifier.weight(1f)
            )
            if (state.subTab == 2 && history.isNotEmpty()) {
                TextButton(onClick = { store.clearHistory() }) {
                    Text("清空历史", fontSize = 12.5.sp, color = jm.textDim)
                }
            }
        }

        // Local search bar
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            shape = CircleShape,
            color = jm.card
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.Search, contentDescription = null, tint = jm.textDim, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                BasicTextField(
                    value = state.filterQuery,
                    onValueChange = { state.filterQuery = it },
                    singleLine = true,
                    textStyle = TextStyle(color = jm.text, fontSize = 13.5.sp),
                    cursorBrush = SolidColor(jm.accent),
                    decorationBox = { inner ->
                        if (state.filterQuery.isEmpty()) Text("筛选书架、作者、历史或离线", color = jm.textDim, fontSize = 13.5.sp)
                        inner()
                    },
                    modifier = Modifier.weight(1f)
                )
                if (state.filterQuery.isNotEmpty()) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "清除",
                        tint = jm.textDim,
                        modifier = Modifier
                            .size(16.dp)
                            .clickable { state.filterQuery = "" }
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        // Segmented tabs
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            shape = CircleShape,
            color = jm.card
        ) {
            Row(modifier = Modifier.padding(3.dp)) {
                listOf(
                    "收藏(${favorites.size})",
                    "作者(${favoriteAuthors.size})",
                    "历史(${history.size})",
                    "离线(${downloads.size})"
                ).forEachIndexed { idx, label ->
                    val selected = idx == state.subTab
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(CircleShape)
                            .background(if (selected) jm.accent else Color.Transparent)
                            .clickable { state.subTab = idx }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            fontSize = 11.5.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (selected) jm.accentForeground else jm.textDim,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        when (state.subTab) {
            0 -> {
                if (filteredFavs.isEmpty()) {
                    EmptyLibraryView("暂无收藏作品")
                } else {
                    LazyVerticalGrid(
                        state = favGridState,
                        columns = GridCells.Fixed(3),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 104.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        items(filteredFavs, key = { it.id }) { fav ->
                            AlbumGridCard(
                                album = AlbumSummary(fav.id, fav.title, fav.authors.firstOrNull() ?: "", isFavorite = true),
                                isFavorite = true,
                                store = store,
                                onClick = { onOpenAlbum(fav.id) }
                            )
                        }
                    }
                }
            }

            1 -> {
                if (filteredAuthors.isEmpty()) {
                    EmptyLibraryView("暂无收藏作者")
                } else {
                    LazyColumn(
                        state = authorListState,
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 104.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(filteredAuthors, key = { it.name }) { author ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = jm.surface,
                                border = BorderStroke(0.6.dp, jm.stroke),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { onOpenAuthor(author.name) }
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (author.sampleAlbumId.isNotBlank()) {
                                        CoverImageView(
                                            albumId = author.sampleAlbumId,
                                            store = store,
                                            modifier = Modifier
                                                .size(52.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                        )
                                    } else {
                                        Box(
                                            modifier = Modifier
                                                .size(52.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(jm.card),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Person,
                                                contentDescription = null,
                                                tint = jm.textDim,
                                                modifier = Modifier.size(24.dp)
                                            )
                                        }
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = author.name,
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = jm.text,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Spacer(Modifier.height(3.dp))
                                        Text(
                                            text = "点击查看该作者全部作品",
                                            fontSize = 12.sp,
                                            color = jm.textDim
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            store.removeFavoriteAuthor(author.name)
                                            Toast.makeText(context, "已取消收藏作者 ${author.name}", Toast.LENGTH_SHORT).show()
                                        }
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Star,
                                            contentDescription = "取消收藏作者",
                                            tint = jm.starAccent,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                    Icon(
                                        imageVector = Icons.Rounded.ChevronRight,
                                        contentDescription = null,
                                        tint = jm.textDim,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            2 -> {
                if (filteredHist.isEmpty()) {
                    EmptyLibraryView("暂无阅读历史")
                } else {
                    LazyColumn(
                        state = histListState,
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 104.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(filteredHist, key = { it.id }) { item ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = jm.surface,
                                border = BorderStroke(0.6.dp, jm.stroke),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable {
                                        val local = downloads.firstOrNull { it.id == item.id }
                                        if (item.isLocal && local != null) {
                                            val chIdx = local.chapters.indexOfFirst {
                                                it.id == item.chapterId || it.index == item.chapterIndex
                                            }.coerceAtLeast(0)
                                            onOpenReader(ReaderLaunchConfig.offline(local, chIdx, item.page))
                                        } else {
                                            onOpenAlbum(item.id)
                                        }
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    CoverImageView(
                                        albumId = item.id,
                                        store = store,
                                        modifier = Modifier
                                            .width(58.dp)
                                            .height(78.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                    )
                                    Spacer(Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = item.title,
                                            fontSize = 14.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = jm.text,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            text = "第 ${item.chapterIndex} 话 · ${item.page}/${item.count} 页" +
                                                if (item.isLocal) " · 离线" else "",
                                            fontSize = 12.sp,
                                            color = jm.textDim
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            3 -> {
                if (activeDownloads.isEmpty() && filteredDownloads.isEmpty()) {
                    EmptyLibraryView("暂无离线下载作品")
                } else {
                    LazyColumn(
                        state = dlListState,
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 104.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (activeDownloads.isNotEmpty()) {
                            item {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "下载任务",
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = jm.text,
                                        modifier = Modifier.weight(1f)
                                    )
                                    TextButton(onClick = { store.clearFinishedDownloads() }) {
                                        Text("清除已结束", fontSize = 12.sp, color = jm.textDim)
                                    }
                                }
                            }
                            items(activeDownloads, key = { it.id }) { task ->
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = jm.surface,
                                    border = BorderStroke(0.6.dp, jm.stroke),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(12.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                text = task.title,
                                                fontSize = 13.5.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = jm.text,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            if (task.status == DownloadTaskState.Status.RUNNING) {
                                                TextButton(onClick = { store.cancelDownload(task.id) }) {
                                                    Text("取消", fontSize = 12.sp)
                                                }
                                            }
                                        }
                                        val progressVal = if (task.totalPages > 0) {
                                            task.donePages.toFloat() / task.totalPages.toFloat()
                                        } else 0f
                                        LinearProgressIndicator(
                                            progress = { progressVal.coerceIn(0f, 1f) },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 6.dp)
                                        )
                                        val statusLabel = when (task.status) {
                                            DownloadTaskState.Status.RUNNING ->
                                                "第 ${task.chapterIndex}/${task.chapterTotal} 话 · ${task.donePages}/${task.totalPages} 页"
                                            DownloadTaskState.Status.DONE ->
                                                "已完成（共 ${task.donePages} 页，失败 ${task.failedPages}）"
                                            DownloadTaskState.Status.FAILED ->
                                                "下载失败：${task.errorMessage}"
                                            DownloadTaskState.Status.CANCELLED -> "已取消"
                                        }
                                        Text(statusLabel, fontSize = 11.5.sp, color = jm.textDim)
                                    }
                                }
                            }
                        }

                        items(filteredDownloads, key = { it.id }) { local ->
                            DownloadedAlbumRow(
                                local = local,
                                store = store,
                                onRead = {
                                    val hist = store.progress(local.id)
                                    val chIdx = if (hist != null) {
                                        local.chapters.indexOfFirst {
                                            it.id == hist.chapterId || it.index == hist.chapterIndex
                                        }.coerceAtLeast(0)
                                    } else 0
                                    val page = hist?.page ?: 1
                                    onOpenReader(ReaderLaunchConfig.offline(local, chIdx, page))
                                },
                                onOpenDetail = { onOpenAlbum(local.id) },
                                onRepair = {
                                    scope.launch {
                                        Toast.makeText(context, "正在校验并修复坏页…", Toast.LENGTH_SHORT).show()
                                        val rep = store.verifyAndRepairDownloadedAlbum(local.id)
                                        dialogMessage = "共检查 ${rep.total} 页：发现坏页 ${rep.broken} 页，成功补下 ${rep.repaired} 页，失败 ${rep.failed} 页。"
                                    }
                                },
                                onExportPdf = {
                                    scope.launch {
                                        Toast.makeText(context, "正在生成 PDF…", Toast.LENGTH_SHORT).show()
                                        runCatching {
                                            val files = local.chapters.flatMap { ch ->
                                                ch.files.map { rel -> store.localFile(local.id, rel) }
                                            }
                                            withContext(Dispatchers.IO) {
                                                OfflineExportHelper.exportAlbumToPdf(context, local.title, files)
                                            }
                                        }.onSuccess { pdfFile ->
                                            val uri = FileProvider.getUriForFile(
                                                context,
                                                "${context.packageName}.fileprovider",
                                                pdfFile
                                            )
                                            val intent = Intent(Intent.ACTION_SEND).apply {
                                                type = "application/pdf"
                                                putExtra(Intent.EXTRA_STREAM, uri)
                                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                            }
                                            context.startActivity(Intent.createChooser(intent, "分享 / 导出 PDF"))
                                        }.onFailure { err ->
                                            dialogMessage = "导出 PDF 失败：${err.message}"
                                        }
                                    }
                                },
                                onDelete = { store.deleteDownloadedAlbum(local.id) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DownloadedAlbumRow(
    local: DownloadedAlbum,
    store: LocalStore,
    onRead: () -> Unit,
    onOpenDetail: () -> Unit,
    onRepair: () -> Unit,
    onExportPdf: () -> Unit,
    onDelete: () -> Unit
) {
    val jm = LocalJMColors.current
    var sizeBytes by remember(local.id, local.totalImages) { mutableStateOf<Long?>(null) }
    var showMenu by remember { mutableStateOf(false) }

    LaunchedEffect(local.id, local.totalImages) {
        sizeBytes = store.downloadedAlbumSizeBytes(local.id)
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = jm.surface,
        border = BorderStroke(0.6.dp, jm.stroke),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onRead)
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CoverImageView(
                albumId = local.id,
                store = store,
                localFile = store.localCoverFile(local),
                modifier = Modifier
                    .width(58.dp)
                    .height(78.dp)
                    .clip(RoundedCornerShape(8.dp))
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = local.title,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = jm.text,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "${local.chapters.size} 话 · ${local.totalImages} 页" +
                        (sizeBytes?.let { " · ${formatBytes(it)}" } ?: ""),
                    fontSize = 12.sp,
                    color = jm.textDim
                )
            }
            Box {
                IconButton(onClick = { showMenu = true }) {
                    Icon(Icons.Rounded.MoreVert, contentDescription = "操作", tint = jm.textDim)
                }
                DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                    DropdownMenuItem(text = { Text("查看作品详情") }, onClick = { showMenu = false; onOpenDetail() })
                    DropdownMenuItem(text = { Text("校验并修复坏页") }, onClick = { showMenu = false; onRepair() })
                    DropdownMenuItem(text = { Text("导出 PDF 分享") }, onClick = { showMenu = false; onExportPdf() })
                    DropdownMenuItem(text = { Text("删除离线文件") }, onClick = { showMenu = false; onDelete() })
                }
            }
        }
    }
}

@Composable
private fun EmptyLibraryView(text: String) {
    val jm = LocalJMColors.current
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(text, fontSize = 14.sp, color = jm.textDim)
    }
}
