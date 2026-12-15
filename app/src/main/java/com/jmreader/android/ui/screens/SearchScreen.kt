package com.jmreader.android.ui.screens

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
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Search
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
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jmreader.android.core.AlbumSummary
import com.jmreader.android.core.JMComicCategory
import com.jmreader.android.core.LocalStore
import com.jmreader.android.core.SearchOrder
import com.jmreader.android.core.SearchRequest
import com.jmreader.android.core.SearchScope
import com.jmreader.android.core.SearchTimeRange
import com.jmreader.android.ui.components.AlbumGridCard
import com.jmreader.android.ui.theme.LocalJMColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(
    store: LocalStore,
    initialRequest: SearchRequest? = null,
    onBack: () -> Unit,
    onOpenAlbum: (String) -> Unit
) {
    val jm = LocalJMColors.current
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val searches by store.searches.collectAsState()
    val favorites by store.favorites.collectAsState()
    val favoriteIds = remember(favorites) { favorites.map { it.id }.toSet() }

    var query by remember { mutableStateOf(initialRequest?.keyword ?: "") }
    var searchScope by remember { mutableStateOf(initialRequest?.scope ?: SearchScope.ALL) }
    var effectiveScope by remember { mutableStateOf<SearchScope?>(null) }
    var searchOrder by remember { mutableStateOf(SearchOrder.LATEST) }
    var timeRange by remember { mutableStateOf(SearchTimeRange.ALL) }
    var activeCategory by remember { mutableStateOf<JMComicCategory?>(null) }

    var hotTags by remember { mutableStateOf<List<String>>(emptyList()) }
    var results by remember { mutableStateOf<List<AlbumSummary>>(emptyList()) }
    var page by remember { mutableIntStateOf(1) }
    var canLoadMore by remember { mutableStateOf(false) }
    var isSearching by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var hasSearched by remember { mutableStateOf(initialRequest != null) }

    var searchJob by remember { mutableStateOf<Job?>(null) }
    var searchGen by remember { mutableIntStateOf(0) }
    val gridState = rememberLazyGridState()

    fun triggerSearch(reset: Boolean) {
        val trimmed = query.trim()
        val cat = activeCategory
        if (trimmed.isEmpty() && cat == null) return
        if (!reset && isSearching) return

        if (reset) {
            focusManager.clearFocus()
            searchJob?.cancel()
            results = emptyList()
            page = 1
            canLoadMore = false
            effectiveScope = null
        }

        val gen = ++searchGen
        isSearching = true
        errorMsg = null
        hasSearched = true
        val targetPage = if (reset) 1 else page + 1
        if (reset && trimmed.isNotEmpty()) {
            store.addSearch(trimmed)
        }

        val currentOrder = searchOrder
        val currentScope = if (reset) searchScope else (effectiveScope ?: searchScope)
        val currentTimeRange = timeRange

        searchJob = scope.launch {
            try {
                if (reset) {
                    gridState.scrollToItem(0)
                }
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
                        results = resp.items
                        page = 1
                        effectiveScope = resp.effectiveScope
                    } else {
                        val existing = results.map { it.id }.toSet()
                        results = results + resp.items.filter { !existing.contains(it.id) }
                        page = targetPage
                    }
                    canLoadMore = resp.items.size >= 20
                } else if (cat != null) {
                    val resp = store.api.categoryFilter(
                        category = cat,
                        order = currentOrder,
                        page = targetPage,
                        localFavoriteIds = favoriteIds
                    )
                    if (gen != searchGen) return@launch
                    if (reset) {
                        results = resp.items
                        page = 1
                    } else {
                        val existing = results.map { it.id }.toSet()
                        results = results + resp.items.filter { !existing.contains(it.id) }
                        page = targetPage
                    }
                    canLoadMore = resp.items.size >= 20
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (gen != searchGen) return@launch
                if (results.isEmpty()) errorMsg = e.message ?: "搜索失败"
            } finally {
                if (gen == searchGen) {
                    isSearching = false
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        if (hotTags.isEmpty()) {
            hotTags = store.api.hotTags()
        }
    }

    LaunchedEffect(initialRequest?.id) {
        if (initialRequest != null) {
            query = initialRequest.keyword
            searchScope = initialRequest.scope
            activeCategory = null
            triggerSearch(reset = true)
        }
    }

    val shouldLoadMore by remember {
        derivedStateOf {
            val lastVisible = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            results.isNotEmpty() && canLoadMore && !isSearching && lastVisible >= results.size - 6
        }
    }
    LaunchedEffect(shouldLoadMore) {
        if (shouldLoadMore) triggerSearch(reset = false)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(jm.background)
            .statusBarsPadding()
    ) {
        // Search Input Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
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
                        value = query,
                        onValueChange = {
                            query = it
                            if (it.isNotBlank()) activeCategory = null
                        },
                        singleLine = true,
                        textStyle = TextStyle(color = jm.text, fontSize = 14.sp),
                        cursorBrush = SolidColor(jm.accent),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = {
                            triggerSearch(reset = true)
                        }),
                        decorationBox = { inner ->
                            if (query.isEmpty()) {
                                Text("搜标题、作者、标签或 JM 车号", color = jm.textDim, fontSize = 14.sp)
                            }
                            inner()
                        },
                        modifier = Modifier.weight(1f)
                    )
                    if (query.isNotEmpty()) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "清空",
                            tint = jm.textDim,
                            modifier = Modifier
                                .size(18.dp)
                                .clickable {
                                    query = ""
                                    if (activeCategory == null) {
                                        searchJob?.cancel()
                                        searchGen++
                                        isSearching = false
                                        errorMsg = null
                                        hasSearched = false
                                        results = emptyList()
                                        effectiveScope = null
                                    }
                                }
                        )
                    }
                }
            }
            Spacer(Modifier.width(8.dp))
            Text(
                text = "搜索",
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = jm.text,
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable {
                        activeCategory = null
                        triggerSearch(reset = true)
                    }
                    .padding(horizontal = 10.dp, vertical = 8.dp)
            )
        }

        // Scope row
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
                    selected = sc == searchScope,
                    onClick = {
                        if (sc != searchScope) {
                            searchScope = sc
                            effectiveScope = null
                            if (query.isNotBlank()) {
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
                    selected = tr == timeRange,
                    onClick = {
                        if (tr != timeRange) {
                            timeRange = tr
                            if (query.isNotBlank()) {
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
                    selected = ord == searchOrder,
                    onClick = {
                        if (ord != searchOrder) {
                            searchOrder = ord
                            if (query.isNotBlank() || activeCategory != null) {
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
                    selected = activeCategory == cat && query.isBlank(),
                    onClick = {
                        query = ""
                        activeCategory = cat
                        triggerSearch(reset = true)
                    }
                )
            }
        }

        Spacer(Modifier.height(6.dp))

        if (!hasSearched) {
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
                                query = kw
                                activeCategory = null
                                triggerSearch(reset = true)
                            }
                        }
                    }
                    Spacer(Modifier.height(18.dp))
                }

                if (hotTags.isNotEmpty()) {
                    Text(
                        text = "热门标签",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = jm.text
                    )
                    Spacer(Modifier.height(10.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        hotTags.take(36).forEach { tag ->
                            FilterChipPill(label = "#$tag", selected = false) {
                                query = tag
                                searchScope = SearchScope.TAG
                                activeCategory = null
                                triggerSearch(reset = true)
                            }
                        }
                    }
                }
            }
        } else {
            when {
                isSearching && results.isEmpty() -> LoadingStateView("正在搜索…")
                errorMsg != null && results.isEmpty() -> ErrorStateView(errorMsg!!) {
                    triggerSearch(reset = true)
                }
                results.isEmpty() -> {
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
                        items(results, key = { it.id }) { item ->
                            AlbumGridCard(
                                album = item,
                                isFavorite = favoriteIds.contains(item.id),
                                store = store,
                                onClick = { onOpenAlbum(item.id) }
                            )
                        }
                        if (isSearching && results.isNotEmpty()) {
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
