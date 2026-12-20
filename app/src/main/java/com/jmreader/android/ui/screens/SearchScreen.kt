package com.jmreader.android.ui.screens

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jmreader.android.core.JMComicCategory
import com.jmreader.android.core.LocalStore
import com.jmreader.android.core.SearchOrder
import com.jmreader.android.core.SearchScope
import com.jmreader.android.core.SearchTimeRange
import com.jmreader.android.core.TagBlock
import com.jmreader.android.core.TagFilterMode
import com.jmreader.android.ui.SearchRouteState
import com.jmreader.android.ui.components.AlbumGridCard
import com.jmreader.android.ui.components.LiquidGlassBackButton
import com.jmreader.android.ui.rememberRestorableLazyGridState
import com.jmreader.android.ui.theme.LocalJMColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

private const val MAX_MULTI_TAGS = 5

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(
    store: LocalStore,
    state: SearchRouteState,
    onBack: () -> Unit,
    onOpenAlbum: (String) -> Unit
) {
    val jm = LocalJMColors.current
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val searches by store.searches.collectAsState()
    val favorites by store.favorites.collectAsState()
    val favoriteIds = remember(favorites) { favorites.map { it.id }.toSet() }
    val favoriteAuthors by store.favoriteAuthors.collectAsState()
    val favoriteAuthorNames = remember(favoriteAuthors) { favoriteAuthors.map { it.name }.toSet() }

    var isSearching by remember { mutableStateOf(false) }
    var searchJob by remember { mutableStateOf<Job?>(null) }
    var searchGen by remember { mutableIntStateOf(0) }

    var isTagSearching by remember { mutableStateOf(false) }
    var tagSearchJob by remember { mutableStateOf<Job?>(null) }
    var tagSearchGen by remember { mutableIntStateOf(0) }

    val gridState = rememberRestorableLazyGridState(state.scroll)
    val tagGridState = rememberRestorableLazyGridState(state.tagScroll)

    fun triggerSearch(reset: Boolean) {
        val trimmed = state.query.trim()
        val cat = state.activeCategory
        if (trimmed.isEmpty() && cat == null) return
        if (!reset && isSearching) return

        if (reset) {
            focusManager.clearFocus()
            searchJob?.cancel()
            state.results = emptyList()
            state.page = 1
            state.total = 0
            state.canLoadMore = false
            state.effectiveScope = null
            state.searchNotice = null
            state.scroll.reset()
        }

        val gen = ++searchGen
        isSearching = true
        state.errorMsg = null
        state.hasSearched = true
        val targetPage = if (reset) 1 else state.page + 1
        if (reset && trimmed.isNotEmpty()) {
            store.addSearch(trimmed)
        }

        val currentOrder = state.searchOrder
        val currentScope = if (reset) state.searchScope else (state.effectiveScope ?: state.searchScope)
        val currentTimeRange = state.timeRange

        searchJob = scope.launch {
            try {
                if (trimmed.isNotEmpty()) {
                    val resp = store.api.search(
                        keyword = trimmed,
                        page = targetPage,
                        order = currentOrder,
                        scope = currentScope,
                        timeRange = currentTimeRange,
                        localFavoriteIds = favoriteIds
                    )
                    if (gen != searchGen) return@launch
                    if (reset) {
                        state.results = resp.items
                        state.page = 1
                        state.total = resp.total
                        state.effectiveScope = resp.effectiveScope
                        state.searchNotice = resp.notice
                    } else {
                        val existing = state.results.map { it.id }.toSet()
                        state.results = state.results + resp.items.filter { !existing.contains(it.id) }
                        state.page = targetPage
                        state.total = maxOf(state.total, resp.total)
                    }
                    state.canLoadMore = resp.hasMore || resp.items.size >= 80
                } else if (cat != null) {
                    val resp = store.api.categoryFilter(
                        category = cat,
                        order = currentOrder,
                        page = targetPage,
                        localFavoriteIds = favoriteIds
                    )
                    if (gen != searchGen) return@launch
                    if (reset) {
                        state.results = resp.items
                        state.page = 1
                        state.total = resp.total
                    } else {
                        val existing = state.results.map { it.id }.toSet()
                        state.results = state.results + resp.items.filter { !existing.contains(it.id) }
                        state.page = targetPage
                        state.total = maxOf(state.total, resp.total)
                    }
                    state.canLoadMore = resp.items.size >= 20
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (gen != searchGen) return@launch
                if (state.results.isEmpty()) state.errorMsg = e.message ?: "搜索失败"
            } finally {
                if (gen == searchGen) {
                    isSearching = false
                }
            }
        }
    }

    fun triggerTagSearch(reset: Boolean) {
        val tags = state.selectedTags
        if (tags.isEmpty()) return
        if (!reset && isTagSearching) return

        if (reset) {
            focusManager.clearFocus()
            tagSearchJob?.cancel()
            state.tagResults = emptyList()
            state.tagPage = 1
            state.tagTotal = 0
            state.tagCanLoadMore = false
            state.tagIsApproximate = false
            state.tagPickerExpanded = false
            state.tagScroll.reset()
        }

        val gen = ++tagSearchGen
        isTagSearching = true
        state.tagErrorMsg = null
        state.tagHasSearched = true
        val targetPage = if (reset) 1 else state.tagPage + 1
        val reqMode = state.tagFilterMode
        val reqOrder = state.tagOrder
        val reqTime = state.tagTimeRange

        tagSearchJob = scope.launch {
            try {
                val resp = store.api.tagSearch(
                    tags = tags,
                    mode = reqMode,
                    order = reqOrder,
                    timeRange = reqTime,
                    page = targetPage,
                    localFavoriteIds = favoriteIds
                )
                if (gen != tagSearchGen) return@launch
                if (reset) {
                    state.tagResults = resp.items
                    state.tagPage = 1
                } else {
                    val existing = state.tagResults.map { it.id }.toSet()
                    state.tagResults = state.tagResults + resp.items.filter { !existing.contains(it.id) }
                    state.tagPage = targetPage
                }
                state.tagTotal = resp.total
                state.tagCanLoadMore = resp.hasMore
                state.tagIsApproximate = resp.isApproximate
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (gen != tagSearchGen) return@launch
                if (state.tagResults.isEmpty()) state.tagErrorMsg = e.message ?: "标签筛选失败"
            } finally {
                if (gen == tagSearchGen) {
                    isTagSearching = false
                }
            }
        }
    }

    fun resetTagSearchState() {
        tagSearchJob?.cancel()
        tagSearchGen++
        isTagSearching = false
        state.tagResults = emptyList()
        state.tagPage = 1
        state.tagTotal = 0
        state.tagCanLoadMore = false
        state.tagIsApproximate = false
        state.tagHasSearched = false
        state.tagErrorMsg = null
        state.tagPickerExpanded = true
        state.tagScroll.reset()
    }

    fun toggleTagSelection(tag: String) {
        val cur = state.selectedTags
        if (cur.contains(tag)) {
            val next = cur - tag
            state.selectedTags = next
            if (next.isEmpty()) {
                resetTagSearchState()
            } else if (state.tagHasSearched) {
                triggerTagSearch(reset = true)
            }
        } else if (cur.size < MAX_MULTI_TAGS) {
            state.selectedTags = cur + tag
        } else {
            Toast.makeText(context, "最多同时选择 $MAX_MULTI_TAGS 个标签", Toast.LENGTH_SHORT).show()
        }
    }

    fun addCustomTag() {
        val t = state.customTagInput.trim()
        if (t.isEmpty()) return
        if (!state.selectedTags.contains(t)) {
            if (state.selectedTags.size >= MAX_MULTI_TAGS) {
                Toast.makeText(context, "最多同时选择 $MAX_MULTI_TAGS 个标签", Toast.LENGTH_SHORT).show()
                return
            }
            state.selectedTags = state.selectedTags + t
        }
        state.customTagInput = ""
    }

    LaunchedEffect(Unit) {
        val hotDeferred = if (state.hotTags.isEmpty()) async { store.api.hotTags() } else null
        val blocksDeferred = if (state.tagBlocks.isEmpty()) async { store.api.tagBlocks() } else null
        hotDeferred?.await()?.let { state.hotTags = it }
        blocksDeferred?.await()?.let { blocks ->
            state.tagBlocks = blocks
            blocks.firstOrNull()?.let { first ->
                state.expandedTagBlocks = state.expandedTagBlocks + first.title
            }
        }
    }

    LaunchedEffect(state) {
        val req = state.initialRequest
        if (req != null && !state.initialSearchTriggered) {
            state.initialSearchTriggered = true
            state.isMultiTagMode = false
            state.query = req.keyword
            state.searchScope = req.scope
            state.activeCategory = null
            triggerSearch(reset = true)
        }
    }

    val shouldLoadMore by remember(gridState) {
        derivedStateOf {
            val lastVisible = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            !state.isMultiTagMode && state.results.isNotEmpty() && state.canLoadMore && !isSearching && lastVisible >= state.results.size - 6
        }
    }
    LaunchedEffect(shouldLoadMore) {
        if (shouldLoadMore) triggerSearch(reset = false)
    }

    val shouldLoadMoreTags by remember(tagGridState) {
        derivedStateOf {
            val lastVisible = tagGridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            state.isMultiTagMode && state.tagResults.isNotEmpty() && state.tagCanLoadMore && !isTagSearching && lastVisible >= state.tagResults.size - 6
        }
    }
    LaunchedEffect(shouldLoadMoreTags) {
        if (shouldLoadMoreTags) triggerTagSearch(reset = false)
    }

    val canStepBackInScreen = state.initialRequest == null && (state.hasSearched || state.isMultiTagMode)

    fun handleBack() {
        focusManager.clearFocus()
        if (state.initialRequest == null && state.isMultiTagMode) {
            if (state.tagHasSearched && !state.tagPickerExpanded) {
                state.tagPickerExpanded = true
            } else {
                state.isMultiTagMode = false
            }
            return
        }
        if (state.initialRequest == null && state.hasSearched) {
            searchJob?.cancel()
            searchGen++
            isSearching = false
            state.errorMsg = null
            state.searchNotice = null
            state.hasSearched = false
            state.results = emptyList()
            state.activeCategory = null
            state.effectiveScope = null
            state.scroll.reset()
        } else {
            onBack()
        }
    }

    BackHandler(enabled = canStepBackInScreen) {
        handleBack()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(jm.background)
            .statusBarsPadding()
    ) {
        if (state.isMultiTagMode) {
            // Multi-Tag Header（左上角液态玻璃返回圆钮，与 iOS 版一致）
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LiquidGlassBackButton(onClick = {
                    focusManager.clearFocus()
                    state.isMultiTagMode = false
                })
                Spacer(Modifier.width(12.dp))
                Text(
                    text = "多标签筛选",
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    color = jm.text,
                    modifier = Modifier.weight(1f)
                )
            }

            // Selected tags & controls card
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = jm.surface,
                border = BorderStroke(0.6.dp, jm.stroke),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "已选标签 (${state.selectedTags.size}/$MAX_MULTI_TAGS)",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = jm.textDim,
                            modifier = Modifier.weight(1f)
                        )
                        if (state.selectedTags.isNotEmpty()) {
                            Text(
                                text = "清空",
                                fontSize = 12.sp,
                                color = jm.textDim,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable {
                                        state.selectedTags = emptyList()
                                        resetTagSearchState()
                                    }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                        Text(
                            text = if (state.tagPickerExpanded) "收起标签表" else "展开标签表",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = jm.text,
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable { state.tagPickerExpanded = !state.tagPickerExpanded }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }

                    if (state.selectedTags.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            state.selectedTags.forEach { tag ->
                                Surface(
                                    shape = CircleShape,
                                    color = jm.accent,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable { toggleTagSelection(tag) }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "#$tag",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = jm.accentForeground
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = "移除",
                                            tint = jm.accentForeground,
                                            modifier = Modifier.size(13.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(8.dp))

                    // Custom tag input + filter action
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            modifier = Modifier.weight(1f),
                            shape = CircleShape,
                            color = jm.card,
                            border = BorderStroke(0.6.dp, jm.stroke)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = null,
                                    tint = jm.textDim,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                BasicTextField(
                                    value = state.customTagInput,
                                    onValueChange = { state.customTagInput = it },
                                    singleLine = true,
                                    textStyle = TextStyle(color = jm.text, fontSize = 13.sp),
                                    cursorBrush = SolidColor(jm.accent),
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                    keyboardActions = KeyboardActions(onDone = { addCustomTag() }),
                                    decorationBox = { inner ->
                                        if (state.customTagInput.isEmpty()) {
                                            Text("输入自定义标签并回车添加…", color = jm.textDim, fontSize = 13.sp)
                                        }
                                        inner()
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                                if (state.customTagInput.isNotBlank()) {
                                    Text(
                                        text = "添加",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = jm.text,
                                        modifier = Modifier
                                            .clickable { addCustomTag() }
                                            .padding(horizontal = 4.dp)
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        Surface(
                            shape = CircleShape,
                            color = if (state.selectedTags.isNotEmpty()) jm.accent else jm.card,
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable(enabled = state.selectedTags.isNotEmpty()) {
                                    triggerTagSearch(reset = true)
                                }
                        ) {
                            Text(
                                text = "筛选",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (state.selectedTags.isNotEmpty()) jm.accentForeground else jm.textDim,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                            )
                        }
                    }

                    Spacer(Modifier.height(8.dp))

                    // AND/OR + TimeRange
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TagFilterMode.entries.forEach { m ->
                            FilterChipPill(
                                label = m.title,
                                selected = state.tagFilterMode == m,
                                onClick = {
                                    if (state.tagFilterMode != m) {
                                        state.tagFilterMode = m
                                        if (state.tagHasSearched && state.selectedTags.isNotEmpty()) {
                                            triggerTagSearch(reset = true)
                                        }
                                    }
                                }
                            )
                        }
                        Spacer(Modifier.width(4.dp))
                        SearchTimeRange.entries.forEach { tr ->
                            FilterChipPill(
                                label = tr.title,
                                selected = state.tagTimeRange == tr,
                                onClick = {
                                    if (state.tagTimeRange != tr) {
                                        state.tagTimeRange = tr
                                        if (state.tagHasSearched && state.selectedTags.isNotEmpty()) {
                                            triggerTagSearch(reset = true)
                                        }
                                    }
                                }
                            )
                        }
                    }

                    Spacer(Modifier.height(6.dp))

                    // Order
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SearchOrder.entries.forEach { ord ->
                            FilterChipPill(
                                label = ord.title,
                                selected = state.tagOrder == ord,
                                onClick = {
                                    if (state.tagOrder != ord) {
                                        state.tagOrder = ord
                                        if (state.tagHasSearched && state.selectedTags.isNotEmpty()) {
                                            triggerTagSearch(reset = true)
                                        }
                                    }
                                }
                            )
                        }
                    }
                }
            }

            if (state.tagPickerExpanded) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (state.hotTags.isEmpty() && state.tagBlocks.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 32.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                        }
                    } else {
                        if (state.hotTags.isNotEmpty()) {
                            TagBlockCard(
                                title = "热门标签",
                                tags = state.hotTags,
                                expanded = state.expandedTagBlocks.contains("热门标签"),
                                selectedTags = state.selectedTags.toSet(),
                                onToggleExpand = {
                                    state.expandedTagBlocks = if (state.expandedTagBlocks.contains("热门标签")) {
                                        state.expandedTagBlocks - "热门标签"
                                    } else {
                                        state.expandedTagBlocks + "热门标签"
                                    }
                                },
                                onTagClick = { toggleTagSelection(it) }
                            )
                        }
                        state.tagBlocks.forEach { block ->
                            val isExp = state.expandedTagBlocks.contains(block.title)
                            TagBlockCard(
                                title = block.title,
                                tags = block.tags,
                                expanded = isExp,
                                selectedTags = state.selectedTags.toSet(),
                                onToggleExpand = {
                                    state.expandedTagBlocks = if (isExp) {
                                        state.expandedTagBlocks - block.title
                                    } else {
                                        state.expandedTagBlocks + block.title
                                    }
                                },
                                onTagClick = { toggleTagSelection(it) }
                            )
                        }
                    }
                    Spacer(Modifier.height(24.dp))
                }
            } else {
                when {
                    isTagSearching && state.tagResults.isEmpty() -> LoadingStateView(
                        if (state.selectedTags.size > 1) {
                            "正在抓取各标签前几页并计算${if (state.tagFilterMode == TagFilterMode.AND) "交集" else "并集"}…"
                        } else {
                            "正在筛选…"
                        }
                    )
                    state.tagErrorMsg != null && state.tagResults.isEmpty() -> ErrorStateView(state.tagErrorMsg!!) {
                        triggerTagSearch(reset = true)
                    }
                    state.tagHasSearched && state.tagResults.isEmpty() -> {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("没有符合条件的漫画", fontSize = 14.sp, color = jm.text)
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = if (state.tagFilterMode == TagFilterMode.AND) {
                                        "可尝试减少标签数量，或切换为「任一即可」模式"
                                    } else {
                                        "换一组标签试试"
                                    },
                                    fontSize = 12.sp,
                                    color = jm.textDim
                                )
                            }
                        }
                    }
                    else -> {
                        if (state.tagResults.isNotEmpty()) {
                            val modeHint = if (state.selectedTags.size > 1) "${state.tagFilterMode.title} · " else ""
                            val approxHint = if (state.tagIsApproximate) "（前3页交并范围）" else ""
                            Text(
                                text = "${modeHint}共 ${state.tagTotal} 部$approxHint",
                                fontSize = 12.sp,
                                color = jm.textDim,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                            )
                        }
                        LazyVerticalGrid(
                            state = tagGridState,
                            columns = GridCells.Fixed(3),
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            items(state.tagResults, key = { it.id }) { item ->
                                AlbumGridCard(
                                    album = item,
                                    isFavorite = favoriteIds.contains(item.id),
                                    store = store,
                                    onClick = {
                                        focusManager.clearFocus()
                                        onOpenAlbum(item.id)
                                    }
                                )
                            }
                            if (isTagSearching && state.tagResults.isNotEmpty()) {
                                item(span = { GridItemSpan(3) }) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 14.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else {
            // Search Input Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { handleBack() }) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回", tint = jm.text)
                }
                Surface(
                    modifier = Modifier.weight(1f),
                    shape = CircleShape,
                    color = jm.card,
                    border = BorderStroke(0.6.dp, jm.stroke)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            tint = jm.textDim,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        BasicTextField(
                            value = state.query,
                            onValueChange = {
                                state.query = it
                                if (it.isNotBlank()) state.activeCategory = null
                            },
                            singleLine = true,
                            textStyle = TextStyle(color = jm.text, fontSize = 14.sp),
                            cursorBrush = SolidColor(jm.accent),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = {
                                triggerSearch(reset = true)
                            }),
                            decorationBox = { inner ->
                                if (state.query.isEmpty()) {
                                    Text("搜标题、作者、标签或 JM 车号", color = jm.textDim, fontSize = 14.sp)
                                }
                                inner()
                            },
                            modifier = Modifier.weight(1f)
                        )
                        if (state.query.isNotEmpty()) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "清空",
                                tint = jm.textDim,
                                modifier = Modifier
                                    .size(18.dp)
                                    .clickable {
                                        state.query = ""
                                        if (state.activeCategory == null) {
                                            searchJob?.cancel()
                                            searchGen++
                                            isSearching = false
                                            state.errorMsg = null
                                            state.searchNotice = null
                                            state.hasSearched = false
                                            state.results = emptyList()
                                            state.effectiveScope = null
                                            state.scroll.reset()
                                        }
                                    }
                            )
                        }
                    }
                }
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "搜索",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = jm.text,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable {
                            state.activeCategory = null
                            triggerSearch(reset = true)
                        }
                        .padding(horizontal = 8.dp, vertical = 8.dp)
                )
                if (state.initialRequest == null) {
                    FilterChipPill(
                        label = if (state.selectedTags.isEmpty()) "多标签" else "多标签(${state.selectedTags.size})",
                        selected = false,
                        onClick = { state.isMultiTagMode = true }
                    )
                    Spacer(Modifier.width(6.dp))
                }
            }

            // Scope (5 modes) + TimeRange row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 3.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SearchScope.entries.forEach { sc ->
                    FilterChipPill(
                        label = sc.title,
                        selected = sc == state.searchScope,
                        onClick = {
                            if (sc != state.searchScope) {
                                state.searchScope = sc
                                state.effectiveScope = null
                                if (state.query.isNotBlank()) {
                                    triggerSearch(reset = true)
                                }
                            }
                        }
                    )
                }
                Spacer(Modifier.width(6.dp))
                SearchTimeRange.entries.forEach { tr ->
                    FilterChipPill(
                        label = tr.title,
                        selected = tr == state.timeRange,
                        onClick = {
                            if (tr != state.timeRange) {
                                state.timeRange = tr
                                if (state.query.isNotBlank()) {
                                    triggerSearch(reset = true)
                                }
                            }
                        }
                    )
                }
            }

            // Order row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 3.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SearchOrder.entries.forEach { ord ->
                    FilterChipPill(
                        label = ord.title,
                        selected = ord == state.searchOrder,
                        onClick = {
                            if (ord != state.searchOrder) {
                                state.searchOrder = ord
                                if (state.query.isNotBlank() || state.activeCategory != null) {
                                    triggerSearch(reset = true)
                                }
                            }
                        }
                    )
                }
            }

            // Category quick browse row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 3.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                JMComicCategory.entries.forEach { cat ->
                    FilterChipPill(
                        label = "分类:${cat.title}",
                        selected = state.activeCategory == cat && state.query.isBlank(),
                        onClick = {
                            state.query = ""
                            state.activeCategory = cat
                            triggerSearch(reset = true)
                        }
                    )
                }
            }

            Spacer(Modifier.height(6.dp))

            if (state.hasSearched && state.searchScope == SearchScope.AUTHOR && state.query.trim().isNotEmpty()) {
                val authorKey = state.query.trim()
                val isFavAuthor = favoriteAuthorNames.contains(authorKey)
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = jm.surface,
                    border = BorderStroke(0.6.dp, jm.stroke),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Person,
                            contentDescription = null,
                            tint = jm.textDim,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "作者：$authorKey",
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = jm.text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(8.dp))
                        Surface(
                            shape = CircleShape,
                            color = if (isFavAuthor) jm.accent else jm.card,
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable {
                                    val sampleId = state.results.firstOrNull()?.id.orEmpty()
                                    val added = store.toggleFavoriteAuthor(authorKey, sampleId)
                                    Toast.makeText(
                                        context,
                                        if (added) "已收藏作者 $authorKey" else "已取消收藏作者 $authorKey",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = if (isFavAuthor) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                    contentDescription = null,
                                    tint = if (isFavAuthor) jm.starAccent else jm.text,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = if (isFavAuthor) "已收藏作者" else "收藏作者",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = if (isFavAuthor) jm.accentForeground else jm.text
                                )
                            }
                        }
                    }
                }
            }

            if (state.hasSearched && !state.searchNotice.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(11.dp),
                    color = jm.card,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Info,
                            contentDescription = null,
                            tint = jm.textDim,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = state.searchNotice!!,
                            fontSize = 12.sp,
                            color = jm.textDim
                        )
                    }
                }
            }

            if (!state.hasSearched) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    if (searches.isNotEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "搜索历史",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = jm.text,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = { store.clearSearches() }) {
                                Icon(
                                    imageVector = Icons.Rounded.Delete,
                                    contentDescription = "清空历史",
                                    tint = jm.textDim,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            searches.forEach { kw ->
                                FilterChipPill(label = kw, selected = false) {
                                    state.query = kw
                                    state.activeCategory = null
                                    triggerSearch(reset = true)
                                }
                            }
                        }
                        Spacer(Modifier.height(18.dp))
                    }

                    if (state.hotTags.isNotEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "热门标签",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = jm.text,
                                modifier = Modifier.weight(1f)
                            )
                            if (state.initialRequest == null) {
                                Text(
                                    text = "多标签组合 →",
                                    fontSize = 12.sp,
                                    color = jm.textDim,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable { state.isMultiTagMode = true }
                                        .padding(horizontal = 6.dp, vertical = 4.dp)
                                )
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            state.hotTags.take(36).forEach { tag ->
                                FilterChipPill(label = "#$tag", selected = false) {
                                    state.query = tag
                                    state.searchScope = SearchScope.TAG
                                    state.activeCategory = null
                                    triggerSearch(reset = true)
                                }
                            }
                        }
                        Spacer(Modifier.height(18.dp))
                    }

                    if (state.tagBlocks.isNotEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "标签分类",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = jm.text,
                                modifier = Modifier.weight(1f)
                            )
                            if (state.initialRequest == null) {
                                Text(
                                    text = "多选筛选 →",
                                    fontSize = 12.sp,
                                    color = jm.textDim,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable { state.isMultiTagMode = true }
                                        .padding(horizontal = 6.dp, vertical = 4.dp)
                                )
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            state.tagBlocks.forEach { block ->
                                val isExp = state.expandedTagBlocks.contains(block.title)
                                TagBlockCard(
                                    title = block.title,
                                    tags = block.tags,
                                    expanded = isExp,
                                    selectedTags = emptySet(),
                                    onToggleExpand = {
                                        state.expandedTagBlocks = if (isExp) {
                                            state.expandedTagBlocks - block.title
                                        } else {
                                            state.expandedTagBlocks + block.title
                                        }
                                    },
                                    onTagClick = { tag ->
                                        state.query = tag
                                        state.searchScope = SearchScope.TAG
                                        state.activeCategory = null
                                        triggerSearch(reset = true)
                                    }
                                )
                            }
                        }
                        Spacer(Modifier.height(24.dp))
                    }
                }
            } else {
                when {
                    isSearching && state.results.isEmpty() -> LoadingStateView("正在搜索…")
                    state.errorMsg != null && state.results.isEmpty() -> ErrorStateView(state.errorMsg!!) {
                        triggerSearch(reset = true)
                    }
                    state.results.isEmpty() -> {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("未找到相关作品", fontSize = 14.sp, color = jm.textDim)
                        }
                    }
                    else -> {
                        LazyVerticalGrid(
                            state = gridState,
                            columns = GridCells.Fixed(3),
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            items(state.results, key = { it.id }) { item ->
                                AlbumGridCard(
                                    album = item,
                                    isFavorite = favoriteIds.contains(item.id),
                                    store = store,
                                    onClick = {
                                        focusManager.clearFocus()
                                        onOpenAlbum(item.id)
                                    }
                                )
                            }
                            if (isSearching && state.results.isNotEmpty()) {
                                item(span = { GridItemSpan(3) }) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 14.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TagBlockCard(
    title: String,
    tags: List<String>,
    expanded: Boolean,
    selectedTags: Set<String>,
    onToggleExpand: () -> Unit,
    onTagClick: (String) -> Unit
) {
    val jm = LocalJMColors.current
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = jm.surface,
        border = BorderStroke(0.6.dp, jm.stroke),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggleExpand)
                    .padding(horizontal = 14.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = jm.text
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "${tags.size}",
                    fontSize = 11.5.sp,
                    color = jm.textDim
                )
                Spacer(Modifier.weight(1f))
                Icon(
                    imageVector = if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                    contentDescription = if (expanded) "收起" else "展开",
                    tint = jm.textDim,
                    modifier = Modifier.size(18.dp)
                )
            }
            if (expanded) {
                FlowRow(
                    modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    tags.forEach { tag ->
                        FilterChipPill(
                            label = tag,
                            selected = selectedTags.contains(tag),
                            onClick = { onTagClick(tag) }
                        )
                    }
                }
            }
        }
    }
}
