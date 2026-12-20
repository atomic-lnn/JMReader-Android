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
import androidx.compose.runtime.key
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
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.haze
import java.util.UUID

sealed class AppRoute {
    abstract val routeKey: String

    data object Root : AppRoute() {
        override val routeKey: String = "root"
    }

    class Search(
        val state: SearchRouteState = SearchRouteState(),
        val id: String = UUID.randomUUID().toString()
    ) : AppRoute() {
        override val routeKey: String = "search:$id"
    }

    class AlbumDetail(
        val albumId: String,
        val state: AlbumDetailRouteState = AlbumDetailRouteState(albumId),
        val id: String = UUID.randomUUID().toString()
    ) : AppRoute() {
        override val routeKey: String = "album:$albumId:$id"
    }

    class PromoteMore(
        val section: PromoteSection,
        val state: PromoteMoreRouteState = PromoteMoreRouteState(section),
        val id: String = UUID.randomUUID().toString()
    ) : AppRoute() {
        override val routeKey: String = "promote:${section.id}:$id"
    }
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
    val homeState = remember { HomeRouteState() }
    val libraryState = remember { LibraryRouteState() }
    val settingsScroll = remember { ScrollPositionHolder() }
    val backStack = remember { mutableStateListOf<AppRoute>(AppRoute.Root) }
    var readerConfig by remember { mutableStateOf<ReaderLaunchConfig?>(null) }

    val topRoute = backStack.lastOrNull() ?: AppRoute.Root

    fun pushRoute(route: AppRoute) {
        val current = backStack.lastOrNull()
        if (route is AppRoute.AlbumDetail && current is AppRoute.AlbumDetail && current.albumId == route.albumId) {
            return
        }
        backStack.add(route)
        while (backStack.size > 16) {
            backStack.removeAt(1)
        }
    }

    fun popRoute(expectedRouteKey: String? = null) {
        if (backStack.size <= 1) return
        if (expectedRouteKey != null && backStack.lastOrNull()?.routeKey != expectedRouteKey) return
        backStack.removeAt(backStack.lastIndex)
    }

    fun openSearch(keyword: String? = null, scope: SearchScope = SearchScope.ALL) {
        val trimmed = keyword?.trim().orEmpty()
        if (trimmed.isNotEmpty()) {
            val req = SearchRequest(keyword = trimmed, scope = scope)
            pushRoute(AppRoute.Search(state = SearchRouteState(initialRequest = req)))
        } else {
            if (backStack.lastOrNull() is AppRoute.Search) return
            pushRoute(AppRoute.Search())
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
        val rootHazeState = remember { HazeState() }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(jm.background)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .haze(state = rootHazeState)
            ) {
                key(topRoute.routeKey) {
                    when (val route = topRoute) {
                        is AppRoute.Root -> {
                            when (currentTab) {
                                MainTab.LIBRARY -> LibraryScreen(
                                    store = store,
                                    state = libraryState,
                                    onOpenAlbum = { id -> pushRoute(AppRoute.AlbumDetail(id)) },
                                    onOpenAuthor = { author -> openSearch(author, SearchScope.AUTHOR) },
                                    onOpenReader = { cfg -> readerConfig = cfg }
                                )
                                MainTab.DISCOVER -> HomeScreen(
                                    store = store,
                                    state = homeState,
                                    onOpenAlbum = { id -> pushRoute(AppRoute.AlbumDetail(id)) },
                                    onOpenPromoteSection = { sec -> pushRoute(AppRoute.PromoteMore(sec)) }
                                )
                                MainTab.SETTINGS -> SettingsScreen(
                                    store = store,
                                    scrollHolder = settingsScroll
                                )
                            }
                        }
                        is AppRoute.Search -> {
                            SearchScreen(
                                store = store,
                                state = route.state,
                                onBack = { popRoute(route.routeKey) },
                                onOpenAlbum = { id -> pushRoute(AppRoute.AlbumDetail(id)) }
                            )
                        }
                        is AppRoute.AlbumDetail -> {
                            AlbumDetailScreen(
                                albumId = route.albumId,
                                store = store,
                                state = route.state,
                                onBack = { popRoute(route.routeKey) },
                                onOpenAlbum = { id -> pushRoute(AppRoute.AlbumDetail(id)) },
                                onOpenSearch = { kw, sc -> openSearch(kw, sc) },
                                onOpenReader = { cfg -> readerConfig = cfg }
                            )
                        }
                        is AppRoute.PromoteMore -> {
                            PromoteSectionScreen(
                                state = route.state,
                                store = store,
                                onBack = { popRoute(route.routeKey) },
                                onOpenAlbum = { id -> pushRoute(AppRoute.AlbumDetail(id)) }
                            )
                        }
                    }
                }
            }

            if (topRoute is AppRoute.Root && readerConfig == null) {
                FloatingBottomDock(
                    currentTab = currentTab,
                    onSelectTab = { currentTab = it },
                    onOpenSearch = { openSearch() },
                    hazeState = rootHazeState,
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
                    hazeState = rootHazeState,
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
