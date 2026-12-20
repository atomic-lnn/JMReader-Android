package com.jmreader.android.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Splitscreen
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.jmreader.android.core.BookDisplay
import com.jmreader.android.core.ImageScaleMode
import com.jmreader.android.core.ImageSizingHelper
import com.jmreader.android.core.LocalStore
import com.jmreader.android.core.PageSpacingMode
import com.jmreader.android.core.PhotoDetail
import com.jmreader.android.core.ReaderLaunchConfig
import com.jmreader.android.core.ReaderMode
import com.jmreader.android.core.ReadingProgress
import com.jmreader.android.ui.components.LiquidGlassBox
import com.jmreader.android.ui.theme.JMColors
import com.jmreader.android.ui.theme.LocalJMColors
import com.jmreader.android.ui.theme.jmColorsFor
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.haze
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

private data class DisplayPageGroup(val pages: List<Int>) {
    val id: Int get() = pages[0]
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderScreen(
    config: ReaderLaunchConfig,
    store: LocalStore,
    onClose: () -> Unit
) {
    val systemJm = LocalJMColors.current
    val settings by store.settings.collectAsState()
    val bookmarks by store.bookmarks.collectAsState()
    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()

    var chapterIndex by remember {
        mutableIntStateOf(config.chapterIndex.coerceIn(0, (config.chapters.size - 1).coerceAtLeast(0)))
    }
    var currentPage by remember { mutableIntStateOf(config.initialPage.coerceAtLeast(1)) }
    var totalPages by remember { mutableIntStateOf(0) }
    var photoDetail by remember { mutableStateOf<PhotoDetail?>(null) }
    var localFiles by remember { mutableStateOf<List<File>>(emptyList()) }

    val loadedImages = remember { mutableStateMapOf<Int, Bitmap>() }
    val pageAspectRatios = remember { mutableStateMapOf<Int, Float>() }
    val pagePixelSizes = remember { mutableStateMapOf<Int, IntSize>() }
    var failedPages by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var inFlightPages by remember { mutableStateOf<Set<Int>>(emptySet()) }
    val pageJobs = remember { mutableMapOf<Int, Job>() }

    val stitchedCache = remember { mutableStateMapOf<String, Bitmap>() }
    val spreadCache = remember { mutableStateMapOf<String, Bitmap>() }

    val bookPref = remember(config.albumId) { store.bookDisplay(config.albumId) }
    var readMode by remember { mutableStateOf(bookPref?.mode ?: settings.readerMode) }
    var scaleMode by remember { mutableStateOf(bookPref?.scale ?: settings.imageScaleMode) }
    var pageSpacing by remember { mutableStateOf(bookPref?.spacing ?: settings.pageSpacing) }
    var widthPercent by remember { mutableIntStateOf(bookPref?.width ?: settings.readerWidthPercent) }
    var autoStitchSlices by remember { mutableStateOf(settings.autoStitchSlices) }
    var keepAwake by remember { mutableStateOf(settings.keepScreenAwake) }
    var dimInDark by remember { mutableStateOf(settings.dimImagesInDarkMode) }

    LaunchedEffect(readMode, scaleMode, pageSpacing, widthPercent) {
        val matchesGlobal = readMode == settings.readerMode &&
            scaleMode == settings.imageScaleMode &&
            pageSpacing == settings.pageSpacing &&
            widthPercent == settings.readerWidthPercent
        store.setBookDisplay(
            config.albumId,
            if (matchesGlobal) null else BookDisplay(readMode, scaleMode, pageSpacing, widthPercent)
        )
    }

    var showBars by remember { mutableStateOf(true) }
    var showDisplayPanel by remember { mutableStateOf(false) }
    var showChapterSheet by remember { mutableStateOf(false) }

    BackHandler(enabled = showDisplayPanel) {
        showDisplayPanel = false
    }
    var drawerTab by remember { mutableIntStateOf(0) }
    var dismissedSliceHint by remember { mutableStateOf(false) }
    var doublePageZoomed by remember { mutableStateOf(false) }

    var isLoadingChapter by remember { mutableStateOf(true) }
    var chapterError by remember { mutableStateOf<String?>(null) }
    var chapterGen by remember { mutableIntStateOf(0) }
    var pendingScrollTarget by remember { mutableStateOf<Int?>(null) }

    var availableImageDomains by remember { mutableStateOf<List<String>>(emptyList()) }
    var selectedImageDomain by remember { mutableStateOf("") }

    val barColors: JMColors = remember(readMode, systemJm) {
        if (readMode == ReaderMode.SCROLL) systemJm else jmColorsFor(isDark = true)
    }

    // Immersive bars & keep screen awake
    DisposableEffect(showBars, keepAwake) {
        val activity = context.findActivity()
        val window = activity?.window
        if (window != null) {
            val controller = WindowCompat.getInsetsController(window, view)
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (showBars) {
                controller.show(WindowInsetsCompat.Type.systemBars())
            } else {
                controller.hide(WindowInsetsCompat.Type.systemBars())
            }
            if (keepAwake) {
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
        onDispose {
            if (window != null) {
                WindowCompat.getInsetsController(window, view).show(WindowInsetsCompat.Type.systemBars())
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }

    fun saveCurrentProgress() {
        if (totalPages <= 0 || chapterIndex >= config.chapters.size) return
        val ch = config.chapters[chapterIndex]
        var chapterTotal = config.chapters.size
        if (config.localAlbum != null) {
            store.progress(config.albumId)?.let { chapterTotal = max(chapterTotal, it.chapterTotal) }
        }
        chapterTotal = max(chapterTotal, ch.index)
        store.saveProgress(
            ReadingProgress(
                id = config.albumId,
                title = config.title,
                chapterIndex = ch.index,
                chapterId = ch.id,
                chapterTitle = ch.title,
                chapterTotal = chapterTotal,
                page = currentPage,
                count = totalPages,
                updated = System.currentTimeMillis() / 1000.0,
                isLocal = config.localAlbum != null
            )
        )
    }

    fun loadPage(pageNum: Int, force: Boolean, forceRefresh: Boolean = false) {
        if (pageNum < 1 || pageNum > totalPages) return
        if (!force && (loadedImages.containsKey(pageNum) || inFlightPages.contains(pageNum))) return
        if (force) {
            pageJobs.remove(pageNum)?.cancel()
        }
        inFlightPages = inFlightPages + pageNum
        val gen = chapterGen

        if (localFiles.isNotEmpty()) {
            val file = localFiles[pageNum - 1]
            pageJobs[pageNum] = scope.launch {
                val bmp = withContext(Dispatchers.Default) {
                    runCatching {
                        val bytes = file.readBytes()
                        ImageSizingHelper.decode(bytes, 4096)
                    }.getOrNull()
                }
                if (gen != chapterGen) return@launch
                pageJobs.remove(pageNum)
                inFlightPages = inFlightPages - pageNum
                if (bmp != null) {
                    if (bmp.width > 0) {
                        pageAspectRatios[pageNum] = bmp.height.toFloat() / bmp.width.toFloat()
                        pagePixelSizes[pageNum] = IntSize(bmp.width, bmp.height)
                    }
                    loadedImages[pageNum] = bmp
                    failedPages = failedPages - pageNum
                } else {
                    failedPages = failedPages + pageNum
                }
            }
            return
        }

        val photo = photoDetail
        if (photo == null || pageNum - 1 >= photo.imageNames.size) {
            inFlightPages = inFlightPages - pageNum
            return
        }
        val imgName = photo.imageNames[pageNum - 1]
        pageJobs[pageNum] = scope.launch {
            val bmp = runCatching {
                val bytes = store.api.fetchPageData(photo.id, imgName, photo.scrambleId, forceRefresh)
                withContext(Dispatchers.Default) {
                    ImageSizingHelper.decode(bytes, 4096)
                }
            }.getOrNull()
            if (gen != chapterGen) return@launch
            pageJobs.remove(pageNum)
            inFlightPages = inFlightPages - pageNum
            if (bmp != null) {
                if (bmp.width > 0) {
                    pageAspectRatios[pageNum] = bmp.height.toFloat() / bmp.width.toFloat()
                    pagePixelSizes[pageNum] = IntSize(bmp.width, bmp.height)
                }
                loadedImages[pageNum] = bmp
                failedPages = failedPages - pageNum
            } else {
                failedPages = failedPages + pageNum
            }
        }
    }

    fun loadWindow(center: Int) {
        if (totalPages <= 0) return
        val preload = settings.preloadPages.coerceAtLeast(1)
        val minAhead = if (readMode == ReaderMode.DOUBLE) 4 else 2
        val ahead = (center + max(preload + 1, minAhead)).coerceAtMost(totalPages)
        val behind = (center - 2).coerceAtLeast(1)
        for (p in behind..ahead) {
            loadPage(p, force = false)
        }
        val lo = (center - 6).coerceAtLeast(1)
        val hi = (center + 6).coerceAtMost(totalPages)
        loadedImages.keys.toList().filter { it < lo || it > hi }.forEach { loadedImages.remove(it) }
        pageJobs.keys.toList().filter { it < lo || it > hi }.forEach { k ->
            pageJobs.remove(k)?.cancel()
            inFlightPages = inFlightPages - k
        }
    }

    suspend fun openChapter(index: Int, targetPage: Int) {
        if (index !in config.chapters.indices) return
        if (totalPages > 0) saveCurrentProgress()
        chapterGen++
        val gen = chapterGen
        pageJobs.values.forEach { it.cancel() }
        pageJobs.clear()
        chapterIndex = index
        currentPage = targetPage.coerceAtLeast(1)
        totalPages = 0
        photoDetail = null
        localFiles = emptyList()
        loadedImages.clear()
        pageAspectRatios.clear()
        pagePixelSizes.clear()
        failedPages = emptySet()
        inFlightPages = emptySet()
        spreadCache.clear()
        stitchedCache.clear()
        dismissedSliceHint = false
        doublePageZoomed = false
        pendingScrollTarget = null
        chapterError = null
        isLoadingChapter = true

        val local = config.localAlbum
        if (local != null) {
            if (index >= local.chapters.size) {
                chapterError = "离线文件中找不到该章节"
                isLoadingChapter = false
                return
            }
            val ch = local.chapters[index]
            localFiles = ch.files.map { store.localFile(local.id, it) }
            totalPages = localFiles.size
            currentPage = targetPage.coerceIn(1, totalPages.coerceAtLeast(1))
            pendingScrollTarget = if (currentPage > 1) currentPage else null
            isLoadingChapter = false
            loadWindow(currentPage)
            return
        }

        val ch = config.chapters[index]
        try {
            val detail = store.api.chapter(ch.id)
            if (gen != chapterGen) return
            photoDetail = detail
            totalPages = detail.imageNames.size
            currentPage = targetPage.coerceIn(1, totalPages.coerceAtLeast(1))
            pendingScrollTarget = if (currentPage > 1) currentPage else null
            isLoadingChapter = false
            loadWindow(currentPage)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (gen != chapterGen) return
            chapterError = e.message ?: "加载章节失败"
            isLoadingChapter = false
        }
    }

    LaunchedEffect(Unit) {
        availableImageDomains = store.api.currentImageDomains()
        selectedImageDomain = store.api.currentPreferredImageDomain() ?: availableImageDomains.firstOrNull().orEmpty()
        openChapter(chapterIndex, currentPage)
    }

    DisposableEffect(Unit) {
        onDispose {
            pageJobs.values.forEach { it.cancel() }
            pageJobs.clear()
            saveCurrentProgress()
            store.flushSave()
            kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
                store.trimCacheIfNeeded(protectedPhotoId = null)
            }
        }
    }

    fun isAttachableSlice(pageNum: Int, basePage: Int): Boolean {
        if (!autoStitchSlices) return false
        val baseSize = pagePixelSizes[basePage] ?: return false
        val sliceSize = pagePixelSizes[pageNum] ?: return false
        if (baseSize.width <= 0 || baseSize.height <= 0 || sliceSize.width <= 0 || sliceSize.height <= 0) return false
        val baseRatio = baseSize.height.toFloat() / baseSize.width.toFloat()
        val sliceRatio = sliceSize.height.toFloat() / sliceSize.width.toFloat()
        val maxW = max(baseSize.width, sliceSize.width).toFloat()
        val widthDiff = abs(baseSize.width - sliceSize.width).toFloat()
        return baseRatio >= 0.87f && sliceRatio < 0.45f && widthDiff <= max(20f, maxW * 0.08f)
    }

    fun stitchedPageRun(startPage: Int): List<Int> {
        val run = mutableListOf(startPage)
        if (!autoStitchSlices) return run
        val baseSize = pagePixelSizes[startPage] ?: return run
        if (baseSize.width <= 0) return run
        var combinedRatio = baseSize.height.toFloat() / baseSize.width.toFloat()
        var next = startPage + 1
        while (next <= totalPages && run.size < 3 && isAttachableSlice(next, startPage)) {
            val nextSize = pagePixelSizes[next] ?: break
            if (nextSize.width <= 0) break
            val nextRatio = nextSize.height.toFloat() / nextSize.width.toFloat()
            if (combinedRatio + nextRatio > 2.6f) break
            run.add(next)
            combinedRatio += nextRatio
            next++
        }
        return run
    }

    val displayGroups: List<DisplayPageGroup> = remember(totalPages, autoStitchSlices, readMode, pagePixelSizes.toMap()) {
        val count = totalPages.coerceAtLeast(1)
        if (!autoStitchSlices || readMode == ReaderMode.SCROLL) {
            (1..count).map { DisplayPageGroup(listOf(it)) }
        } else {
            val out = mutableListOf<DisplayPageGroup>()
            var p = 1
            while (p <= count) {
                val run = stitchedPageRun(p)
                out.add(DisplayPageGroup(run))
                p += run.size
            }
            out
        }
    }

    val hasDetectedThinSlices by remember(readMode, currentPage, pagePixelSizes.toMap()) {
        derivedStateOf {
            if (readMode == ReaderMode.SCROLL) return@derivedStateOf false
            var thinCount = 0
            for (sz in pagePixelSizes.values) {
                if (sz.width > 0 && sz.height.toFloat() / sz.width.toFloat() < 0.45f) {
                    thinCount++
                    if (thinCount >= 2) return@derivedStateOf true
                }
            }
            val cur = pagePixelSizes[currentPage]
            cur != null && cur.width > 0 && cur.height.toFloat() / cur.width.toFloat() < 0.45f
        }
    }

    fun stitchKey(pages: List<Int>): String = "$chapterGen-${pages.joinToString("+")}"

    fun storeStitchedImage(bmp: Bitmap, key: String) {
        if (stitchedCache.size > 14) stitchedCache.clear()
        stitchedCache[key] = bmp
    }

    fun toggleBars() {
        if (showBars) showDisplayPanel = false
        showBars = !showBars
    }

    fun advanceDoubleGroup(fromIdx: Int, delta: Int, groups: List<DisplayPageGroup>) {
        if (delta > 0) {
            val nextIdx = fromIdx + delta
            if (nextIdx < groups.size) {
                val nextPage = groups[nextIdx].id
                currentPage = nextPage
                loadWindow(nextPage)
                saveCurrentProgress()
            } else if (chapterIndex + 1 < config.chapters.size) {
                scope.launch { openChapter(chapterIndex + 1, 1) }
            }
        } else {
            if (fromIdx > 0) {
                val targetIdx = (fromIdx + delta).coerceAtLeast(0)
                val nextPage = groups[targetIdx].id
                currentPage = nextPage
                loadWindow(nextPage)
                saveCurrentProgress()
            } else if (chapterIndex > 0) {
                scope.launch { openChapter(chapterIndex - 1, Int.MAX_VALUE) }
            }
        }
    }

    val readerHazeState = remember { HazeState() }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(barColors.background)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .haze(state = readerHazeState)
        ) {
            when {
            isLoadingChapter -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = barColors.text)
                        Spacer(Modifier.height(10.dp))
                        Text("正在加载章节…", fontSize = 13.5.sp, color = barColors.textDim)
                    }
                }
            }

            chapterError != null -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(28.dp)
                    ) {
                        Icon(Icons.Rounded.Warning, contentDescription = null, tint = Color(0xFFFF9800), modifier = Modifier.size(38.dp))
                        Spacer(Modifier.height(10.dp))
                        Text("章节加载失败", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = barColors.text)
                        Spacer(Modifier.height(6.dp))
                        Text(chapterError ?: "", fontSize = 12.5.sp, color = barColors.textDim, textAlign = TextAlign.Center)
                        Spacer(Modifier.height(16.dp))
                        Button(
                            onClick = { scope.launch { openChapter(chapterIndex, currentPage) } },
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(containerColor = barColors.accent, contentColor = barColors.accentForeground)
                        ) { Text("重试") }
                    }
                }
            }

            totalPages == 0 -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("本章节暂无图片", fontSize = 14.sp, color = barColors.textDim)
                }
            }

            else -> {
                when (readMode) {
                    ReaderMode.SCROLL -> {
                        val listState = rememberLazyListState()
                        var scrollZoom by remember { mutableFloatStateOf(1f) }
                        var scrollPanX by remember { mutableFloatStateOf(0f) }

                        LaunchedEffect(pendingScrollTarget, chapterGen) {
                            val t = pendingScrollTarget ?: return@LaunchedEffect
                            listState.scrollToItem((t - 1).coerceIn(0, (totalPages - 1).coerceAtLeast(0)))
                            pendingScrollTarget = null
                        }

                        val firstVisible by remember {
                            derivedStateOf { (listState.firstVisibleItemIndex + 1).coerceIn(1, totalPages.coerceAtLeast(1)) }
                        }
                        LaunchedEffect(firstVisible) {
                            if (pendingScrollTarget == null && currentPage != firstVisible) {
                                currentPage = firstVisible
                                saveCurrentProgress()
                            }
                            loadWindow(firstVisible)
                        }

                        BoxWithConstraints(
                            modifier = Modifier
                                .fillMaxSize()
                                .pointerInput(widthPercent) {
                                    detectTapGestures(
                                        onDoubleTap = {
                                            if (scrollZoom > 1.08f) {
                                                scrollZoom = 1f
                                                scrollPanX = 0f
                                            } else {
                                                scrollZoom = 1.85f
                                            }
                                        },
                                        onTap = { toggleBars() }
                                    )
                                }
                                .pointerInput(widthPercent) {
                                    awaitEachGesture {
                                        awaitFirstDown(requireUnconsumed = false)
                                        do {
                                            val event = awaitPointerEvent()
                                            val pressed = event.changes.count { it.pressed }
                                            if (pressed >= 2) {
                                                val z = event.calculateZoom()
                                                if (z != 1f) {
                                                    scrollZoom = (scrollZoom * z).coerceIn(1f, 3.2f)
                                                    if (scrollZoom <= 1.03f) scrollPanX = 0f
                                                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                                                }
                                            } else if (scrollZoom > 1.05f) {
                                                val pan = event.calculatePan()
                                                if (abs(pan.x) > abs(pan.y) * 0.8f && abs(pan.x) > 0.5f) {
                                                    val maxPan = (size.width * (widthPercent / 100f) * scrollZoom - size.width).coerceAtLeast(0f) * 0.5f
                                                    scrollPanX = (scrollPanX + pan.x).coerceIn(-maxPan, maxPan)
                                                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                                                }
                                            }
                                        } while (event.changes.any { it.pressed })
                                    }
                                }
                        ) {
                            val pageWidthFraction = widthPercent.coerceIn(60, 100) / 100f
                            LazyColumn(
                                state = listState,
                                verticalArrangement = Arrangement.spacedBy(pageSpacing.dp.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer {
                                        scaleX = scrollZoom
                                        scaleY = scrollZoom
                                        translationX = scrollPanX
                                    }
                            ) {
                                items((1..totalPages).toList(), key = { "$chapterGen-$it" }) { pageNum ->
                                    val bmp = loadedImages[pageNum]
                                    val ratio = pageAspectRatios[pageNum] ?: 1.42f
                                    LaunchedEffect(pageNum) { loadWindow(pageNum) }
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth(pageWidthFraction)
                                            .then(
                                                if (bmp != null && bmp.width > 0) {
                                                    Modifier.aspectRatio(bmp.width.toFloat() / bmp.height.toFloat())
                                                } else {
                                                    Modifier.aspectRatio(1f / ratio)
                                                }
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        when {
                                            bmp != null -> {
                                                Image(
                                                    bitmap = bmp.asImageBitmap(),
                                                    contentDescription = null,
                                                    contentScale = ContentScale.FillWidth,
                                                    modifier = Modifier.fillMaxSize()
                                                )
                                            }
                                            failedPages.contains(pageNum) -> {
                                                RetryPageBox(pageNum, barColors) {
                                                    loadPage(pageNum, force = true, forceRefresh = true)
                                                }
                                            }
                                            else -> {
                                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                                    CircularProgressIndicator(modifier = Modifier.size(22.dp), color = barColors.textDim)
                                                    Spacer(Modifier.height(6.dp))
                                                    Text("第 $pageNum 页", fontSize = 12.sp, color = barColors.textDim)
                                                }
                                            }
                                        }
                                    }
                                }

                                item {
                                    ChapterEndCard(
                                        hasNext = chapterIndex + 1 < config.chapters.size,
                                        colors = barColors,
                                        onNextChapter = { scope.launch { openChapter(chapterIndex + 1, 1) } },
                                        onCloseReader = { saveCurrentProgress(); onClose() }
                                    )
                                }
                            }
                        }
                    }

                    ReaderMode.SINGLE -> {
                        val currentGroupIdx = displayGroups.indexOfFirst { it.pages.contains(currentPage) }.coerceAtLeast(0)
                        val pagerState = rememberPagerState(
                            initialPage = currentGroupIdx,
                            pageCount = { displayGroups.size }
                        )

                        LaunchedEffect(pagerState.currentPage, displayGroups) {
                            val grp = displayGroups.getOrNull(pagerState.currentPage) ?: return@LaunchedEffect
                            if (!grp.pages.contains(currentPage)) {
                                currentPage = grp.id
                            }
                            loadWindow(grp.id)
                            saveCurrentProgress()
                        }

                        LaunchedEffect(currentPage, displayGroups) {
                            val idx = displayGroups.indexOfFirst { it.pages.contains(currentPage) }
                            if (idx >= 0 && idx != pagerState.currentPage) {
                                pagerState.scrollToPage(idx)
                            }
                        }

                        HorizontalPager(
                            state = pagerState,
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black)
                        ) { pageIdx ->
                            val grp = displayGroups[pageIdx]
                            val startPage = grp.id
                            val sKey = stitchKey(grp.pages)
                            val isMulti = grp.pages.size > 1
                            val allReady = isMulti && grp.pages.all { loadedImages.containsKey(it) }
                            val displayBmp = if (isMulti) {
                                stitchedCache[sKey] ?: loadedImages[startPage]
                            } else {
                                loadedImages[startPage]
                            }

                            LaunchedEffect(startPage) { loadWindow(startPage) }
                            LaunchedEffect(allReady, sKey) {
                                if (allReady && !stitchedCache.containsKey(sKey)) {
                                    val imgs = grp.pages.mapNotNull { loadedImages[it] }
                                    if (imgs.size == grp.pages.size) {
                                        val stitched = withContext(Dispatchers.Default) {
                                            ImageSizingHelper.stitchVertically(imgs)
                                        }
                                        if (sKey.startsWith("$chapterGen-")) {
                                            storeStitchedImage(stitched, sKey)
                                        }
                                    }
                                }
                            }

                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(Color.Black),
                                contentAlignment = Alignment.Center
                            ) {
                                when {
                                    displayBmp != null -> {
                                        ZoomableBitmapBox(
                                            bitmap = displayBmp,
                                            scaleMode = scaleMode,
                                            widthPercent = widthPercent,
                                            onSingleTap = { toggleBars() }
                                        )
                                    }
                                    failedPages.contains(startPage) -> {
                                        RetryPageBox(startPage, barColors) {
                                            loadPage(startPage, force = true, forceRefresh = true)
                                        }
                                    }
                                    else -> {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            CircularProgressIndicator(color = Color.White)
                                            Spacer(Modifier.height(8.dp))
                                            Text("第 $startPage 页", fontSize = 12.5.sp, color = Color.White.copy(alpha = 0.75f))
                                        }
                                    }
                                }
                            }
                        }
                    }

                    ReaderMode.DOUBLE -> {
                        val curIdx = displayGroups.indexOfFirst { it.pages.contains(currentPage) }.coerceAtLeast(0)
                        val curGroup = displayGroups.getOrNull(curIdx) ?: DisplayPageGroup(listOf(currentPage))
                        val curStart = curGroup.id
                        val curStitchKey = stitchKey(curGroup.pages)
                        val curMulti = curGroup.pages.size > 1
                        val curAllReady = curGroup.pages.all { loadedImages.containsKey(it) }
                        val curResolved = if (curMulti) stitchedCache[curStitchKey] ?: loadedImages[curStart] else loadedImages[curStart]

                        val nextGroup = displayGroups.getOrNull(curIdx + 1)
                        val nextMulti = (nextGroup?.pages?.size ?: 0) > 1
                        val nextStitchKey = nextGroup?.let { stitchKey(it.pages) }.orEmpty()
                        val nextAllReady = nextGroup?.pages?.all { loadedImages.containsKey(it) } ?: false
                        val nextResolved = nextGroup?.let { grp ->
                            if (nextMulti) stitchedCache[nextStitchKey] ?: loadedImages[grp.id] else loadedImages[grp.id]
                        }

                        LaunchedEffect(curStart) { loadWindow(curStart) }

                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black),
                            contentAlignment = Alignment.Center
                        ) {
                            when {
                                curResolved != null -> {
                                    val isWide = ImageSizingHelper.isWideSpread(curResolved)
                                    val isTall = curResolved.width > 0 && curResolved.height.toFloat() / curResolved.width.toFloat() > 2.4f
                                    val isThin = !autoStitchSlices && ImageSizingHelper.isThinSlice(curResolved)
                                    val singleOnly = isWide || isTall || isThin

                                    val validNext = if (!singleOnly) nextResolved else null
                                    val wantsSpread = validNext?.let { nxt ->
                                        val nTall = nxt.width > 0 && nxt.height.toFloat() / nxt.width.toFloat() > 2.4f
                                        val nThin = !autoStitchSlices && ImageSizingHelper.isThinSlice(nxt)
                                        !ImageSizingHelper.isWideSpread(nxt) && !nTall && !nThin
                                    } ?: false

                                    val spreadKey = "$curStitchKey|$nextStitchKey"
                                    val spreadTaskKey = "$spreadKey|${if (curAllReady) 1 else 0}|${if (nextAllReady) 1 else 0}|${if (wantsSpread) 1 else 0}"
                                    val displayBmp = if (wantsSpread) spreadCache[spreadKey] ?: curResolved else curResolved

                                    LaunchedEffect(spreadTaskKey) {
                                        var rightBmp = curResolved
                                        if (curMulti && curAllReady) {
                                            rightBmp = stitchedCache[curStitchKey] ?: run {
                                                val imgs = curGroup.pages.mapNotNull { loadedImages[it] }
                                                if (imgs.size == curGroup.pages.size) {
                                                    val stitched = withContext(Dispatchers.Default) {
                                                        ImageSizingHelper.stitchVertically(imgs)
                                                    }
                                                    if (curStitchKey.startsWith("$chapterGen-")) {
                                                        storeStitchedImage(stitched, curStitchKey)
                                                    }
                                                    stitched
                                                } else rightBmp
                                            }
                                        }
                                        if (!wantsSpread || nextGroup == null) return@LaunchedEffect
                                        var leftBmp = validNext
                                        if (nextMulti && nextAllReady) {
                                            leftBmp = stitchedCache[nextStitchKey] ?: run {
                                                val imgs = nextGroup.pages.mapNotNull { loadedImages[it] }
                                                if (imgs.size == nextGroup.pages.size) {
                                                    val stitched = withContext(Dispatchers.Default) {
                                                        ImageSizingHelper.stitchVertically(imgs)
                                                    }
                                                    if (nextStitchKey.startsWith("$chapterGen-")) {
                                                        storeStitchedImage(stitched, nextStitchKey)
                                                    }
                                                    stitched
                                                } else leftBmp
                                            }
                                        }
                                        if (leftBmp != null && !spreadCache.containsKey(spreadKey)) {
                                            val composed = withContext(Dispatchers.Default) {
                                                ImageSizingHelper.composeSpread(leftBmp, rightBmp)
                                            }
                                            if (spreadKey.startsWith("$chapterGen-")) {
                                                spreadCache.clear()
                                                spreadCache[spreadKey] = composed
                                            }
                                        }
                                    }

                                    var dragAccum by remember(curStart) { mutableFloatStateOf(0f) }
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .pointerInput(curIdx, doublePageZoomed, wantsSpread) {
                                                detectHorizontalDragGestures(
                                                    onDragStart = { dragAccum = 0f },
                                                    onHorizontalDrag = { _, dragAmount -> dragAccum += dragAmount },
                                                    onDragEnd = {
                                                        if (!doublePageZoomed) {
                                                            if (dragAccum > 110f) {
                                                                advanceDoubleGroup(curIdx, if (wantsSpread) 2 else 1, displayGroups)
                                                            } else if (dragAccum < -110f) {
                                                                val prevGrp = displayGroups.getOrNull(curIdx - 1)
                                                                val prevBmp = prevGrp?.let {
                                                                    val pk = stitchKey(it.pages)
                                                                    stitchedCache[pk] ?: loadedImages[it.id]
                                                                }
                                                                val prevSingle = prevBmp?.let { img ->
                                                                    val pTall = img.width > 0 && img.height.toFloat() / img.width.toFloat() > 2.4f
                                                                    val pThin = !autoStitchSlices && ImageSizingHelper.isThinSlice(img)
                                                                    ImageSizingHelper.isWideSpread(img) || pTall || pThin
                                                                } ?: false
                                                                advanceDoubleGroup(curIdx, if (prevSingle) -1 else -2, displayGroups)
                                                            }
                                                        }
                                                    }
                                                )
                                            }
                                    ) {
                                        ZoomableBitmapBox(
                                            bitmap = displayBmp,
                                            scaleMode = if (scaleMode == ImageScaleMode.FIT_WIDTH) ImageScaleMode.FIT_SCREEN else scaleMode,
                                            widthPercent = widthPercent,
                                            onSingleTap = { toggleBars() },
                                            onZoomChanged = { doublePageZoomed = it }
                                        )
                                    }
                                }

                                failedPages.contains(curStart) -> {
                                    RetryPageBox(curStart, barColors) {
                                        loadPage(curStart, force = true, forceRefresh = true)
                                    }
                                }

                                else -> {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        CircularProgressIndicator(color = Color.White)
                                        Spacer(Modifier.height(8.dp))
                                        Text("第 $curStart 页", fontSize = 12.5.sp, color = Color.White.copy(alpha = 0.75f))
                                    }
                                }
                            }
                        }
                    }
                }

                if (systemJm.isDark && dimInDark) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.24f))
                    )
                }
            }
        }
        }

        // Top & Bottom Bars Overlay（悬浮圆角液态玻璃顶底栏）
        Column(modifier = Modifier.fillMaxSize()) {
            AnimatedVisibility(
                visible = showBars,
                enter = fadeIn() + slideInVertically { -it },
                exit = fadeOut() + slideOutVertically { -it }
            ) {
                LiquidGlassBox(
                    shape = RoundedCornerShape(24.dp),
                    hazeState = readerHazeState,
                    colors = barColors,
                    shadowElevation = 12.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { saveCurrentProgress(); onClose() }) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回", tint = barColors.text)
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = config.title,
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = barColors.text,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (chapterIndex < config.chapters.size) {
                                Text(
                                    text = config.chapters[chapterIndex].title,
                                    fontSize = 11.5.sp,
                                    color = barColors.textDim,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        if (chapterIndex < config.chapters.size) {
                            val ch = config.chapters[chapterIndex]
                            val bookmarked = remember(bookmarks, config.albumId, ch.id, currentPage) {
                                store.isBookmarked(config.albumId, ch.id, currentPage)
                            }
                            IconButton(onClick = {
                                store.toggleBookmark(
                                    albumId = config.albumId,
                                    albumTitle = config.title,
                                    chapterId = ch.id,
                                    chapterIndex = ch.index,
                                    chapterTitle = ch.title,
                                    page = currentPage
                                )
                            }) {
                                Icon(
                                    imageVector = if (bookmarked) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                                    contentDescription = "书签",
                                    tint = if (bookmarked) barColors.starAccent else barColors.text
                                )
                            }
                        }
                    }
                }
            }

            if (hasDetectedThinSlices && !dismissedSliceHint) {
                SliceHintBanner(
                    autoStitchSlices = autoStitchSlices,
                    colors = barColors,
                    onSwitchToScroll = {
                        pendingScrollTarget = if (currentPage > 1) currentPage else null
                        pageSpacing = PageSpacingMode.SEAMLESS
                        readMode = ReaderMode.SCROLL
                        dismissedSliceHint = true
                        store.updateSettings {
                            it.copy(readerMode = ReaderMode.SCROLL, pageSpacing = PageSpacingMode.SEAMLESS)
                        }
                        loadWindow(currentPage)
                    },
                    onDismiss = { dismissedSliceHint = true },
                    modifier = Modifier
                        .let { if (!showBars) it.statusBarsPadding() else it }
                        .padding(top = 10.dp)
                )
            }

            Spacer(Modifier.weight(1f))

            AnimatedVisibility(
                visible = showBars && showDisplayPanel,
                enter = fadeIn() + slideInVertically { it / 2 },
                exit = fadeOut() + slideOutVertically { it / 2 }
            ) {
                LiquidGlassBox(
                    shape = RoundedCornerShape(24.dp),
                    hazeState = readerHazeState,
                    colors = barColors,
                    shadowElevation = 12.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("阅读模式", fontSize = 12.sp, color = barColors.textDim)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                ReaderMode.entries.forEach { mode ->
                                    ReaderPillButton(
                                        label = mode.title,
                                        active = readMode == mode,
                                        colors = barColors,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        pendingScrollTarget = if (currentPage > 1) currentPage else null
                                        readMode = mode
                                        store.updateSettings { it.copy(readerMode = mode) }
                                        loadWindow(currentPage)
                                    }
                                }
                            }
                        }

                        if (readMode != ReaderMode.SCROLL) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("图片大小适配", fontSize = 12.sp, color = barColors.textDim)
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    ImageScaleMode.entries.forEach { mode ->
                                        ReaderPillButton(
                                            label = mode.title,
                                            active = scaleMode == mode,
                                            colors = barColors,
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            scaleMode = mode
                                            store.updateSettings { it.copy(imageScaleMode = mode) }
                                        }
                                    }
                                }
                            }

                            ReaderPillButton(
                                label = if (autoStitchSlices) "切片自动拼合：开" else "切片自动拼合：关",
                                active = autoStitchSlices,
                                colors = barColors,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                autoStitchSlices = !autoStitchSlices
                                spreadCache.clear()
                                store.updateSettings { it.copy(autoStitchSlices = autoStitchSlices) }
                            }
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("页间留白（条漫推荐无缝）", fontSize = 12.sp, color = barColors.textDim)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    PageSpacingMode.entries.forEach { sp ->
                                        ReaderPillButton(
                                            label = sp.title,
                                            active = pageSpacing == sp,
                                            colors = barColors,
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            pageSpacing = sp
                                            store.updateSettings { it.copy(pageSpacing = sp) }
                                        }
                                    }
                                }
                            }
                        }

                        Column {
                            Row(modifier = Modifier.fillMaxWidth()) {
                                Text("画面宽度占比", fontSize = 12.sp, color = barColors.textDim, modifier = Modifier.weight(1f))
                                Text("$widthPercent%", fontSize = 12.sp, color = barColors.text)
                            }
                            Slider(
                                value = widthPercent.toFloat(),
                                onValueChange = { raw ->
                                    val snapped = ((raw / 5f).roundToInt() * 5).coerceIn(60, 100)
                                    if (snapped != widthPercent) {
                                        widthPercent = snapped
                                        store.updateSettings { it.copy(readerWidthPercent = snapped) }
                                    }
                                },
                                valueRange = 60f..100f,
                                steps = 7,
                                colors = SliderDefaults.colors(
                                    thumbColor = barColors.accent,
                                    activeTrackColor = barColors.accent
                                )
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ReaderPillButton(
                                label = if (keepAwake) "屏幕常亮：开" else "屏幕常亮：关",
                                active = keepAwake,
                                colors = barColors,
                                modifier = Modifier.weight(1f)
                            ) {
                                keepAwake = !keepAwake
                                store.updateSettings { it.copy(keepScreenAwake = keepAwake) }
                            }
                            ReaderPillButton(
                                label = if (dimInDark) "深色压暗：开" else "深色压暗：关",
                                active = dimInDark,
                                colors = barColors,
                                modifier = Modifier.weight(1f)
                            ) {
                                dimInDark = !dimInDark
                                store.updateSettings { it.copy(dimImagesInDarkMode = dimInDark) }
                            }
                        }

                        if (config.localAlbum == null && availableImageDomains.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("图床分流（切线即刻重试）", fontSize = 12.sp, color = barColors.textDim)
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    availableImageDomains.forEachIndexed { idx, domain ->
                                        val active = domain == selectedImageDomain
                                        ReaderPillButton(
                                            label = "线路 ${idx + 1}",
                                            active = active,
                                            colors = barColors,
                                            modifier = Modifier.width(68.dp)
                                        ) {
                                            selectedImageDomain = domain
                                            scope.launch {
                                                store.api.selectImageDomain(domain)
                                                val retries = failedPages.toList()
                                                failedPages = emptySet()
                                                if (!loadedImages.containsKey(currentPage)) {
                                                    loadPage(currentPage, force = true, forceRefresh = true)
                                                }
                                                retries.filter { it != currentPage }.forEach {
                                                    loadPage(it, force = true, forceRefresh = true)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = showBars,
                enter = fadeIn() + slideInVertically { it },
                exit = fadeOut() + slideOutVertically { it }
            ) {
                LiquidGlassBox(
                    shape = RoundedCornerShape(24.dp),
                    hazeState = readerHazeState,
                    colors = barColors,
                    shadowElevation = 14.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                enabled = chapterIndex > 0,
                                onClick = { scope.launch { openChapter(chapterIndex - 1, 1) } },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.ChevronLeft,
                                    contentDescription = "上一话",
                                    tint = if (chapterIndex > 0) barColors.text else barColors.textDim.copy(alpha = 0.4f)
                                )
                            }
                            Text(
                                text = "$currentPage",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = barColors.text,
                                modifier = Modifier.padding(horizontal = 4.dp)
                            )
                            if (totalPages > 1) {
                                Slider(
                                    value = currentPage.toFloat().coerceIn(1f, totalPages.toFloat()),
                                    onValueChange = { v ->
                                        val target = v.roundToInt().coerceIn(1, totalPages)
                                        if (target != currentPage) {
                                            currentPage = target
                                            pendingScrollTarget = target
                                            loadWindow(target)
                                        }
                                    },
                                    valueRange = 1f..totalPages.toFloat(),
                                    colors = SliderDefaults.colors(
                                        thumbColor = barColors.accent,
                                        activeTrackColor = barColors.accent
                                    ),
                                    modifier = Modifier.weight(1f)
                                )
                            } else {
                                Spacer(Modifier.weight(1f))
                            }
                            Text(
                                text = "$totalPages",
                                fontSize = 12.sp,
                                color = barColors.textDim,
                                modifier = Modifier.padding(horizontal = 4.dp)
                            )
                            IconButton(
                                enabled = chapterIndex + 1 < config.chapters.size,
                                onClick = { scope.launch { openChapter(chapterIndex + 1, 1) } },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.ChevronRight,
                                    contentDescription = "下一话",
                                    tint = if (chapterIndex + 1 < config.chapters.size) barColors.text else barColors.textDim.copy(alpha = 0.4f)
                                )
                            }
                        }

                        HorizontalDivider(color = barColors.stroke)

                        Row(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { showDisplayPanel = !showDisplayPanel }
                                    .padding(vertical = 8.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.Tune, contentDescription = null, tint = barColors.text, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("设置", fontSize = 13.5.sp, fontWeight = if (showDisplayPanel) FontWeight.SemiBold else FontWeight.Normal, color = barColors.text)
                            }
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        showDisplayPanel = false
                                        showChapterSheet = true
                                    }
                                    .padding(vertical = 8.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.List, contentDescription = null, tint = barColors.text, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("目录", fontSize = 13.5.sp, color = barColors.text)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showChapterSheet) {
        val albumBookmarks = remember(bookmarks, config.albumId) { store.bookmarksFor(config.albumId) }
        ModalBottomSheet(onDismissRequest = { showChapterSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Surface(shape = CircleShape, color = systemJm.card, modifier = Modifier.fillMaxWidth()) {
                    Row(modifier = Modifier.padding(3.dp)) {
                        listOf("目录 (${config.chapters.size})", "书签 (${albumBookmarks.size})").forEachIndexed { idx, label ->
                            val sel = idx == drawerTab
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(CircleShape)
                                    .background(if (sel) systemJm.accent else Color.Transparent)
                                    .clickable { drawerTab = idx }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = label,
                                    fontSize = 13.sp,
                                    fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (sel) systemJm.accentForeground else systemJm.textDim
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                LazyColumn(
                    modifier = Modifier.height(360.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (drawerTab == 0) {
                        items(config.chapters.size) { idx ->
                            val ch = config.chapters[idx]
                            val current = idx == chapterIndex
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (current) systemJm.accent.copy(alpha = 0.14f) else systemJm.surface,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        showChapterSheet = false
                                        if (idx != chapterIndex) scope.launch { openChapter(idx, 1) }
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("${ch.index}", fontSize = 12.sp, color = systemJm.textDim, modifier = Modifier.width(30.dp))
                                    Text(
                                        ch.title,
                                        fontSize = 14.sp,
                                        color = systemJm.text,
                                        fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (current) Text("当前", fontSize = 11.sp, color = systemJm.starAccent)
                                }
                            }
                        }
                    } else {
                        items(albumBookmarks, key = { it.id }) { bm ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = systemJm.surface,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        showChapterSheet = false
                                        val idx = config.chapters.indexOfFirst {
                                            it.id == bm.chapterId || it.index == bm.chapterIndex
                                        }
                                        if (idx >= 0) {
                                            if (idx != chapterIndex) {
                                                scope.launch { openChapter(idx, bm.page) }
                                            } else {
                                                val target = bm.page.coerceIn(1, totalPages.coerceAtLeast(1))
                                                currentPage = target
                                                pendingScrollTarget = target
                                                loadWindow(target)
                                            }
                                        }
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            bm.chapterTitle.ifEmpty { "第 ${bm.chapterIndex} 话" },
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = systemJm.text
                                        )
                                        Text("第 ${bm.page} 页", fontSize = 12.sp, color = systemJm.textDim)
                                    }
                                    IconButton(onClick = { store.removeBookmark(bm.id) }) {
                                        Icon(Icons.Rounded.Close, contentDescription = "删除", tint = systemJm.textDim, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ZoomableBitmapBox(
    bitmap: Bitmap,
    scaleMode: ImageScaleMode,
    widthPercent: Int,
    onSingleTap: () -> Unit,
    onZoomChanged: (Boolean) -> Unit = {}
) {
    val density = LocalDensity.current
    var zoom by remember(bitmap, scaleMode, widthPercent) { mutableFloatStateOf(1f) }
    var offset by remember(bitmap, scaleMode, widthPercent) { mutableStateOf(Offset.Zero) }

    LaunchedEffect(zoom) {
        onZoomChanged(zoom > 1.03f)
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
        contentAlignment = Alignment.Center
    ) {
        val vw = with(density) { maxWidth.toPx() }
        val vh = with(density) { maxHeight.toPx() }
        val effectiveW = vw * (widthPercent.coerceIn(60, 100) / 100f)
        val iw = bitmap.width.toFloat().coerceAtLeast(1f)
        val ih = bitmap.height.toFloat().coerceAtLeast(1f)

        val baseScale = when (scaleMode) {
            ImageScaleMode.FIT_WIDTH -> effectiveW / iw
            ImageScaleMode.FIT_SCREEN -> minOf(effectiveW / iw, vh / ih)
            ImageScaleMode.FIT_HEIGHT -> vh / ih
            ImageScaleMode.FILL_SCREEN -> maxOf(vw / iw, vh / ih)
        }
        val baseW = iw * baseScale
        val baseH = ih * baseScale

        fun clampOffset(candidate: Offset, targetZoom: Float): Offset {
            val maxX = ((baseW * targetZoom) - vw).coerceAtLeast(0f) * 0.5f
            val maxY = ((baseH * targetZoom) - vh).coerceAtLeast(0f) * 0.5f
            return Offset(candidate.x.coerceIn(-maxX, maxX), candidate.y.coerceIn(-maxY, maxY))
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(bitmap, scaleMode, widthPercent) {
                    detectTapGestures(
                        onDoubleTap = {
                            if (zoom > 1.05f) {
                                zoom = 1f
                                offset = Offset.Zero
                            } else {
                                zoom = 2.2f
                            }
                        },
                        onTap = { onSingleTap() }
                    )
                }
                .pointerInput(bitmap, scaleMode, widthPercent) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        do {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.count { it.pressed }
                            if (pressed >= 2) {
                                val z = event.calculateZoom()
                                val pan = event.calculatePan()
                                val nextZoom = (zoom * z).coerceIn(1f, 4f)
                                zoom = nextZoom
                                offset = if (nextZoom <= 1.02f) {
                                    Offset.Zero
                                } else {
                                    clampOffset(offset + pan, nextZoom)
                                }
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                            } else if (zoom > 1.03f || baseH > vh + 2f || baseW > vw + 2f) {
                                val pan = event.calculatePan()
                                if (abs(pan.x) > 0.5f || abs(pan.y) > 0.5f) {
                                    val canPanX = (baseW * zoom) > vw + 2f
                                    val canPanY = (baseH * zoom) > vh + 2f
                                    val wantsHorizontalSwipeOut = !canPanX && abs(pan.x) > abs(pan.y)
                                    if (!wantsHorizontalSwipeOut && (canPanX || canPanY)) {
                                        offset = clampOffset(
                                            Offset(
                                                x = if (canPanX) offset.x + pan.x else 0f,
                                                y = if (canPanY) offset.y + pan.y else 0f
                                            ),
                                            zoom
                                        )
                                        event.changes.forEach { if (it.positionChanged()) it.consume() }
                                    }
                                }
                            }
                        } while (event.changes.any { it.pressed })
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            val baseDpW = with(density) { baseW.toDp() }
            val baseDpH = with(density) { baseH.toDp() }
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.FillBounds,
                modifier = Modifier
                    .width(baseDpW)
                    .height(baseDpH)
                    .graphicsLayer {
                        scaleX = zoom
                        scaleY = zoom
                        translationX = offset.x
                        translationY = offset.y
                    }
            )
        }
    }
}

@Composable
private fun SliceHintBanner(
    autoStitchSlices: Boolean,
    colors: JMColors,
    onSwitchToScroll: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp),
        shape = CircleShape,
        color = colors.glassSurface,
        border = BorderStroke(0.6.dp, colors.stroke),
        shadowElevation = 6.dp
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Rounded.Splitscreen, contentDescription = null, tint = colors.starAccent, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                text = if (autoStitchSlices) "检测到切片长图，已自动拼合碎片" else "检测到切片长图，建议切换连续滚动",
                fontSize = 12.sp,
                color = colors.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Surface(
                shape = CircleShape,
                color = colors.accent,
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(onClick = onSwitchToScroll)
            ) {
                Text(
                    text = "连续滚动",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.accentForeground,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }
            IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Rounded.Close, contentDescription = "关闭", tint = colors.textDim, modifier = Modifier.size(15.dp))
            }
        }
    }
}

@Composable
private fun ReaderPillButton(
    label: String,
    active: Boolean,
    colors: JMColors,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(10.dp),
        color = if (active) colors.accent else colors.card
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 9.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                fontSize = 12.sp,
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                color = if (active) colors.accentForeground else colors.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun RetryPageBox(pageNum: Int, colors: JMColors, onRetry: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.padding(20.dp)
    ) {
        Text("第 $pageNum 页加载失败", fontSize = 13.sp, color = colors.textDim)
        Spacer(Modifier.height(10.dp))
        Button(
            onClick = onRetry,
            shape = CircleShape,
            colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.accentForeground)
        ) {
            Text("点击重试")
        }
    }
}

@Composable
private fun ChapterEndCard(
    hasNext: Boolean,
    colors: JMColors,
    onNextChapter: () -> Unit,
    onCloseReader: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = colors.surface,
        border = BorderStroke(0.6.dp, colors.stroke),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 26.dp)
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(22.dp)
        ) {
            Text(
                text = if (hasNext) "本话阅读完毕" else "已经是最后一话了",
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.text
            )
            Spacer(Modifier.height(14.dp))
            if (hasNext) {
                Button(
                    onClick = onNextChapter,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.accentForeground)
                ) {
                    Text("继续下一话", modifier = Modifier.padding(horizontal = 14.dp))
                }
            } else {
                Button(
                    onClick = onCloseReader,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.accentForeground)
                ) {
                    Text("返回作品详情", modifier = Modifier.padding(horizontal = 14.dp))
                }
            }
        }
    }
}
