package com.jmreader.android.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.jmreader.android.core.LocalStore
import com.jmreader.android.core.PromoteSection
import com.jmreader.android.core.ReaderLaunchConfig
import com.jmreader.android.core.SearchRequest
import com.jmreader.android.core.SearchScope
import com.jmreader.android.ui.components.AppLockOverlay
import com.jmreader.android.ui.components.ClipboardCodeBanner
import com.jmreader.android.ui.components.FloatingBottomDock
import com.jmreader.android.ui.components.MainTab
import com.jmreader.android.ui.screens.AlbumDetailScreen
import com.jmreader.android.ui.screens.HomeScreen
import com.jmreader.android.ui.screens.LibraryScreen
import com.jmreader.android.ui.screens.PromoteSectionScreen
import com.jmreader.android.ui.screens.ReaderScreen
import com.jmreader.android.ui.screens.SearchScreen
import com.jmreader.android.ui.screens.SettingsScreen
import com.jmreader.android.ui.theme.JMReaderTheme
import com.jmreader.android.ui.theme.LocalJMColors

sealed class AppRoute {
    data object Root : AppRoute()
    data object Search : AppRoute()
    data class AlbumDetail(val albumId: String) : AppRoute()
    data class PromoteMore(val section: PromoteSection) : AppRoute()
}

@Composable
fun JMReaderApp(
    store: LocalStore,
    detectedClipboardCode: String?,
    onClearClipboardCode: () -> Unit,
    isLocked: Boolean,
    onUnlockRequest: () -> Unit
) {
    val settings by store.settings.collectAsState()
    var currentTab by remember { mutableStateOf(MainTab.DISCOVER) }
    val backStack = remember { mutableStateListOf<AppRoute>(AppRoute.Root) }
    var searchRequest by remember { mutableStateOf<SearchRequest?>(null) }
    var readerConfig by remember { mutableStateOf<ReaderLaunchConfig?>(null) }

    val topRoute = backStack.lastOrNull() ?: AppRoute.Root

    fun pushRoute(route: AppRoute) {
        backStack.add(route)
    }

    fun popRoute() {
        if (backStack.size > 1) {
            backStack.removeAt(backStack.lastIndex)
        }
    }

    fun openSearch(keyword: String? = null, scope: SearchScope = SearchScope.ALL) {
        if (!keyword.isNullOrBlank()) {
            searchRequest = SearchRequest(keyword = keyword, scope = scope)
        }
        val searchIdx = backStack.indexOfLast { it is AppRoute.Search }
        if (searchIdx >= 0) {
            while (backStack.lastIndex > searchIdx) {
                backStack.removeAt(backStack.lastIndex)
            }
        } else {
            pushRoute(AppRoute.Search)
        }
    }

    BackHandler(enabled = readerConfig != null || backStack.size > 1) {
        if (readerConfig != null) {
            readerConfig = null
        } else {
            popRoute()
        }
    }

    LaunchedEffect(isLocked) {
        if (isLocked) {
            onUnlockRequest()
        }
    }

    JMReaderTheme(preference = settings.theme) {
        val jm = LocalJMColors.current
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(jm.background)
        ) {
            when (val route = topRoute) {
                is AppRoute.Root -> {
                    when (currentTab) {
                        MainTab.LIBRARY -> LibraryScreen(
                            store = store,
                            onOpenAlbum = { id -> pushRoute(AppRoute.AlbumDetail(id)) },
                            onOpenReader = { cfg -> readerConfig = cfg }
                        )
                        MainTab.DISCOVER -> HomeScreen(
                            store = store,
                            onOpenAlbum = { id -> pushRoute(AppRoute.AlbumDetail(id)) },
                            onOpenPromoteSection = { sec -> pushRoute(AppRoute.PromoteMore(sec)) }
                        )
                        MainTab.SETTINGS -> SettingsScreen(store = store)
                    }
                }
                is AppRoute.Search -> {
                    SearchScreen(
                        store = store,
                        incomingRequest = searchRequest,
                        onConsumeRequest = { searchRequest = null },
                        onBack = { popRoute() },
                        onOpenAlbum = { id -> pushRoute(AppRoute.AlbumDetail(id)) }
                    )
                }
                is AppRoute.AlbumDetail -> {
                    AlbumDetailScreen(
                        albumId = route.albumId,
                        store = store,
                        onBack = { popRoute() },
                        onOpenSearch = { kw, sc -> openSearch(kw, sc) },
                        onOpenReader = { cfg -> readerConfig = cfg }
                    )
                }
                is AppRoute.PromoteMore -> {
                    PromoteSectionScreen(
                        section = route.section,
                        store = store,
                        onBack = { popRoute() },
                        onOpenAlbum = { id -> pushRoute(AppRoute.AlbumDetail(id)) }
                    )
                }
            }

            if (topRoute is AppRoute.Root && readerConfig == null) {
                FloatingBottomDock(
                    currentTab = currentTab,
                    onSelectTab = { currentTab = it },
                    onOpenSearch = { openSearch() },
                    modifier = Modifier.align(Alignment.BottomCenter)
                )
            }

            if (!detectedClipboardCode.isNullOrBlank() && readerConfig == null && !isLocked) {
                ClipboardCodeBanner(
                    code = detectedClipboardCode,
                    onOpen = {
                        val code = detectedClipboardCode
                        onClearClipboardCode()
                        pushRoute(AppRoute.AlbumDetail(code))
                    },
                    onDismiss = onClearClipboardCode,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .statusBarsPadding()
                        .padding(top = 8.dp)
                )
            }

            val activeReader = readerConfig
            if (activeReader != null) {
                ReaderScreen(
                    config = activeReader,
                    store = store,
                    onClose = { readerConfig = null }
                )
            }

            if (isLocked) {
                AppLockOverlay(onUnlockClick = onUnlockRequest)
            }
        }
    }
}
