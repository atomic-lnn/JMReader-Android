package com.jmreader.android.core

import android.icu.text.Transliterator
import android.os.Build
import androidx.annotation.RequiresApi
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

object ChineseTextHelper {
    @RequiresApi(Build.VERSION_CODES.Q)
    private object Api29 {
        val hansToHant: Transliterator by lazy { Transliterator.getInstance("Simplified-Traditional") }
        val hantToHans: Transliterator by lazy { Transliterator.getInstance("Traditional-Simplified") }
    }

    fun toTraditional(text: String): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return runCatching { Api29.hansToHant.transliterate(text) }.getOrDefault(text)
        }
        return text
    }

    fun toSimplified(text: String): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return runCatching { Api29.hantToHans.transliterate(text) }.getOrDefault(text)
        }
        return text
    }

    fun searchVariants(keyword: String): List<String> {
        val trimmed = keyword.trim()
        if (trimmed.isEmpty()) return emptyList()
        val result = mutableListOf(trimmed)
        val trad = toTraditional(trimmed)
        if (trad.isNotEmpty() && !result.contains(trad)) {
            result.add(trad)
        }
        val simp = toSimplified(trimmed)
        if (simp.isNotEmpty() && !result.contains(simp)) {
            result.add(simp)
        }
        return result
    }

    fun matches(haystack: String, query: String): Boolean {
        val q = query.trim()
        if (q.isEmpty()) return true
        val normQ = toSimplified(q).lowercase()
        val normH = toSimplified(haystack).lowercase()
        return normH.contains(normQ)
    }
}

enum class DiscoverSectionTab(val rawValue: String, val title: String) {
    PROMOTE("promote", "推荐"),
    LATEST("latest", "最新"),
    RANKING("ranking", "热门榜")
}

data class PromoteSection(
    val id: String,
    val title: String,
    val type: String,
    val slug: String,
    val items: List<AlbumSummary>
)

enum class RankingKind(val rawValue: String, val title: String, val apiOrder: String) {
    WEEK("week", "本周热门", "mv_w"),
    MONTH("month", "本月热门", "mv_m"),
    DAY("day", "今日热门", "mv_t"),
    LIKES("likes", "最多爱心", "tf"),
    VIEWS("views", "总排行", "mv"),
    PICTURES("pictures", "最多图片", "mp");

    companion object {
        fun fromRaw(raw: String): RankingKind = entries.firstOrNull { it.rawValue == raw } ?: WEEK
    }
}

enum class JMComicCategory(val rawValue: String, val title: String) {
    ALL("0", "全部"),
    DOUJIN("doujin", "同人"),
    SINGLE("single", "单本"),
    SHORT("short", "短篇"),
    HANMAN("hanman", "韩漫"),
    MEIMAN("meiman", "美漫"),
    THREE_D("3D", "3D"),
    COSPLAY("another_cosplay", "Cosplay"),
    ANOTHER("another", "其他")
}

enum class SearchOrder(val rawValue: String, val title: String) {
    LATEST("mr", "最新"),
    LIKES("tf", "最多爱心"),
    VIEWS("mv", "最多浏览"),
    WEEK("mv_w", "本周热门"),
    MONTH("mv_m", "本月热门"),
    PICTURES("mp", "最多图片"),
    RATING("tr", "评分最高"),
    COMMENTS("md", "最多评论"),
    FAVORITE_FIRST("fav", "本地收藏优先");

    val serverOrder: String
        get() = if (this == FAVORITE_FIRST) LIKES.rawValue else rawValue
}

enum class SearchScope(val rawValue: String, val title: String) {
    ALL("0", "综合"),
    AUTHOR("2", "作者"),
    TAG("3", "标签"),
    WORK("1", "作品"),
    ACTOR("4", "人物")
}

enum class TagFilterMode(val rawValue: String, val title: String) {
    AND("and", "同时具备"),
    OR("or", "任一即可")
}

data class TagBlock(
    val title: String,
    val tags: List<String>
)

enum class SearchTimeRange(val rawValue: String, val title: String) {
    ALL("a", "全部时间"),
    TODAY("t", "今日"),
    WEEK("w", "本周"),
    MONTH("m", "本月")
}

data class SearchRequest(
    val id: String = UUID.randomUUID().toString(),
    val keyword: String,
    val scope: SearchScope
)

enum class ReaderMode(val rawValue: String, val title: String) {
    SCROLL("scroll", "连续滚动"),
    SINGLE("single", "单页"),
    DOUBLE("double", "双页(右→左)");

    companion object {
        fun fromRaw(raw: String): ReaderMode = entries.firstOrNull { it.rawValue == raw } ?: SCROLL
    }
}

enum class ImageScaleMode(val rawValue: String, val title: String) {
    FIT_WIDTH("fitWidth", "适应宽度"),
    FIT_SCREEN("fitScreen", "完整适应"),
    FIT_HEIGHT("fitHeight", "适应高度"),
    FILL_SCREEN("fillScreen", "铺满裁剪");

    companion object {
        fun fromRaw(raw: String): ImageScaleMode = entries.firstOrNull { it.rawValue == raw } ?: FIT_WIDTH
    }
}

enum class PageSpacingMode(val rawValue: String, val title: String, val dp: Int) {
    SEAMLESS("seamless", "无缝拼接", 0),
    COMPACT("compact", "紧凑", 4),
    RELAXED("relaxed", "宽松", 12);

    companion object {
        fun fromRaw(raw: String): PageSpacingMode = entries.firstOrNull { it.rawValue == raw } ?: SEAMLESS
    }
}

enum class ThemePreference(val rawValue: String, val title: String) {
    SYSTEM("system", "跟随系统"),
    LIGHT("light", "浅色"),
    DARK("dark", "深色");

    companion object {
        fun fromRaw(raw: String): ThemePreference = entries.firstOrNull { it.rawValue == raw } ?: LIGHT
    }
}

data class AlbumSummary(
    val id: String,
    val title: String,
    val author: String = "",
    val isFavorite: Boolean = false
)

data class RankingResponse(
    val items: List<AlbumSummary>,
    val total: Int,
    val page: Int,
    val kind: RankingKind,
    val fallbackToWeek: Boolean
)

data class SearchResponse(
    val items: List<AlbumSummary>,
    val total: Int,
    val page: Int,
    val keyword: String,
    val order: SearchOrder,
    val effectiveScope: SearchScope? = null,
    val hasMore: Boolean = false,
    val notice: String? = null,
    val isApproximate: Boolean = false
)

data class ChapterItem(
    val id: String,
    val title: String,
    val index: Int
)

data class AlbumDetail(
    val id: String,
    val title: String,
    val authors: List<String>,
    val tags: List<String>,
    val description: String,
    val pageCount: Int,
    val views: String,
    val likes: String,
    val chapters: List<ChapterItem>,
    val works: List<String> = emptyList(),
    val actors: List<String> = emptyList(),
    val relatedAlbums: List<AlbumSummary> = emptyList(),
    val commentCount: Int = 0,
    val isFavorite: Boolean = false,
    val isLiked: Boolean = false
)

data class JMServerSetting(
    val appVersion: String,
    val imageHosts: List<String>,
    val scrambleId: Int?
)

data class JMForumComment(
    val id: String,
    val username: String,
    val nickname: String,
    val avatar: String,
    val content: String,
    val addtime: String,
    val likes: Int
)

data class JMForumPage(
    val items: List<JMForumComment>,
    val total: Int,
    val page: Int
)

data class JMUserProfile(
    val uid: String,
    val username: String,
    val nickname: String,
    val email: String,
    val photo: String,
    val level: Int,
    val levelName: String,
    val coin: Int,
    val exp: String,
    val nextLevelExp: Int,
    val expPercent: Int,
    val albumFavorites: Int,
    val albumFavoritesMax: Int,
    val loggedInAt: Double,
    val isAVSOnly: Boolean
) {
    val displayName: String
        get() = nickname.trim().ifEmpty { username }

    fun toJson(): JSONObject = JSONObject().apply {
        put("uid", uid)
        put("username", username)
        put("nickname", nickname)
        put("email", email)
        put("photo", photo)
        put("level", level)
        put("levelName", levelName)
        put("coin", coin)
        put("exp", exp)
        put("nextLevelExp", nextLevelExp)
        put("expPercent", expPercent)
        put("albumFavorites", albumFavorites)
        put("albumFavoritesMax", albumFavoritesMax)
        put("loggedInAt", loggedInAt)
        put("isAVSOnly", isAVSOnly)
    }

    companion object {
        fun fromJson(obj: JSONObject?): JMUserProfile? {
            if (obj == null) return null
            val username = obj.optString("username", "").trim()
            if (username.isEmpty() && obj.optString("uid", "").isEmpty()) return null
            return JMUserProfile(
                uid = obj.optString("uid", ""),
                username = username,
                nickname = obj.optString("nickname", ""),
                email = obj.optString("email", ""),
                photo = obj.optString("photo", ""),
                level = obj.optInt("level", 1),
                levelName = obj.optString("levelName", ""),
                coin = obj.optInt("coin", 0),
                exp = obj.optString("exp", ""),
                nextLevelExp = obj.optInt("nextLevelExp", 0),
                expPercent = obj.optInt("expPercent", 0),
                albumFavorites = obj.optInt("albumFavorites", 0),
                albumFavoritesMax = obj.optInt("albumFavoritesMax", 0),
                loggedInAt = obj.optDouble("loggedInAt", 0.0),
                isAVSOnly = obj.optBoolean("isAVSOnly", false)
            )
        }
    }
}

data class JMFavoriteFolder(
    val id: String,
    val name: String
)

data class JMFavoritePage(
    val items: List<AlbumSummary>,
    val folders: List<JMFavoriteFolder>,
    val total: Int,
    val page: Int
)

enum class JMFavoriteOrder(val rawValue: String, val title: String) {
    FAVORITE_TIME("mr", "按收藏时间"),
    UPDATE_TIME("mp", "按更新时间")
}

data class JMDailyCheckinResult(
    val alreadyCheckedIn: Boolean,
    val message: String
)

data class BookDisplay(
    val mode: ReaderMode,
    val scale: ImageScaleMode,
    val spacing: PageSpacingMode,
    val width: Int
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("mode", mode.rawValue)
        put("scale", scale.rawValue)
        put("spacing", spacing.rawValue)
        put("width", width)
    }

    companion object {
        fun fromJson(obj: JSONObject?): BookDisplay? {
            if (obj == null) return null
            return BookDisplay(
                mode = ReaderMode.fromRaw(obj.optString("mode", ReaderMode.SCROLL.rawValue)),
                scale = ImageScaleMode.fromRaw(obj.optString("scale", ImageScaleMode.FIT_WIDTH.rawValue)),
                spacing = PageSpacingMode.fromRaw(obj.optString("spacing", PageSpacingMode.SEAMLESS.rawValue)),
                width = obj.optInt("width", 100).coerceIn(60, 100)
            )
        }
    }
}

data class PhotoDetail(
    val id: String,
    val title: String,
    val imageNames: List<String>,
    val scrambleId: Int,
    val imageDomain: String
)

data class ReadingProgress(
    val id: String,
    val title: String,
    val chapterIndex: Int,
    val chapterId: String,
    val chapterTitle: String,
    val chapterTotal: Int,
    val page: Int,
    val count: Int,
    val updated: Double,
    val isLocal: Boolean = false
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("title", title)
        put("chapterIndex", chapterIndex)
        put("chapterId", chapterId)
        put("chapterTitle", chapterTitle)
        put("chapterTotal", chapterTotal)
        put("page", page)
        put("count", count)
        put("updated", updated)
        put("isLocal", isLocal)
    }

    companion object {
        fun fromJson(obj: JSONObject): ReadingProgress = ReadingProgress(
            id = obj.optString("id"),
            title = obj.optString("title"),
            chapterIndex = obj.optInt("chapterIndex", 1),
            chapterId = obj.optString("chapterId"),
            chapterTitle = obj.optString("chapterTitle"),
            chapterTotal = obj.optInt("chapterTotal", 1),
            page = obj.optInt("page", 1),
            count = obj.optInt("count", 1),
            updated = obj.optDouble("updated", 0.0),
            isLocal = obj.optBoolean("isLocal", false)
        )
    }
}

data class FavoriteItem(
    val id: String,
    val title: String,
    val authors: List<String>,
    val added: Double
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("title", title)
        put("authors", JSONArray(authors))
        put("added", added)
    }

    companion object {
        fun fromJson(obj: JSONObject): FavoriteItem {
            val authorsArr = obj.optJSONArray("authors")
            val authorsList = buildList {
                if (authorsArr != null) {
                    for (i in 0 until authorsArr.length()) {
                        val s = authorsArr.optString(i)
                        if (s.isNotBlank()) add(s)
                    }
                }
            }
            return FavoriteItem(
                id = obj.optString("id"),
                title = obj.optString("title"),
                authors = authorsList,
                added = obj.optDouble("added", 0.0)
            )
        }
    }
}

data class FavoriteAuthorItem(
    val name: String,
    val sampleAlbumId: String = "",
    val added: Double = 0.0
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("name", name)
        put("sampleAlbumId", sampleAlbumId)
        put("added", added)
    }

    companion object {
        fun fromJson(obj: JSONObject): FavoriteAuthorItem = FavoriteAuthorItem(
            name = obj.optString("name").trim(),
            sampleAlbumId = obj.optString("sampleAlbumId", ""),
            added = obj.optDouble("added", 0.0)
        )
    }
}

data class DownloadedChapter(
    val id: String,
    val title: String,
    val index: Int,
    val files: List<String>,
    val expectedCount: Int? = null
) {
    fun normalized(remoteCount: Int? = null): DownloadedChapter {
        if (remoteCount == null && expectedCount == files.size) return this
        val first = files.firstOrNull() ?: return this
        val slash = first.lastIndexOf('/')
        if (slash <= 0) return this
        val last = files.mapNotNull { path ->
            path.substringAfterLast('/').substringBefore('.').toIntOrNull()
        }.maxOrNull() ?: 0
        val count = maxOf(files.size, last, remoteCount ?: expectedCount ?: 0)
        if (count <= 0 || count > 100_000) return this
        return copy(
            files = paths(first.substring(0, slash), count),
            expectedCount = remoteCount ?: expectedCount
        )
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("title", title)
        put("index", index)
        put("files", JSONArray(files))
        if (expectedCount != null) put("expectedCount", expectedCount)
    }

    companion object {
        fun paths(folder: String, count: Int): List<String> =
            (0 until count).map { "$folder/%04d.jpg".format(it + 1) }

        fun fromJson(obj: JSONObject): DownloadedChapter {
            val arr = obj.optJSONArray("files")
            val files = buildList {
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val s = arr.optString(i)
                        if (s.isNotBlank()) add(s)
                    }
                }
            }
            val expected = if (obj.has("expectedCount") && !obj.isNull("expectedCount")) {
                obj.optInt("expectedCount", -1).takeIf { it > 0 }
            } else {
                null
            }
            return DownloadedChapter(
                id = obj.optString("id"),
                title = obj.optString("title"),
                index = obj.optInt("index", 1),
                files = files,
                expectedCount = expected
            )
        }
    }
}

data class DownloadedAlbum(
    val id: String,
    val title: String,
    val chapters: List<DownloadedChapter>,
    val updatedAt: Double
) {
    val totalImages: Int
        get() = chapters.sumOf { it.files.size }

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("title", title)
        put("chapters", JSONArray(chapters.map { it.toJson() }))
        put("updatedAt", updatedAt)
    }

    companion object {
        fun fromJson(obj: JSONObject): DownloadedAlbum {
            val arr = obj.optJSONArray("chapters")
            val list = buildList {
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        arr.optJSONObject(i)?.let { add(DownloadedChapter.fromJson(it)) }
                    }
                }
            }
            return DownloadedAlbum(
                id = obj.optString("id"),
                title = obj.optString("title"),
                chapters = list,
                updatedAt = obj.optDouble("updatedAt", 0.0)
            )
        }
    }
}

data class DownloadTaskState(
    val id: String,
    val albumId: String,
    val title: String,
    val status: Status,
    val chapterIndex: Int,
    val chapterTotal: Int,
    val donePages: Int,
    val totalPages: Int,
    val failedPages: Int,
    val errorMessage: String
) {
    enum class Status {
        RUNNING, PAUSED, DONE, FAILED, CANCELLED
    }
}

data class DomainProbeResult(
    val domain: String,
    val isImage: Boolean,
    val latencyMs: Int?,
    val reachable: Boolean
) {
    val id: String get() = "${if (isImage) "img" else "api"}:$domain"
}

data class BookmarkItem(
    val id: String,
    val albumId: String,
    val albumTitle: String,
    val chapterId: String,
    val chapterIndex: Int,
    val chapterTitle: String,
    val page: Int,
    val createdAt: Double
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("albumId", albumId)
        put("albumTitle", albumTitle)
        put("chapterId", chapterId)
        put("chapterIndex", chapterIndex)
        put("chapterTitle", chapterTitle)
        put("page", page)
        put("createdAt", createdAt)
    }

    companion object {
        fun fromJson(obj: JSONObject): BookmarkItem = BookmarkItem(
            id = obj.optString("id", UUID.randomUUID().toString()),
            albumId = obj.optString("albumId"),
            albumTitle = obj.optString("albumTitle"),
            chapterId = obj.optString("chapterId"),
            chapterIndex = obj.optInt("chapterIndex", 1),
            chapterTitle = obj.optString("chapterTitle"),
            page = obj.optInt("page", 1),
            createdAt = obj.optDouble("createdAt", 0.0)
        )
    }
}

data class ReaderLaunchConfig(
    val id: String = UUID.randomUUID().toString(),
    val albumId: String,
    val title: String,
    val chapters: List<ChapterItem>,
    val localAlbum: DownloadedAlbum?,
    val chapterIndex: Int,
    val initialPage: Int
) {
    companion object {
        fun online(detail: AlbumDetail, chapterIndex: Int, page: Int): ReaderLaunchConfig =
            ReaderLaunchConfig(
                albumId = detail.id,
                title = detail.title,
                chapters = detail.chapters,
                localAlbum = null,
                chapterIndex = chapterIndex,
                initialPage = page
            )

        fun offline(local: DownloadedAlbum, chapterIndex: Int, page: Int): ReaderLaunchConfig =
            ReaderLaunchConfig(
                albumId = local.id,
                title = local.title,
                chapters = local.chapters.map { ChapterItem(it.id, it.title, it.index) },
                localAlbum = local,
                chapterIndex = chapterIndex,
                initialPage = page
            )
    }
}

data class AppSettings(
    val theme: ThemePreference = ThemePreference.LIGHT,
    val readerMode: ReaderMode = ReaderMode.SCROLL,
    val imageScaleMode: ImageScaleMode = ImageScaleMode.FIT_WIDTH,
    val pageSpacing: PageSpacingMode = PageSpacingMode.SEAMLESS,
    val readerWidthPercent: Int = 100,
    val preloadPages: Int = 3,
    val recordHistory: Boolean = true,
    val cacheLimitMB: Int = 1024,
    val apiDomains: String = "",
    val imageDomains: String = "",
    val keepScreenAwake: Boolean = true,
    val dimImagesInDarkMode: Boolean = false,
    val autoRefreshDomains: Boolean = true,
    val enableAppLock: Boolean = false,
    val clipboardCodeDetect: Boolean = true,
    val autoStitchSlices: Boolean = true
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("theme", theme.rawValue)
        put("readerMode", readerMode.rawValue)
        put("imageScaleMode", imageScaleMode.rawValue)
        put("pageSpacing", pageSpacing.rawValue)
        put("readerWidthPercent", readerWidthPercent)
        put("preloadPages", preloadPages)
        put("recordHistory", recordHistory)
        put("cacheLimitMB", cacheLimitMB)
        put("apiDomains", apiDomains)
        put("imageDomains", imageDomains)
        put("keepScreenAwake", keepScreenAwake)
        put("dimImagesInDarkMode", dimImagesInDarkMode)
        put("autoRefreshDomains", autoRefreshDomains)
        put("enableAppLock", enableAppLock)
        put("clipboardCodeDetect", clipboardCodeDetect)
        put("autoStitchSlices", autoStitchSlices)
    }

    companion object {
        fun fromJson(obj: JSONObject?): AppSettings {
            if (obj == null) return AppSettings()
            val rawWidth = obj.optInt("readerWidthPercent", 100).coerceIn(60, 100)
            return AppSettings(
                theme = ThemePreference.fromRaw(obj.optString("theme", ThemePreference.LIGHT.rawValue)),
                readerMode = ReaderMode.fromRaw(obj.optString("readerMode", ReaderMode.SCROLL.rawValue)),
                imageScaleMode = ImageScaleMode.fromRaw(obj.optString("imageScaleMode", ImageScaleMode.FIT_WIDTH.rawValue)),
                pageSpacing = PageSpacingMode.fromRaw(obj.optString("pageSpacing", PageSpacingMode.SEAMLESS.rawValue)),
                readerWidthPercent = rawWidth,
                preloadPages = obj.optInt("preloadPages", 3).coerceIn(1, 10),
                recordHistory = obj.optBoolean("recordHistory", true),
                cacheLimitMB = obj.optInt("cacheLimitMB", 1024),
                apiDomains = obj.optString("apiDomains", ""),
                imageDomains = obj.optString("imageDomains", ""),
                keepScreenAwake = obj.optBoolean("keepScreenAwake", true),
                dimImagesInDarkMode = obj.optBoolean("dimImagesInDarkMode", false),
                autoRefreshDomains = obj.optBoolean("autoRefreshDomains", true),
                enableAppLock = obj.optBoolean("enableAppLock", false),
                clipboardCodeDetect = obj.optBoolean("clipboardCodeDetect", true),
                autoStitchSlices = obj.optBoolean("autoStitchSlices", true)
            )
        }
    }
}

data class PersistedState(
    val settings: AppSettings = AppSettings(),
    val favorites: MutableMap<String, FavoriteItem> = mutableMapOf(),
    val favoriteAuthors: MutableMap<String, FavoriteAuthorItem> = mutableMapOf(),
    val history: MutableMap<String, ReadingProgress> = mutableMapOf(),
    val searches: MutableList<String> = mutableListOf(),
    val downloads: MutableMap<String, DownloadedAlbum> = mutableMapOf(),
    val bookmarks: MutableList<BookmarkItem> = mutableListOf(),
    val cachedAPIDomains: List<String> = emptyList(),
    val cachedImageDomains: List<String> = emptyList(),
    val domainsUpdatedAt: Double = 0.0,
    val userProfile: JMUserProfile? = null,
    val bookDisplays: MutableMap<String, BookDisplay> = mutableMapOf()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("settings", settings.toJson())
        put("favorites", JSONObject().apply {
            favorites.forEach { (k, v) -> put(k, v.toJson()) }
        })
        put("favoriteAuthors", JSONObject().apply {
            favoriteAuthors.forEach { (k, v) -> put(k, v.toJson()) }
        })
        put("history", JSONObject().apply {
            history.forEach { (k, v) -> put(k, v.toJson()) }
        })
        put("searches", JSONArray(searches))
        put("downloads", JSONObject().apply {
            downloads.forEach { (k, v) -> put(k, v.toJson()) }
        })
        put("bookmarks", JSONArray(bookmarks.map { it.toJson() }))
        put("cachedAPIDomains", JSONArray(cachedAPIDomains))
        put("cachedImageDomains", JSONArray(cachedImageDomains))
        put("domainsUpdatedAt", domainsUpdatedAt)
        if (userProfile != null) put("userProfile", userProfile.toJson())
        put("bookDisplays", JSONObject().apply {
            bookDisplays.forEach { (k, v) -> put(k, v.toJson()) }
        })
    }

    companion object {
        fun fromJson(obj: JSONObject): PersistedState {
            val settings = AppSettings.fromJson(obj.optJSONObject("settings"))

            val favorites = mutableMapOf<String, FavoriteItem>()
            obj.optJSONObject("favorites")?.let { favObj ->
                val keys = favObj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    favObj.optJSONObject(key)?.let { favorites[key] = FavoriteItem.fromJson(it) }
                }
            }

            val favoriteAuthors = mutableMapOf<String, FavoriteAuthorItem>()
            obj.optJSONObject("favoriteAuthors")?.let { favAuthObj ->
                val keys = favAuthObj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    favAuthObj.optJSONObject(key)?.let {
                        val item = FavoriteAuthorItem.fromJson(it)
                        val k = item.name.ifBlank { key.trim() }
                        if (k.isNotEmpty()) favoriteAuthors[k] = item.copy(name = k)
                    }
                }
            }

            val history = mutableMapOf<String, ReadingProgress>()
            obj.optJSONObject("history")?.let { histObj ->
                val keys = histObj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    histObj.optJSONObject(key)?.let { history[key] = ReadingProgress.fromJson(it) }
                }
            }

            val searches = mutableListOf<String>()
            obj.optJSONArray("searches")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val s = arr.optString(i).trim()
                    if (s.isNotEmpty()) searches.add(s)
                }
            }

            val downloads = mutableMapOf<String, DownloadedAlbum>()
            obj.optJSONObject("downloads")?.let { dlObj ->
                val keys = dlObj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    dlObj.optJSONObject(key)?.let { downloads[key] = DownloadedAlbum.fromJson(it) }
                }
            }

            val bookmarks = mutableListOf<BookmarkItem>()
            obj.optJSONArray("bookmarks")?.let { arr ->
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let { bookmarks.add(BookmarkItem.fromJson(it)) }
                }
            }

            val cachedAPIDomains = buildList {
                obj.optJSONArray("cachedAPIDomains")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val s = arr.optString(i).trim()
                        if (s.isNotEmpty()) add(s)
                    }
                }
            }

            val cachedImageDomains = buildList {
                obj.optJSONArray("cachedImageDomains")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val s = arr.optString(i).trim()
                        if (s.isNotEmpty()) add(s)
                    }
                }
            }

            val userProfile = JMUserProfile.fromJson(obj.optJSONObject("userProfile"))

            val bookDisplays = mutableMapOf<String, BookDisplay>()
            obj.optJSONObject("bookDisplays")?.let { bdObj ->
                val keys = bdObj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    BookDisplay.fromJson(bdObj.optJSONObject(key))?.let { bookDisplays[key] = it }
                }
            }

            return PersistedState(
                settings = settings,
                favorites = favorites,
                favoriteAuthors = favoriteAuthors,
                history = history,
                searches = searches,
                downloads = downloads,
                bookmarks = bookmarks,
                cachedAPIDomains = cachedAPIDomains,
                cachedImageDomains = cachedImageDomains,
                domainsUpdatedAt = obj.optDouble("domainsUpdatedAt", 0.0),
                userProfile = userProfile,
                bookDisplays = bookDisplays
            )
        }
    }
}
