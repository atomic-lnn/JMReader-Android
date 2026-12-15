package com.jmreader.android.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jmreader.android.core.AlbumSummary
import com.jmreader.android.core.DiscoverSectionTab
import com.jmreader.android.core.JMComicCategory
import com.jmreader.android.core.LocalStore
import com.jmreader.android.core.PromoteSection
import com.jmreader.android.core.RankingKind
import com.jmreader.android.ui.HomeRouteState
import com.jmreader.android.ui.PromoteMoreRouteState
import com.jmreader.android.ui.components.AlbumGridCard
import com.jmreader.android.ui.components.DirectCodeDialog
import com.jmreader.android.ui.rememberRestorableLazyGridState
import com.jmreader.android.ui.rememberRestorableLazyListState
import com.jmreader.android.ui.theme.LocalJMColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    store: LocalStore,
    state: HomeRouteState,
    onOpenAlbum: (String) -> Unit,
    onOpenPromoteSection: (PromoteSection) -> Unit
) {
    val jm = LocalJMColors.current
    val favorites by store.favorites.collectAsState()
    val favoriteIds = remember(favorites) { favorites.map { it.id }.toSet() }
    val scope = rememberCoroutineScope()

    var showDirectDialog by remember { mutableStateOf(false) }

    val promoteListState = rememberRestorableLazyListState(state.promoteScroll)
    val latestGridState = rememberRestorableLazyGridState(state.latestScroll)
    val rankingGridState = rememberRestorableLazyGridState(state.rankingScroll)

    // 推荐专题
    var promoteLoading by remember { mutableStateOf(false) }
    var promoteError by remember { mutableStateOf<String?>(null) }

    // 最新
    var latestLoading by remember { mutableStateOf(false) }
    var latestError by remember { mutableStateOf<String?>(null) }

    // 热门榜
    var rankingLoading by remember { mutableStateOf(false) }
    var rankingError by remember { mutableStateOf<String?>(null) }

    suspend fun loadPromote(forceRefresh: Boolean = false) {
        if (promoteLoading) return
        promoteLoading = true
        promoteError = null
        try {
            state.promoteSections = store.api.promoteSections(forceRefresh)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            promoteError = e.message ?: "加载失败"
        } finally {
            promoteLoading = false
        }
    }

    suspend fun loadLatest(reset: Boolean) {
        if (latestLoading) return
        latestLoading = true
        latestError = null
        val target = if (reset) 1 else state.latestPage + 1
        try {
            val fetched = store.api.latest(target)
            if (reset) {
                state.latestItems = fetched
                state.latestPage = 1
            } else {
                val existing = state.latestItems.map { it.id }.toSet()
                val more = fetched.filter { !existing.contains(it.id) }
                state.latestItems = state.latestItems + more
                state.latestPage = target
            }
            state.latestCanLoadMore = fetched.size >= 20
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (state.latestItems.isEmpty()) latestError = e.message ?: "加载失败"
        } finally {
            latestLoading = false
        }
    }

    suspend fun loadRanking(reset: Boolean, forceRefresh: Boolean = false) {
        if (rankingLoading) return
        rankingLoading = true
        rankingError = null
        val target = if (reset) 1 else state.rankingPage + 1
        try {
            val resp = store.api.ranking(state.selectedRanking, state.selectedCategory, target, forceRefresh)
            state.rankingFallback = resp.fallbackToWeek
            if (reset) {
                state.rankingItems = resp.items
                state.rankingPage = 1
            } else {
                val existing = state.rankingItems.map { it.id }.toSet()
                val more = resp.items.filter { !existing.contains(it.id) }
                state.rankingItems = state.rankingItems + more
                state.rankingPage = target
            }
            state.rankingCanLoadMore = resp.items.size >= 20
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (state.rankingItems.isEmpty()) rankingError = e.message ?: "加载失败"
        } finally {
            rankingLoading = false
        }
    }

    LaunchedEffect(state.activeTab) {
        when (state.activeTab) {
            DiscoverSectionTab.PROMOTE -> if (state.promoteSections.isEmpty()) loadPromote()
            DiscoverSectionTab.LATEST -> if (state.latestItems.isEmpty()) loadLatest(reset = true)
            DiscoverSectionTab.RANKING -> if (state.rankingItems.isEmpty()) loadRanking(reset = true)
        }
    }

    if (showDirectDialog) {
        DirectCodeDialog(
            onDismiss = { showDirectDialog = false },
            onOpenAlbum = onOpenAlbum
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(jm.background)
            .statusBarsPadding()
    ) {
        // Top Header + 车号直达
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "发现",
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                color = jm.text,
                modifier = Modifier.weight(1f)
            )
            Surface(
                shape = CircleShape,
                color = jm.glassSurface,
                border = BorderStroke(0.8.dp, jm.glassBorder),
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable { showDirectDialog = true }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Tag,
                        contentDescription = null,
                        tint = jm.text,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = "车号直达",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = jm.text
                    )
                }
            }
        }

        // 3 Top Tabs: 推荐 / 最新 / 热门榜
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            shape = CircleShape,
            color = jm.card
        ) {
            Row(modifier = Modifier.padding(3.dp)) {
                DiscoverSectionTab.entries.forEach { tab ->
                    val selected = tab == state.activeTab
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(CircleShape)
                            .background(if (selected) jm.accent else Color.Transparent)
                            .clickable { state.activeTab = tab }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = tab.title,
                            fontSize = 13.5.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (selected) jm.accentForeground else jm.textDim
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        when (state.activeTab) {
            DiscoverSectionTab.PROMOTE -> {
                PullToRefreshBox(
                    isRefreshing = promoteLoading && state.promoteSections.isNotEmpty(),
                    onRefresh = { scope.launch { loadPromote(forceRefresh = true) } },
                    modifier = Modifier.fillMaxSize()
                ) {
                    when {
                        promoteLoading && state.promoteSections.isEmpty() -> {
                            LoadingStateView("正在加载推荐专题…")
                        }
                        promoteError != null && state.promoteSections.isEmpty() -> {
                            ErrorStateView(promoteError!!) {
                                scope.launch { loadPromote(forceRefresh = true) }
                            }
                        }
                        else -> {
                            LazyColumn(
                                state = promoteListState,
                                contentPadding = PaddingValues(top = 8.dp, bottom = 104.dp),
                                verticalArrangement = Arrangement.spacedBy(20.dp)
                            ) {
                                items(state.promoteSections, key = { "${it.type}:${it.id}:${it.title}" }) { sec ->
                                    Column {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 16.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = sec.title,
                                                fontSize = 17.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = jm.text,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Row(
                                                modifier = Modifier
                                                    .clip(CircleShape)
                                                    .clickable { onOpenPromoteSection(sec) }
                                                    .padding(horizontal = 6.dp, vertical = 4.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text("查看更多", fontSize = 12.5.sp, color = jm.textDim)
                                                Icon(
                                                    imageVector = Icons.Rounded.ChevronRight,
                                                    contentDescription = null,
                                                    tint = jm.textDim,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        }
                                        Spacer(Modifier.height(10.dp))
                                        LazyRow(
                                            contentPadding = PaddingValues(horizontal = 16.dp),
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            items(sec.items.take(15), key = { it.id }) { item ->
                                                AlbumGridCard(
                                                    album = item,
                                                    isFavorite = favoriteIds.contains(item.id),
                                                    store = store,
                                                    onClick = { onOpenAlbum(item.id) },
                                                    modifier = Modifier.width(114.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            DiscoverSectionTab.LATEST -> {
                val shouldLoadMore by remember(latestGridState) {
                    derivedStateOf {
                        val lastVisible = latestGridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                        state.latestItems.isNotEmpty() && state.latestCanLoadMore && !latestLoading && lastVisible >= state.latestItems.size - 6
                    }
                }
                LaunchedEffect(shouldLoadMore) {
                    if (shouldLoadMore) loadLatest(reset = false)
                }

                PullToRefreshBox(
                    isRefreshing = latestLoading && state.latestItems.isNotEmpty(),
                    onRefresh = { scope.launch { loadLatest(reset = true) } },
                    modifier = Modifier.fillMaxSize()
                ) {
                    when {
                        latestLoading && state.latestItems.isEmpty() -> LoadingStateView("正在加载最新作品…")
                        latestError != null && state.latestItems.isEmpty() -> ErrorStateView(latestError!!) {
                            scope.launch { loadLatest(reset = true) }
                        }
                        else -> {
                            LazyVerticalGrid(
                                state = latestGridState,
                                columns = GridCells.Fixed(3),
                                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 104.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                items(state.latestItems, key = { it.id }) { item ->
                                    AlbumGridCard(
                                        album = item,
                                        isFavorite = favoriteIds.contains(item.id),
                                        store = store,
                                        onClick = { onOpenAlbum(item.id) }
                                    )
                                }
                                if (latestLoading && state.latestItems.isNotEmpty()) {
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

            DiscoverSectionTab.RANKING -> {
                val shouldLoadMore by remember(rankingGridState) {
                    derivedStateOf {
                        val lastVisible = rankingGridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                        state.rankingItems.isNotEmpty() && state.rankingCanLoadMore && !rankingLoading && lastVisible >= state.rankingItems.size - 6
                    }
                }
                LaunchedEffect(shouldLoadMore) {
                    if (shouldLoadMore) loadRanking(reset = false)
                }

                Column(modifier = Modifier.fillMaxSize()) {
                    // Ranking kinds row
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        RankingKind.entries.forEach { kind ->
                            FilterChipPill(
                                label = kind.title,
                                selected = kind == state.selectedRanking,
                                onClick = {
                                    if (kind != state.selectedRanking) {
                                        state.selectedRanking = kind
                                        state.rankingItems = emptyList()
                                        state.rankingScroll.reset()
                                        scope.launch {
                                            rankingGridState.scrollToItem(0)
                                            loadRanking(reset = true)
                                        }
                                    }
                                }
                            )
                        }
                    }

                    // Categories row
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        JMComicCategory.entries.forEach { cat ->
                            FilterChipPill(
                                label = cat.title,
                                selected = cat == state.selectedCategory,
                                onClick = {
                                    if (cat != state.selectedCategory) {
                                        state.selectedCategory = cat
                                        state.rankingItems = emptyList()
                                        state.rankingScroll.reset()
                                        scope.launch {
                                            rankingGridState.scrollToItem(0)
                                            loadRanking(reset = true)
                                        }
                                    }
                                }
                            )
                        }
                    }

                    if (state.rankingFallback) {
                        Text(
                            text = "今日榜单凌晨重置暂无数据，已自动回退显示本周热门",
                            fontSize = 11.5.sp,
                            color = jm.textDim,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                        )
                    }

                    PullToRefreshBox(
                        isRefreshing = rankingLoading && state.rankingItems.isNotEmpty(),
                        onRefresh = { scope.launch { loadRanking(reset = true, forceRefresh = true) } },
                        modifier = Modifier.fillMaxSize()
                    ) {
                        when {
                            rankingLoading && state.rankingItems.isEmpty() -> LoadingStateView("正在加载榜单…")
                            rankingError != null && state.rankingItems.isEmpty() -> ErrorStateView(rankingError!!) {
                                scope.launch { loadRanking(reset = true, forceRefresh = true) }
                            }
                            else -> {
                                LazyVerticalGrid(
                                    state = rankingGridState,
                                    columns = GridCells.Fixed(3),
                                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 104.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    items(state.rankingItems, key = { it.id }) { item ->
                                        AlbumGridCard(
                                            album = item,
                                            isFavorite = favoriteIds.contains(item.id),
                                            store = store,
                                            onClick = { onOpenAlbum(item.id) }
                                        )
                                    }
                                    if (rankingLoading && state.rankingItems.isNotEmpty()) {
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
    }
}

@Composable
fun PromoteSectionScreen(
    state: PromoteMoreRouteState,
    store: LocalStore,
    onBack: () -> Unit,
    onOpenAlbum: (String) -> Unit
) {
    val section = state.section
    val jm = LocalJMColors.current
    val favorites by store.favorites.collectAsState()
    val favoriteIds = remember(favorites) { favorites.map { it.id }.toSet() }
    val gridState = rememberRestorableLazyGridState(state.scroll)

    var isLoading by remember { mutableStateOf(false) }

    suspend fun loadPage(nextPage: Int) {
        if (isLoading) return
        isLoading = true
        try {
            val (fetched, _) = store.api.promoteList(section, nextPage)
            if (nextPage == 1) {
                state.items = fetched
            } else {
                val existing = state.items.map { it.id }.toSet()
                state.items = state.items + fetched.filter { !existing.contains(it.id) }
            }
            state.page = nextPage
            state.canLoadMore = fetched.size >= 16
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            state.canLoadMore = false
        } finally {
            isLoading = false
        }
    }

    val shouldLoadMore by remember(gridState) {
        derivedStateOf {
            val lastVisible = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            state.items.isNotEmpty() && state.canLoadMore && !isLoading && lastVisible >= state.items.size - 6
        }
    }
    LaunchedEffect(shouldLoadMore) {
        if (shouldLoadMore) loadPage(state.page + 1)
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
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "返回",
                    tint = jm.text
                )
            }
            Text(
                text = section.title,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = jm.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }

        LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Fixed(3),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            items(state.items, key = { it.id }) { item ->
                AlbumGridCard(
                    album = item,
                    isFavorite = favoriteIds.contains(item.id),
                    store = store,
                    onClick = { onOpenAlbum(item.id) }
                )
            }
            if (isLoading) {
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

@Composable
fun FilterChipPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val jm = LocalJMColors.current
    Surface(
        shape = CircleShape,
        color = if (selected) jm.accent else jm.card,
        modifier = Modifier
            .clip(CircleShape)
            .clickable(onClick = onClick)
    ) {
        Text(
            text = label,
            fontSize = 12.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) jm.accentForeground else jm.text,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
        )
    }
}

@Composable
fun LoadingStateView(message: String) {
    val jm = LocalJMColors.current
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(modifier = Modifier.size(28.dp), color = jm.text)
            Spacer(Modifier.height(10.dp))
            Text(message, fontSize = 13.sp, color = jm.textDim)
        }
    }
}

@Composable
fun ErrorStateView(message: String, onRetry: () -> Unit) {
    val jm = LocalJMColors.current
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(24.dp)
        ) {
            Text(message, fontSize = 13.sp, color = jm.textDim)
            Spacer(Modifier.height(14.dp))
            Button(
                onClick = onRetry,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(containerColor = jm.accent, contentColor = jm.accentForeground)
            ) {
                Text("重试")
            }
        }
    }
}
