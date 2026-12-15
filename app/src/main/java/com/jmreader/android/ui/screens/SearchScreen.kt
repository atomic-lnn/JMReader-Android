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
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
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
import com.jmreader.android.core.AlbumSummary
import com.jmreader.android.core.JMComicCategory
import com.jmreader.android.core.LocalStore
import com.jmreader.android.core.SearchOrder
import com.jmreader.android.core.SearchRequest
import com.jmreader.android.core.SearchScope
import com.jmreader.android.core.SearchTimeRange
import com.jmreader.android.ui.SearchRouteState
import com.jmreader.android.ui.components.AlbumGridCard
import com.jmreader.android.ui.rememberRestorableLazyGridState
import com.jmreader.android.ui.theme.LocalJMColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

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
    val gridState = rememberRestorableLazyGridState(state.scroll)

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
            state.canLoadMore = false
            state.effectiveScope = null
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
                        state.effectiveScope = resp.effectiveScope
                    } else {
                        val existing = state.results.map { it.id }.toSet()
                        state.results = state.results + resp.items.filter { !existing.contains(it.id) }
                        state.page = targetPage
                    }
                    state.canLoadMore = resp.items.size >= 20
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
                    } else {
                        val existing = state.results.map { it.id }.toSet()
                        state.results = state.results + resp.items.filter { !existing.contains(it.id) }
                        state.page = targetPage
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

    LaunchedEffect(Unit) {
        if (state.hotTags.isEmpty()) {
            state.hotTags = store.api.hotTags()
        }
    }

    LaunchedEffect(state) {
        val req = state.initialRequest
        if (req != null && !state.initialSearchTriggered) {
            state.initialSearchTriggered = true
            state.query = req.keyword
            state.searchScope = req.scope
            state.activeCategory = null
            triggerSearch(reset = true)
        }
    }

    val shouldLoadMore by remember(gridState) {
        derivedStateOf {
            val lastVisible = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            state.results.isNotEmpty() && state.canLoadMore && !isSearching && lastVisible >= state.results.size - 6
        }
    }
    LaunchedEffect(shouldLoadMore) {
        if (shouldLoadMore) triggerSearch(reset = false)
    }

    fun handleBack() {
        focusManager.clearFocus()
        if (state.initialRequest == null && state.hasSearched) {
            searchJob?.cancel()
            searchGen++
            isSearching = false
            state.errorMsg = null
            state.hasSearched = false
            state.results = emptyList()
            state.activeCategory = null
            state.effectiveScope = null
            state.scroll.reset()
        } else {
            onBack()
        }
    }

    BackHandler(enabled = state.initialRequest == null && state.hasSearched) {
        handleBack()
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
            Spacer(Modifier.width(8.dp))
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
                        state.hotTags.take(36).forEach { tag ->
                            FilterChipPill(label = "#$tag", selected = false) {
                                state.query = tag
                                state.searchScope = SearchScope.TAG
                                state.activeCategory = null
                                triggerSearch(reset = true)
                            }
                        }
                    }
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
