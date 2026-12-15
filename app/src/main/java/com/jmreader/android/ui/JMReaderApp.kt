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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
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
import java.util.UUID

sealed class AppRoute {
    abstract val routeKey: String

    data object Root : AppRoute() {
        override val routeKey: String = "root"
    }

    data class Search(
        val initialRequest: SearchRequest? = null,
        val id: String = UUID.randomUUID().toString()
    ) : AppRoute() {
        override val routeKey: String = "search:$id"
    }

    data class AlbumDetail(
        val albumId: String,
        val id: String = UUID.randomUUID().toString()
    ) : AppRoute() {
        override val routeKey: String = "album:$albumId:$id"
    }

    data class PromoteMore(
        val section: PromoteSection,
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
    val focusManager = LocalFocusManager.current
    var currentTab by remember { mutableStateOf(MainTab.DISCOVER) }
    val visitedTabs = remember { mutableStateListOf(MainTab.DISCOVER) }
    val backStack = remember { mutableStateListOf<AppRoute>(AppRoute.Root) }
    var readerConfig by remember { mutableStateOf<ReaderLaunchConfig?>(null) }

    val topRoute = backStack.lastOrNull() ?: AppRoute.Root

    fun pushRoute(route: AppRoute) {
        val current = backStack.lastOrNull()
        if (route is AppRoute.AlbumDetail && current is AppRoute.AlbumDetail && current.albumId == route.albumId) {
            return
        }
        backStack.add(route)
        while (backStack.size > 12) {
            backStack.removeAt(1)
        }
    }

    fun popRoute() {
        if (backStack.size > 1) {
            backStack.removeAt(backStack.lastIndex)
        }
    }

    fun openSearch(keyword: String? = null, scope: SearchScope = SearchScope.ALL) {
        val trimmed = keyword?.trim().orEmpty()
        if (trimmed.isNotEmpty()) {
            pushRoute(AppRoute.Search(initialRequest = SearchRequest(keyword = trimmed, scope = scope)))
        } else {
            if (backStack.lastOrNull() is AppRoute.Search) return
            pushRoute(AppRoute.Search())
        }
    }

    LaunchedEffect(topRoute.routeKey) {
        focusManager.clearFocus(force = true)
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
            Box(modifier = Modifier.fillMaxSize()) {
                backStack.forEachIndexed { index, route ->
                val isTop = index == backStack.lastIndex
                key(route.routeKey) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .zIndex(index.toFloat())
                            .background(jm.background)
                            .alpha(if (isTop) 1f else 0f)
                            .then(
                                if (!isTop) {
                                    Modifier.pointerInput(Unit) {
                                        awaitPointerEventScope {
                                            while (true) {
                                                awaitPointerEvent(PointerEventPass.Initial)
                                                    .changes
                                                    .forEach { it.consume() }
                                            }
                                        }
                                    }
                                } else {
                                    Modifier
                                }
                            )
                    ) {
                        when (route) {
                            is AppRoute.Root -> {
                                Box(modifier = Modifier.fillMaxSize()) {
                                    visitedTabs.forEach { tab ->
                                        val isCurrentTab = tab == currentTab
                                        key(tab) {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .zIndex(if (isCurrentTab) 1f else 0f)
                                                    .background(jm.background)
                                                    .alpha(if (isCurrentTab) 1f else 0f)
                                                    .then(
                                                        if (!isCurrentTab) {
                                                            Modifier.pointerInput(Unit) {
                                                                awaitPointerEventScope {
                                                                    while (true) {
                                                                        awaitPointerEvent(PointerEventPass.Initial)
                                                                            .changes
                                                                            .forEach { it.consume() }
                                                                    }
                                                                }
                                                            }
                                                        } else {
                                                            Modifier
                                                        }
                                                    )
                                            ) {
                                                when (tab) {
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
                                        }
                                    }
                                }
                            }
                            is AppRoute.Search -> {
                                SearchScreen(
                                    store = store,
                                    initialRequest = route.initialRequest,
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
                    }
                }
            }
            }

            if (topRoute is AppRoute.Root && readerConfig == null) {
                FloatingBottomDock(
                    currentTab = currentTab,
                    onSelectTab = { tab ->
                        if (!visitedTabs.contains(tab)) {
                            visitedTabs.add(tab)
                        }
                        currentTab = tab
                    },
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
