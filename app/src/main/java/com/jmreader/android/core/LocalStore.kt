package com.jmreader.android.core

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

class LocalStore(context: Context) {
    val appContext: Context = context.applicationContext
    val dataRoot = File(appContext.filesDir, "JMReaderData").apply { mkdirs() }
    val downloadsRoot = File(dataRoot, "downloads").apply { mkdirs() }
    val cacheRoot = File(appContext.cacheDir, "JMReaderCache").apply { mkdirs() }
    private val stateFile = File(dataRoot, "state.json")

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val prefs = appContext.getSharedPreferences("jmreader_prefs", Context.MODE_PRIVATE)
    private val authPrefs = appContext.getSharedPreferences("jmreader_auth", Context.MODE_PRIVATE)
    private var state: PersistedState = loadInitialState()
    val api: JMAPIClient = JMAPIClient(
        initialSettings = state.settings,
        cacheRoot = cacheRoot,
        prefs = prefs,
        initialAuthAVS = authPrefs.getString("avs", null),
        initialAuthJWT = authPrefs.getString("jwt", null),
        initialDynamicDomains = state.cachedAPIDomains,
        initialDynamicImageDomains = state.cachedImageDomains
    )

    private val _settings = MutableStateFlow(state.settings)
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private val _userProfile = MutableStateFlow<JMUserProfile?>(
        if (!authPrefs.getString("avs", null).isNullOrBlank()) state.userProfile else null
    )
    val userProfile: StateFlow<JMUserProfile?> = _userProfile.asStateFlow()
    val isLoggedIn: Boolean get() = _userProfile.value != null && api.hasAuth()

    private val _favorites = MutableStateFlow<List<FavoriteItem>>(emptyList())
    val favorites: StateFlow<List<FavoriteItem>> = _favorites.asStateFlow()

    private val _favoriteAuthors = MutableStateFlow<List<FavoriteAuthorItem>>(emptyList())
    val favoriteAuthors: StateFlow<List<FavoriteAuthorItem>> = _favoriteAuthors.asStateFlow()

    private val _history = MutableStateFlow<List<ReadingProgress>>(emptyList())
    val history: StateFlow<List<ReadingProgress>> = _history.asStateFlow()

    private val _searches = MutableStateFlow<List<String>>(emptyList())
    val searches: StateFlow<List<String>> = _searches.asStateFlow()

    private val _downloadedAlbums = MutableStateFlow<List<DownloadedAlbum>>(emptyList())
    val downloadedAlbums: StateFlow<List<DownloadedAlbum>> = _downloadedAlbums.asStateFlow()

    private val _activeDownloads = MutableStateFlow<List<DownloadTaskState>>(emptyList())
    val activeDownloads: StateFlow<List<DownloadTaskState>> = _activeDownloads.asStateFlow()

    private val _bookmarks = MutableStateFlow<List<BookmarkItem>>(emptyList())
    val bookmarks: StateFlow<List<BookmarkItem>> = _bookmarks.asStateFlow()

    private val _lastDomainRefreshMs = MutableStateFlow<Long?>(null)
    val lastDomainRefreshMs: StateFlow<Long?> = _lastDomainRefreshMs.asStateFlow()

    private val _cacheSizeBytes = MutableStateFlow(0L)
    val cacheSizeBytes: StateFlow<Long> = _cacheSizeBytes.asStateFlow()

    private val _cacheFileCount = MutableStateFlow(0)
    val cacheFileCount: StateFlow<Int> = _cacheFileCount.asStateFlow()

    private val downloadJobs = mutableMapOf<String, Job>()
    private val downloadPlans = mutableMapOf<String, Pair<AlbumDetail, List<ChapterItem>>>()
    private val pausedTaskIds = mutableSetOf<String>()
    private var pendingSaveJob: Job? = null

    init {
        if (state.domainsUpdatedAt > 0.0) {
            _lastDomainRefreshMs.value = (state.domainsUpdatedAt * 1000.0).toLong()
        }
        syncPublished()
        scope.launch {
            if (state.cachedAPIDomains.isNotEmpty()) {
                api.setDynamicDomains(state.cachedAPIDomains)
            }
            if (state.cachedImageDomains.isNotEmpty()) {
                api.setDynamicImageDomains(state.cachedImageDomains)
            }
            refreshCacheStats()
            refreshDynamicDomainsIfNeeded(force = false)
            syncServerSettingIfNeeded(force = false)
            trimCacheIfNeeded()
        }
    }

    private fun loadInitialState(): PersistedState {
        if (!stateFile.exists()) return PersistedState()
        return runCatching {
            val raw = stateFile.readText(Charsets.UTF_8)
            PersistedState.fromJson(JSONObject(raw))
        }.getOrDefault(PersistedState())
    }

    private fun syncPublished() {
        _settings.value = state.settings
        _userProfile.value = if (api.hasAuth()) state.userProfile else null
        _favorites.value = state.favorites.values.sortedByDescending { it.added }
        _favoriteAuthors.value = state.favoriteAuthors.values.sortedByDescending { it.added }
        _history.value = state.history.values.sortedByDescending { it.updated }
        _searches.value = state.searches.toList()
        _downloadedAlbums.value = state.downloads.values.sortedByDescending { it.updatedAt }
        _bookmarks.value = state.bookmarks.sortedByDescending { it.createdAt }
    }

    private fun scheduleSave() {
        pendingSaveJob?.cancel()
        val jsonText = state.toJson().toString()
        pendingSaveJob = scope.launch(Dispatchers.IO) {
            delay(600)
            writeStateAtomic(jsonText)
        }
    }

    fun flushSave() {
        pendingSaveJob?.cancel()
        pendingSaveJob = null
        val jsonText = state.toJson().toString()
        scope.launch(Dispatchers.IO) {
            writeStateAtomic(jsonText)
        }
    }

    private fun writeStateAtomic(jsonText: String) {
        runCatching {
            val tmp = File(dataRoot, "state.json.tmp")
            tmp.writeText(jsonText, Charsets.UTF_8)
            if (stateFile.exists()) stateFile.delete()
            tmp.renameTo(stateFile)
        }
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        val next = transform(state.settings)
        state = state.copy(settings = next)
        _settings.value = next
        scheduleSave()
        scope.launch { api.updateSettings(next) }
    }

    // MARK: - Official JM Account Auth & Cloud Sync

    suspend fun login(username: String, password: String): JMUserProfile {
        val (profile, avs, jwt) = api.login(username, password)
        authPrefs.edit()
            .putString("avs", avs)
            .apply { if (jwt != null) putString("jwt", jwt) else remove("jwt") }
            .apply()
        state = state.copy(userProfile = profile)
        _userProfile.value = profile
        flushSave()
        return profile
    }

    suspend fun loginWithAVS(rawInput: String): JMUserProfile {
        val (profile, avs) = api.loginWithAVS(rawInput)
        authPrefs.edit().putString("avs", avs).remove("jwt").apply()
        state = state.copy(userProfile = profile)
        _userProfile.value = profile
        flushSave()
        return profile
    }

    suspend fun logout() {
        authPrefs.edit().clear().apply()
        api.clearAuth()
        state = state.copy(userProfile = null)
        _userProfile.value = null
        flushSave()
    }

    suspend fun dailyCheckin(): JMDailyCheckinResult {
        val uid = _userProfile.value?.uid.orEmpty()
        return api.dailyCheckin(uid)
    }

    fun syncCloudFavoritesToLocal(items: List<AlbumSummary>): Int {
        var added = 0
        val now = System.currentTimeMillis() / 1000.0
        for (item in items) {
            if (!state.favorites.containsKey(item.id)) {
                state.favorites[item.id] = FavoriteItem(
                    id = item.id,
                    title = item.title,
                    authors = if (item.author.isNotBlank()) listOf(item.author) else emptyList(),
                    added = now
                )
                added++
            }
        }
        if (added > 0) {
            syncPublished()
            scheduleSave()
        }
        return added
    }

    // MARK: - Per-Book Reader Display Override

    fun bookDisplay(albumId: String): BookDisplay? = state.bookDisplays[albumId]

    fun setBookDisplay(albumId: String, display: BookDisplay?) {
        if (display == null) {
            state.bookDisplays.remove(albumId)
        } else {
            state.bookDisplays[albumId] = display
        }
        scheduleSave()
    }

    suspend fun syncServerSettingIfNeeded(force: Boolean = false): JMServerSetting? {
        val setting = runCatching { api.syncServerSetting(forceRefresh = force) }.getOrNull() ?: return null
        if (setting.imageHosts.isNotEmpty() && setting.imageHosts != state.cachedImageDomains) {
            state = state.copy(cachedImageDomains = setting.imageHosts)
            scheduleSave()
        }
        return setting
    }

    val favoriteIdSet: Set<String>
        get() = state.favorites.keys.toSet()

    fun isFavorite(aid: String): Boolean = state.favorites.containsKey(aid)

    fun toggleFavorite(id: String, title: String, authors: List<String> = emptyList()): Boolean {
        return if (state.favorites.containsKey(id)) {
            state.favorites.remove(id)
            syncPublished()
            scheduleSave()
            false
        } else {
            state.favorites[id] = FavoriteItem(
                id = id,
                title = title,
                authors = authors,
                added = System.currentTimeMillis() / 1000.0
            )
            syncPublished()
            scheduleSave()
            true
        }
    }

    fun isFavoriteAuthor(name: String): Boolean {
        val key = name.trim()
        if (key.isEmpty()) return false
        return state.favoriteAuthors.containsKey(key)
    }

    fun toggleFavoriteAuthor(name: String, sampleAlbumId: String = ""): Boolean {
        val key = name.trim()
        if (key.isEmpty()) return false
        return if (state.favoriteAuthors.containsKey(key)) {
            state.favoriteAuthors.remove(key)
            syncPublished()
            scheduleSave()
            false
        } else {
            state.favoriteAuthors[key] = FavoriteAuthorItem(
                name = key,
                sampleAlbumId = sampleAlbumId.trim(),
                added = System.currentTimeMillis() / 1000.0
            )
            syncPublished()
            scheduleSave()
            true
        }
    }

    fun removeFavoriteAuthor(name: String) {
        val key = name.trim()
        if (key.isEmpty()) return
        if (state.favoriteAuthors.remove(key) != null) {
            syncPublished()
            scheduleSave()
        }
    }

    fun progress(aid: String): ReadingProgress? = state.history[aid]

    fun saveProgress(entry: ReadingProgress) {
        if (!state.settings.recordHistory) return
        val item = entry.copy(updated = System.currentTimeMillis() / 1000.0)
        state.history[item.id] = item
        if (state.history.size > 200) {
            val keep = state.history.values.sortedByDescending { it.updated }.take(200)
            state.history.clear()
            keep.forEach { state.history[it.id] = it }
        }
        _history.value = state.history.values.sortedByDescending { it.updated }
        scheduleSave()
    }

    fun clearHistory() {
        state.history.clear()
        syncPublished()
        scheduleSave()
    }

    fun addSearch(keyword: String) {
        val kw = keyword.trim()
        if (kw.isEmpty()) return
        state.searches.removeAll { it == kw }
        state.searches.add(0, kw)
        if (state.searches.size > 12) {
            val trimmed = state.searches.take(12)
            state.searches.clear()
            state.searches.addAll(trimmed)
        }
        syncPublished()
        scheduleSave()
    }

    fun clearSearches() {
        state.searches.clear()
        syncPublished()
        scheduleSave()
    }

    fun bookmarksFor(albumId: String): List<BookmarkItem> =
        _bookmarks.value.filter { it.albumId == albumId }

    fun isBookmarked(albumId: String, chapterId: String, page: Int): Boolean =
        state.bookmarks.any { it.albumId == albumId && it.chapterId == chapterId && it.page == page }

    fun toggleBookmark(
        albumId: String,
        albumTitle: String,
        chapterId: String,
        chapterIndex: Int,
        chapterTitle: String,
        page: Int
    ): Boolean {
        val idx = state.bookmarks.indexOfFirst {
            it.albumId == albumId && it.chapterId == chapterId && it.page == page
        }
        return if (idx >= 0) {
            state.bookmarks.removeAt(idx)
            syncPublished()
            scheduleSave()
            false
        } else {
            state.bookmarks.add(
                0,
                BookmarkItem(
                    id = UUID.randomUUID().toString(),
                    albumId = albumId,
                    albumTitle = albumTitle,
                    chapterId = chapterId,
                    chapterIndex = chapterIndex,
                    chapterTitle = chapterTitle,
                    page = page,
                    createdAt = System.currentTimeMillis() / 1000.0
                )
            )
            syncPublished()
            scheduleSave()
            true
        }
    }

    fun removeBookmark(id: String) {
        state.bookmarks.removeAll { it.id == id }
        syncPublished()
        scheduleSave()
    }

    suspend fun refreshDynamicDomainsIfNeeded(force: Boolean = false): List<String>? {
        if (!force) {
            if (!state.settings.autoRefreshDomains) return null
            val ageSec = (System.currentTimeMillis() / 1000.0) - state.domainsUpdatedAt
            if (ageSec < 86400.0 && state.cachedAPIDomains.isNotEmpty()) return null
        }
        val domains = runCatching { api.refreshDynamicDomains() }.getOrNull() ?: return null
        if (domains.isEmpty()) return null
        val nowSec = System.currentTimeMillis() / 1000.0
        state = state.copy(cachedAPIDomains = domains, domainsUpdatedAt = nowSec)
        _lastDomainRefreshMs.value = (nowSec * 1000.0).toLong()
        scheduleSave()
        return domains
    }

    fun localFile(albumId: String, relativePath: String): File =
        File(File(downloadsRoot, albumId), relativePath)

    fun localCoverFile(album: DownloadedAlbum): File? {
        val cover = File(File(downloadsRoot, album.id), "cover.jpg")
        if (cover.exists()) return cover
        val firstRel = album.chapters.firstOrNull()?.files?.firstOrNull() ?: return null
        return localFile(album.id, firstRel)
    }

    fun clearFinishedDownloads() {
        val active = _activeDownloads.value.filter {
            it.status == DownloadTaskState.Status.RUNNING || it.status == DownloadTaskState.Status.PAUSED
        }
        val activeIds = active.map { it.id }.toSet()
        downloadPlans.keys.retainAll(activeIds)
        _activeDownloads.value = active
    }

    fun startDownload(album: AlbumDetail, selectedChapterIds: Set<String>? = null) {
        if (_activeDownloads.value.any { it.albumId == album.id && it.status == DownloadTaskState.Status.RUNNING }) {
            return
        }
        val chapters = if (!selectedChapterIds.isNullOrEmpty()) {
            album.chapters.filter { selectedChapterIds.contains(it.id) }
        } else {
            album.chapters
        }
        if (chapters.isEmpty()) return

        val taskId = UUID.randomUUID().toString()
        val jobState = DownloadTaskState(
            id = taskId,
            albumId = album.id,
            title = album.title,
            status = DownloadTaskState.Status.RUNNING,
            chapterIndex = 0,
            chapterTotal = chapters.size,
            donePages = 0,
            totalPages = 0,
            failedPages = 0,
            errorMessage = ""
        )
        downloadPlans[taskId] = album to chapters
        _activeDownloads.value = listOf(jobState) + _activeDownloads.value

        downloadJobs[taskId] = scope.launch {
            runDownload(taskId, album, chapters)
        }
    }

    fun pauseDownload(taskId: String) {
        pausedTaskIds.add(taskId)
        downloadJobs.remove(taskId)?.cancel()
        updateDownloadState(taskId) { it.copy(status = DownloadTaskState.Status.PAUSED) }
    }

    fun resumeDownload(taskId: String) {
        val plan = downloadPlans[taskId] ?: return
        if (downloadJobs.containsKey(taskId)) return
        pausedTaskIds.remove(taskId)
        updateDownloadState(taskId) {
            it.copy(status = DownloadTaskState.Status.RUNNING, failedPages = 0, errorMessage = "")
        }
        downloadJobs[taskId] = scope.launch {
            runDownload(taskId, plan.first, plan.second)
        }
    }

    fun cancelDownload(taskId: String) {
        pausedTaskIds.remove(taskId)
        downloadPlans.remove(taskId)
        downloadJobs.remove(taskId)?.cancel()
        updateDownloadState(taskId) { it.copy(status = DownloadTaskState.Status.CANCELLED) }
    }

    fun deleteDownloadedAlbum(id: String) {
        File(downloadsRoot, id).deleteRecursively()
        state.downloads.remove(id)
        syncPublished()
        scheduleSave()
    }

    private suspend fun runDownload(taskId: String, album: AlbumDetail, chapters: List<ChapterItem>) {
        val albumDir = File(downloadsRoot, album.id).apply { mkdirs() }
        val coverDest = File(albumDir, "cover.jpg")
        if (!coverDest.exists()) {
            runCatching {
                val coverBytes = api.fetchCoverData(album.id)
                withContext(Dispatchers.IO) { coverDest.writeBytes(coverBytes) }
            }
        }

        val existingChapters = mutableMapOf<String, DownloadedChapter>()
        state.downloads[album.id]?.chapters?.forEach { existingChapters[it.id] = it }

        var totalPages = 0
        var donePages = 0
        var failedPages = 0

        try {
            for ((seq, ch) in chapters.withIndex()) {
                currentCoroutineContext().ensureActive()
                updateDownloadState(taskId) { it.copy(chapterIndex = seq + 1) }

                val photo = api.chapter(ch.id)
                totalPages += photo.imageNames.size
                updateDownloadState(taskId) { it.copy(totalPages = totalPages) }

                val folderName = "%03d_%s".format(ch.index, ch.id)
                val chDir = File(albumDir, folderName).apply { mkdirs() }
                val fileSlots = arrayOfNulls<String>(photo.imageNames.size)
                val pending = mutableListOf<Triple<Int, String, File>>()
                val pendingPaths = mutableMapOf<Int, String>()

                withContext(Dispatchers.IO) {
                    for ((pIdx, imgName) in photo.imageNames.withIndex()) {
                        val fileName = "%04d.jpg".format(pIdx + 1)
                        val relPath = "$folderName/$fileName"
                        val destFile = File(chDir, fileName)
                        if (OfflineExportHelper.isValidImageFile(destFile)) {
                            fileSlots[pIdx] = relPath
                            donePages++
                        } else {
                            pending.add(Triple(pIdx, imgName, destFile))
                            pendingPaths[pIdx] = relPath
                        }
                    }
                }
                updateDownloadState(taskId) { it.copy(donePages = donePages) }

                if (pending.isNotEmpty()) {
                    val sem = Semaphore(3)
                    coroutineScope {
                        pending.map { (pIdx, imgName, destFile) ->
                            async(Dispatchers.IO) {
                                sem.withPermit {
                                    val ok = downloadOnePage(photo.id, imgName, photo.scrambleId, destFile)
                                    withContext(Dispatchers.Main.immediate) {
                                        if (ok) {
                                            fileSlots[pIdx] = pendingPaths[pIdx]
                                        } else {
                                            failedPages++
                                        }
                                        donePages++
                                        updateDownloadState(taskId) {
                                            it.copy(donePages = donePages, failedPages = failedPages)
                                        }
                                    }
                                }
                            }
                        }.awaitAll()
                    }
                }

                // 始终保留每页完整槽位路径，避免个别坏页导致后续页码错位
                val allExpectedPaths = DownloadedChapter.paths(folderName, photo.imageNames.size)
                val savedCount = fileSlots.count { it != null }
                if (savedCount > 0 || allExpectedPaths.isNotEmpty()) {
                    existingChapters[ch.id] = DownloadedChapter(
                        id = ch.id,
                        title = ch.title,
                        index = ch.index,
                        files = allExpectedPaths,
                        expectedCount = photo.imageNames.size
                    )
                    val sorted = existingChapters.values.sortedBy { it.index }
                    state.downloads[album.id] = DownloadedAlbum(
                        id = album.id,
                        title = album.title,
                        chapters = sorted,
                        updatedAt = System.currentTimeMillis() / 1000.0
                    )
                    syncPublished()
                    scheduleSave()
                }
            }

            downloadPlans.remove(taskId)
            updateDownloadState(taskId) {
                if (it.status == DownloadTaskState.Status.RUNNING) {
                    it.copy(status = DownloadTaskState.Status.DONE)
                } else {
                    it
                }
            }
        } catch (t: Throwable) {
            if (t is kotlinx.coroutines.CancellationException) {
                val isPaused = pausedTaskIds.contains(taskId)
                updateDownloadState(taskId) {
                    it.copy(status = if (isPaused) DownloadTaskState.Status.PAUSED else DownloadTaskState.Status.CANCELLED)
                }
            } else {
                updateDownloadState(taskId) {
                    it.copy(status = DownloadTaskState.Status.FAILED, errorMessage = t.message ?: "下载失败")
                }
            }
        } finally {
            downloadJobs.remove(taskId)
        }
    }

    private suspend fun downloadOnePage(
        photoId: String,
        imageName: String,
        scrambleId: Int,
        destFile: File
    ): Boolean {
        for (attempt in 0 until 3) {
            val data = runCatching {
                api.fetchPageData(photoId, imageName, scrambleId)
            }.getOrNull()
            if (data != null && data.size >= 512) {
                withContext(Dispatchers.IO) { destFile.writeBytes(data) }
                if (OfflineExportHelper.isValidImageFile(destFile)) return true
                withContext(Dispatchers.IO) { destFile.delete() }
            }
            if (attempt < 2) delay(400L * (attempt + 1))
        }
        return false
    }

    private fun updateDownloadState(taskId: String, mutate: (DownloadTaskState) -> DownloadTaskState) {
        _activeDownloads.value = _activeDownloads.value.map { if (it.id == taskId) mutate(it) else it }
    }

    suspend fun downloadedAlbumSizeBytes(id: String): Long = withContext(Dispatchers.IO) {
        val dir = File(downloadsRoot, id)
        if (!dir.exists()) return@withContext 0L
        dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    data class RepairReport(val total: Int, val broken: Int, val repaired: Int, val failed: Int)

    suspend fun verifyAndRepairDownloadedAlbum(id: String): RepairReport {
        val album = state.downloads[id] ?: return RepairReport(0, 0, 0, 0)
        val albumDir = File(downloadsRoot, id)
        var total = 0
        var broken = 0
        var repaired = 0
        var failed = 0
        val updatedChapters = mutableListOf<DownloadedChapter>()
        var changed = false

        for (rawCh in album.chapters) {
            val photo = if (rawCh.expectedCount == null) runCatching { api.chapter(rawCh.id) }.getOrNull() else null
            val ch = rawCh.normalized(remoteCount = photo?.imageNames?.size)
            if (ch != rawCh) changed = true
            updatedChapters.add(ch)

            val brokenIndices = mutableListOf<Int>()
            withContext(Dispatchers.IO) {
                for ((pIdx, rel) in ch.files.withIndex()) {
                    total++
                    val f = File(albumDir, rel)
                    if (!OfflineExportHelper.isValidImageFile(f)) {
                        broken++
                        brokenIndices.add(pIdx)
                    }
                }
            }
            if (brokenIndices.isNotEmpty()) {
                val resolvedPhoto = photo ?: runCatching { api.chapter(ch.id) }.getOrNull()
                if (resolvedPhoto == null) {
                    failed += brokenIndices.size
                    continue
                }
                for (pIdx in brokenIndices) {
                    if (pIdx >= resolvedPhoto.imageNames.size) {
                        failed++
                        continue
                    }
                    val imgName = resolvedPhoto.imageNames[pIdx]
                    val destFile = File(albumDir, ch.files[pIdx])
                    destFile.parentFile?.mkdirs()
                    val data = runCatching {
                        api.fetchPageData(resolvedPhoto.id, imgName, resolvedPhoto.scrambleId, forceRefresh = true)
                    }.getOrNull()
                    if (data != null) {
                        val valid = withContext(Dispatchers.IO) {
                            destFile.writeBytes(data)
                            val ok = OfflineExportHelper.isValidImageFile(destFile)
                            if (!ok) destFile.delete()
                            ok
                        }
                        if (valid) repaired++ else failed++
                    } else {
                        failed++
                    }
                }
            }
        }
        if (changed) {
            state.downloads[id] = album.copy(chapters = updatedChapters)
            syncPublished()
            scheduleSave()
        }
        return RepairReport(total, broken, repaired, failed)
    }

    suspend fun refreshCacheStats() {
        val (size, count) = withContext(Dispatchers.IO) {
            var total = 0L
            var files = 0
            cacheRoot.walkTopDown().filter { it.isFile }.forEach {
                total += it.length()
                files++
            }
            total to files
        }
        _cacheSizeBytes.value = size
        _cacheFileCount.value = count
    }

    suspend fun clearCache() {
        withContext(Dispatchers.IO) {
            cacheRoot.listFiles()?.forEach { it.deleteRecursively() }
            File(cacheRoot, "covers").mkdirs()
            File(cacheRoot, "pages").mkdirs()
        }
        refreshCacheStats()
    }

    suspend fun trimCacheIfNeeded(protectedPhotoId: String? = null) {
        val limitMB = state.settings.cacheLimitMB
        if (limitMB <= 0) return
        val limitBytes = limitMB.toLong() * 1024L * 1024L
        val targetBytes = (limitBytes * 0.85).toLong()

        val didTrim = withContext(Dispatchers.IO) {
            data class Entry(val file: File, val size: Long, val mtime: Long, val isCover: Boolean)
            val entries = mutableListOf<Entry>()
            var totalBytes = 0L

            File(cacheRoot, "pages").walkTopDown().filter { it.isFile }.forEach { f ->
                val sz = f.length()
                totalBytes += sz
                if (protectedPhotoId != null && f.parentFile?.name == protectedPhotoId) return@forEach
                entries.add(Entry(f, sz, f.lastModified(), isCover = false))
            }
            File(cacheRoot, "covers").walkTopDown().filter { it.isFile }.forEach { f ->
                val sz = f.length()
                totalBytes += sz
                entries.add(Entry(f, sz, f.lastModified(), isCover = true))
            }

            if (totalBytes <= limitBytes) return@withContext false

            val sorted = entries.sortedWith(
                compareBy<Entry> { it.isCover }.thenBy { it.mtime }
            )
            for (item in sorted) {
                if (totalBytes <= targetBytes) break
                if (item.file.delete()) totalBytes -= item.size
            }
            true
        }
        if (didTrim) refreshCacheStats()
    }

    // MARK: - Backup / Restore (jmreader-backup-v1 兼容 iOS & Windows 桌面版)

    fun exportBackupJson(): String {
        val favsObj = JSONObject().apply {
            state.favorites.forEach { (k, v) ->
                put(k, JSONObject().apply {
                    put("id", v.id)
                    put("title", v.title)
                    put("authors", JSONArray(v.authors))
                    put("added", v.added)
                })
            }
        }
        val histObj = JSONObject().apply {
            state.history.forEach { (k, v) ->
                put(k, JSONObject().apply {
                    put("id", v.id)
                    put("title", v.title)
                    put("chapter_index", v.chapterIndex)
                    put("chapter_id", v.chapterId)
                    put("chapter_title", v.chapterTitle)
                    put("chapter_total", v.chapterTotal)
                    put("page", v.page)
                    put("count", v.count)
                    put("updated", v.updated)
                })
            }
        }
        val bmArr = JSONArray().apply {
            state.bookmarks.forEach { b ->
                put(JSONObject().apply {
                    put("id", b.id)
                    put("album_id", b.albumId)
                    put("album_title", b.albumTitle)
                    put("chapter_id", b.chapterId)
                    put("chapter_index", b.chapterIndex)
                    put("chapter_title", b.chapterTitle)
                    put("page", b.page)
                    put("created_at", b.createdAt)
                })
            }
        }
        val favAuthorsObj = JSONObject().apply {
            state.favoriteAuthors.forEach { (k, v) ->
                put(k, JSONObject().apply {
                    put("name", v.name)
                    put("sample_album_id", v.sampleAlbumId)
                    put("added", v.added)
                })
            }
        }
        val root = JSONObject().apply {
            put("format", "jmreader-backup-v1")
            put("exported_at", System.currentTimeMillis() / 1000.0)
            put("favorites", favsObj)
            put("favorite_authors", favAuthorsObj)
            put("history", histObj)
            put("searches", JSONArray(state.searches))
            put("bookmarks", bmArr)
            put("settings", JSONObject().apply {
                put("theme", state.settings.theme.rawValue)
                put("reader_mode", state.settings.readerMode.rawValue)
                put("preload", state.settings.preloadPages)
                put("record_history", state.settings.recordHistory)
                put("cache_limit_mb", state.settings.cacheLimitMB)
                put("keep_screen_awake", state.settings.keepScreenAwake)
                put("dim_images_in_dark_mode", state.settings.dimImagesInDarkMode)
            })
        }
        return root.toString(2)
    }

    data class ImportResult(
        val favorites: Int,
        val history: Int,
        val searches: Int,
        val favoriteAuthors: Int = 0
    )

    fun importBackupJson(jsonText: String): ImportResult {
        val root = JSONObject(jsonText)
        var favCount = 0
        root.optJSONObject("favorites")?.let { favs ->
            val keys = favs.keys()
            while (keys.hasNext()) {
                val aid = keys.next()
                val row = favs.optJSONObject(aid) ?: continue
                val added = row.optDouble("added", System.currentTimeMillis() / 1000.0)
                val cur = state.favorites[aid]
                if (cur != null && cur.added > added) continue
                val authors = buildList {
                    row.optJSONArray("authors")?.let { arr ->
                        for (i in 0 until arr.length()) {
                            val s = arr.optString(i)
                            if (s.isNotEmpty()) add(s)
                        }
                    }
                }
                state.favorites[aid] = FavoriteItem(aid, row.optString("title", ""), authors, added)
                favCount++
            }
        }

        var favAuthorCount = 0
        root.optJSONObject("favorite_authors")?.let { favAuths ->
            val keys = favAuths.keys()
            while (keys.hasNext()) {
                val rawKey = keys.next()
                val row = favAuths.optJSONObject(rawKey) ?: continue
                val name = row.optString("name", rawKey).trim()
                if (name.isEmpty()) continue
                val added = row.optDouble("added", System.currentTimeMillis() / 1000.0)
                val cur = state.favoriteAuthors[name]
                if (cur != null && cur.added > added) continue
                val sampleId = row.optString("sample_album_id", row.optString("sampleAlbumId", "")).trim()
                state.favoriteAuthors[name] = FavoriteAuthorItem(name, sampleId, added)
                favAuthorCount++
            }
        }

        var histCount = 0
        root.optJSONObject("history")?.let { hist ->
            val keys = hist.keys()
            while (keys.hasNext()) {
                val aid = keys.next()
                val row = hist.optJSONObject(aid) ?: continue
                val updated = row.optDouble("updated", 0.0)
                val cur = state.history[aid]
                if (cur != null && cur.updated > updated) continue
                if (row.optString("source") == "local") continue
                state.history[aid] = ReadingProgress(
                    id = aid,
                    title = row.optString("title", ""),
                    chapterIndex = row.optInt("chapter_index", 1),
                    chapterId = row.optString("chapter_id", ""),
                    chapterTitle = row.optString("chapter_title", ""),
                    chapterTotal = row.optInt("chapter_total", 1),
                    page = row.optInt("page", 1),
                    count = row.optInt("count", 1),
                    updated = updated,
                    isLocal = false
                )
                histCount++
            }
        }

        var searchCount = 0
        root.optJSONArray("searches")?.let { kwArr ->
            val merged = mutableListOf<String>()
            for (i in 0 until kwArr.length()) {
                val s = kwArr.optString(i).trim()
                if (s.isNotEmpty() && !merged.contains(s)) {
                    merged.add(s)
                    if (!state.searches.contains(s)) searchCount++
                }
            }
            state.searches.forEach { if (!merged.contains(it)) merged.add(it) }
            state.searches.clear()
            state.searches.addAll(merged.take(12))
        }

        root.optJSONArray("bookmarks")?.let { bmArr ->
            for (i in 0 until bmArr.length()) {
                val row = bmArr.optJSONObject(i) ?: continue
                val bid = row.optString("id", UUID.randomUUID().toString())
                val albumId = row.optString("album_id", "")
                val chapterId = row.optString("chapter_id", "")
                val page = row.optInt("page", 1)
                if (albumId.isEmpty() || chapterId.isEmpty()) continue
                val exists = state.bookmarks.any {
                    it.id == bid || (it.albumId == albumId && it.chapterId == chapterId && it.page == page)
                }
                if (!exists) {
                    state.bookmarks.add(
                        BookmarkItem(
                            id = bid,
                            albumId = albumId,
                            albumTitle = row.optString("album_title", ""),
                            chapterId = chapterId,
                            chapterIndex = row.optInt("chapter_index", 1),
                            chapterTitle = row.optString("chapter_title", ""),
                            page = page,
                            createdAt = row.optDouble("created_at", System.currentTimeMillis() / 1000.0)
                        )
                    )
                }
            }
        }

        syncPublished()
        scheduleSave()
        return ImportResult(favCount, histCount, searchCount, favAuthorCount)
    }
}
