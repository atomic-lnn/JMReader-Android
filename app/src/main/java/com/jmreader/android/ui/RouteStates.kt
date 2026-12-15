package com.jmreader.android.ui

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.jmreader.android.core.AlbumDetail
import com.jmreader.android.core.AlbumSummary
import com.jmreader.android.core.DiscoverSectionTab
import com.jmreader.android.core.JMComicCategory
import com.jmreader.android.core.PromoteSection
import com.jmreader.android.core.RankingKind
import com.jmreader.android.core.SearchOrder
import com.jmreader.android.core.SearchRequest
import com.jmreader.android.core.SearchScope
import com.jmreader.android.core.SearchTimeRange

class ScrollPositionHolder(
    var index: Int = 0,
    var offset: Int = 0
) {
    var version by mutableIntStateOf(0)
        private set

    fun reset() {
        index = 0
        offset = 0
        version++
    }
}

@Composable
fun rememberRestorableLazyListState(holder: ScrollPositionHolder): LazyListState {
    val capturedVersion = holder.version
    val state = remember(holder, capturedVersion) {
        LazyListState(
            firstVisibleItemIndex = holder.index,
            firstVisibleItemScrollOffset = holder.offset
        )
    }
    LaunchedEffect(state, holder, capturedVersion) {
        snapshotFlow {
            Triple(
                state.layoutInfo.totalItemsCount,
                state.firstVisibleItemIndex,
                state.firstVisibleItemScrollOffset
            )
        }.collect { (total, idx, off) ->
            if (total > 0 && holder.version == capturedVersion) {
                holder.index = idx
                holder.offset = off
            }
        }
    }
    DisposableEffect(state, holder, capturedVersion) {
        onDispose {
            if (state.layoutInfo.totalItemsCount > 0 && holder.version == capturedVersion) {
                holder.index = state.firstVisibleItemIndex
                holder.offset = state.firstVisibleItemScrollOffset
            }
        }
    }
    return state
}

@Composable
fun rememberRestorableLazyGridState(holder: ScrollPositionHolder): LazyGridState {
    val capturedVersion = holder.version
    val state = remember(holder, capturedVersion) {
        LazyGridState(
            firstVisibleItemIndex = holder.index,
            firstVisibleItemScrollOffset = holder.offset
        )
    }
    LaunchedEffect(state, holder, capturedVersion) {
        snapshotFlow {
            Triple(
                state.layoutInfo.totalItemsCount,
                state.firstVisibleItemIndex,
                state.firstVisibleItemScrollOffset
            )
        }.collect { (total, idx, off) ->
            if (total > 0 && holder.version == capturedVersion) {
                holder.index = idx
                holder.offset = off
            }
        }
    }
    DisposableEffect(state, holder, capturedVersion) {
        onDispose {
            if (state.layoutInfo.totalItemsCount > 0 && holder.version == capturedVersion) {
                holder.index = state.firstVisibleItemIndex
                holder.offset = state.firstVisibleItemScrollOffset
            }
        }
    }
    return state
}

class HomeRouteState {
    var activeTab by mutableStateOf(DiscoverSectionTab.PROMOTE)

    val promoteScroll = ScrollPositionHolder()
    var promoteSections by mutableStateOf<List<PromoteSection>>(emptyList())

    val latestScroll = ScrollPositionHolder()
    var latestItems by mutableStateOf<List<AlbumSummary>>(emptyList())
    var latestPage by mutableIntStateOf(1)
    var latestCanLoadMore by mutableStateOf(true)

    val rankingScroll = ScrollPositionHolder()
    var selectedRanking by mutableStateOf(RankingKind.WEEK)
    var selectedCategory by mutableStateOf(JMComicCategory.ALL)
    var rankingItems by mutableStateOf<List<AlbumSummary>>(emptyList())
    var rankingPage by mutableIntStateOf(1)
    var rankingCanLoadMore by mutableStateOf(true)
    var rankingFallback by mutableStateOf(false)
}

class LibraryRouteState {
    var subTab by mutableIntStateOf(0)
    var filterQuery by mutableStateOf("")
    val favScroll = ScrollPositionHolder()
    val authorScroll = ScrollPositionHolder()
    val histScroll = ScrollPositionHolder()
    val dlScroll = ScrollPositionHolder()
}

class PromoteMoreRouteState(val section: PromoteSection) {
    val scroll = ScrollPositionHolder()
    var items by mutableStateOf(section.items)
    var page by mutableIntStateOf(1)
    var canLoadMore by mutableStateOf(true)
}

class SearchRouteState(val initialRequest: SearchRequest? = null) {
    val scroll = ScrollPositionHolder()
    var query by mutableStateOf(initialRequest?.keyword ?: "")
    var searchScope by mutableStateOf(initialRequest?.scope ?: SearchScope.ALL)
    var effectiveScope by mutableStateOf<SearchScope?>(null)
    var searchOrder by mutableStateOf(SearchOrder.LATEST)
    var timeRange by mutableStateOf(SearchTimeRange.ALL)
    var activeCategory by mutableStateOf<JMComicCategory?>(null)

    var hotTags by mutableStateOf<List<String>>(emptyList())
    var results by mutableStateOf<List<AlbumSummary>>(emptyList())
    var page by mutableIntStateOf(1)
    var canLoadMore by mutableStateOf(false)
    var errorMsg by mutableStateOf<String?>(null)
    var hasSearched by mutableStateOf(initialRequest != null)
    var initialSearchTriggered by mutableStateOf(false)
}

class AlbumDetailRouteState(val albumId: String) {
    val scroll = ScrollPositionHolder()
    var detail by mutableStateOf<AlbumDetail?>(null)
    var descending by mutableStateOf(false)
    var chapterFilter by mutableStateOf("")
}
