package com.jmreader.android.core

import android.graphics.Bitmap
import android.util.LruCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class JMAPIException(message: String) : Exception(message)

class JMAPIClient(
    initialSettings: AppSettings,
    cacheRoot: File
) {
    companion object {
        val DEFAULT_API_DOMAINS = listOf(
            "www.cdnutc.club",
            "www.cdnutc.cc",
            "www.cdngwc.net",
            "www.cdngwc.club",
            "www.cdnutc.me",
            "www.cdnhjk.net"
        )

        val DEFAULT_IMAGE_DOMAINS = listOf(
            "cdn-msp.jmdanjonproxy.vip",
            "cdn-msp2.jmdanjonproxy.vip",
            "cdn-msp.jmdanjonproxy.xyz",
            "cdn-msp.jmapiproxy3.cc",
            "cdn-msp.jmapiproxy1.cc",
            "cdn-msp.jmapiproxy2.cc"
        )

        val DOMAIN_SERVER_URLS = listOf(
            "https://rup4a04-c01.tos-ap-southeast-1.bytepluses.com/newsvr-2025.txt",
            "https://rup4a04-c02.tos-cn-hongkong.bytepluses.com/newsvr-2025.txt",
            "https://rup4a04-c03.tos-cn-beijing.bytepluses.com.cn/newsvr-2025.txt"
        )

        private const val API_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 9; V1938CT Build/PQ3A.190705.11211812; wv) " +
                "AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/91.0.4472.114 Safari/537.36"
    }

    private data class CacheBox<T>(val value: T, val expiresAtMs: Long) {
        val isValid: Boolean get() = System.currentTimeMillis() < expiresAtMs
    }

    private data class HttpResult(val code: Int, val isSuccessful: Boolean, val body: ByteArray)

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(18, TimeUnit.SECONDS)
        .readTimeout(18, TimeUnit.SECONDS)
        .callTimeout(45, TimeUnit.SECONDS)
        .build()

    private val probeClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .callTimeout(6, TimeUnit.SECONDS)
        .build()

    private val lock = Mutex()
    private var settings: AppSettings = initialSettings
    private var dynamicAPIDomains: List<String> = emptyList()
    @Volatile var preferredAPIDomain: String? = null
        private set
    @Volatile var preferredImageDomain: String? = null
        private set

    private val scrambleCache = mutableMapOf<String, Int>()
    private val photoCache = mutableMapOf<String, PhotoDetail>()
    private val albumCache = mutableMapOf<String, CacheBox<AlbumDetail>>()
    private var promoteCache: CacheBox<List<PromoteSection>>? = null
    private val rankingCache = mutableMapOf<String, CacheBox<RankingResponse>>()
    private var hotTagsCache: CacheBox<List<String>>? = null
    private var tagBlocksCache: CacheBox<List<TagBlock>>? = null
    private val searchCache = mutableMapOf<String, CacheBox<SearchResponse>>()
    private val tagSearchCache = mutableMapOf<String, CacheBox<List<AlbumSummary>>>()

    private val inFlightCovers = mutableMapOf<String, Deferred<ByteArray>>()
    private val inFlightPages = mutableMapOf<String, Deferred<ByteArray>>()

    val coverCacheDir = File(cacheRoot, "covers").apply { mkdirs() }
    val pageCacheDir = File(cacheRoot, "pages").apply { mkdirs() }

    private val memoryCoverCache = LruCache<String, Bitmap>(160)

    fun getMemoryCover(albumId: String): Bitmap? = memoryCoverCache.get(albumId)

    fun putMemoryCover(albumId: String, bitmap: Bitmap) {
        memoryCoverCache.put(albumId, bitmap)
    }

    suspend fun updateSettings(newSettings: AppSettings) = lock.withLock {
        if (newSettings.apiDomains != settings.apiDomains) {
            preferredAPIDomain = null
            promoteCache = null
            rankingCache.clear()
            hotTagsCache = null
            tagBlocksCache = null
            searchCache.clear()
            tagSearchCache.clear()
        }
        if (newSettings.imageDomains != settings.imageDomains) {
            preferredImageDomain = null
        }
        settings = newSettings
    }

    suspend fun setDynamicDomains(domains: List<String>) = lock.withLock {
        val seen = LinkedHashSet<String>()
        domains.map { cleanDomain(it) }.filter { it.isNotEmpty() }.forEach { seen.add(it) }
        dynamicAPIDomains = seen.toList()
    }

    private fun cleanDomain(raw: String): String =
        raw.trim().replace("https://", "").replace("http://", "").trim('/')

    private fun splitDomains(raw: String): List<String> =
        raw.replace("，", ",").replace(";", ",").replace(" ", ",")
            .split(",")
            .map { cleanDomain(it) }
            .filter { it.isNotEmpty() }

    suspend fun currentAPIDomains(): List<String> = lock.withLock { apiDomainsLocked() }

    suspend fun currentImageDomains(): List<String> = lock.withLock { imageDomainsLocked() }

    suspend fun currentPreferredAPIDomain(): String? = lock.withLock {
        preferredAPIDomain ?: apiDomainsLocked().firstOrNull()
    }

    suspend fun currentPreferredImageDomain(): String? = lock.withLock {
        preferredImageDomain ?: imageDomainsLocked().firstOrNull()
    }

    suspend fun selectAPIDomain(domain: String) = lock.withLock {
        val c = cleanDomain(domain)
        if (c.isNotEmpty()) preferredAPIDomain = c
    }

    suspend fun selectImageDomain(domain: String) = lock.withLock {
        val c = cleanDomain(domain)
        if (c.isNotEmpty()) preferredImageDomain = c
    }

    private fun apiDomainsLocked(): List<String> {
        val custom = splitDomains(settings.apiDomains)
        val base = when {
            custom.isNotEmpty() -> custom
            dynamicAPIDomains.isNotEmpty() -> (dynamicAPIDomains + DEFAULT_API_DOMAINS).distinct()
            else -> DEFAULT_API_DOMAINS
        }.toMutableList()
        val pref = preferredAPIDomain
        if (pref != null) {
            val idx = base.indexOf(pref)
            if (idx > 0) {
                base.removeAt(idx)
                base.add(0, pref)
            }
        }
        return base
    }

    private fun imageDomainsLocked(): List<String> {
        val custom = splitDomains(settings.imageDomains)
        val base = (if (custom.isEmpty()) DEFAULT_IMAGE_DOMAINS else custom).toMutableList()
        val pref = preferredImageDomain
        if (pref != null) {
            val idx = base.indexOf(pref)
            if (idx > 0) {
                base.removeAt(idx)
                base.add(0, pref)
            }
        }
        return base
    }

    suspend fun refreshDynamicDomains(): List<String> {
        var lastErr: Exception = JMAPIException("动态域名配置获取失败")
        for (urlStr in DOMAIN_SERVER_URLS) {
            try {
                val req = Request.Builder()
                    .url(urlStr)
                    .header("User-Agent", API_USER_AGENT)
                    .build()
                val res = client.newCall(req).awaitBytes()
                if (!res.isSuccessful) throw JMAPIException("HTTP ${res.code}")
                val text = String(res.body, Charsets.UTF_8)
                if (text.isEmpty()) throw JMAPIException("动态域名返回为空")
                val parsed = JMCrypto.decryptDomainServerText(text)
                if (parsed.isNotEmpty()) {
                    lock.withLock {
                        dynamicAPIDomains = parsed
                        if (preferredAPIDomain != null && !parsed.contains(preferredAPIDomain)) {
                            preferredAPIDomain = parsed.first()
                        }
                    }
                    return parsed
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastErr = e
            }
        }
        throw lastErr
    }

    suspend fun probeAPIDomains(): List<DomainProbeResult> = coroutineScope {
        val candidates = currentAPIDomains()
        val results = candidates.map { domain ->
            async(Dispatchers.IO) {
                val start = System.currentTimeMillis()
                try {
                    val ts = System.currentTimeMillis() / 1000L
                    val (token, tokenparam) = JMCrypto.tokenAndParam(ts)
                    val url = "https://$domain/categories/filter?page=1&order=&c=0&o=mv_w"
                    val req = Request.Builder()
                        .url(url)
                        .header("user-agent", API_USER_AGENT)
                        .header("token", token)
                        .header("tokenparam", tokenparam)
                        .build()
                    val res = probeClient.newCall(req).awaitBytes()
                    val ms = (System.currentTimeMillis() - start).toInt()
                    DomainProbeResult(domain, isImage = false, latencyMs = if (res.isSuccessful) ms else null, reachable = res.isSuccessful)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    DomainProbeResult(domain, isImage = false, latencyMs = null, reachable = false)
                }
            }
        }.awaitAll()

        val sorted = results.sortedWith(
            compareByDescending<DomainProbeResult> { it.reachable }
                .thenBy { it.latencyMs ?: Int.MAX_VALUE }
        )
        sorted.firstOrNull { it.reachable }?.let { fastest ->
            lock.withLock { preferredAPIDomain = fastest.domain }
        }
        sorted
    }

    suspend fun probeImageDomains(): List<DomainProbeResult> = coroutineScope {
        val candidates = currentImageDomains()
        val ref = "https://${currentPreferredAPIDomain() ?: DEFAULT_API_DOMAINS[0]}/"
        val results = candidates.map { domain ->
            async(Dispatchers.IO) {
                val start = System.currentTimeMillis()
                try {
                    val req = Request.Builder()
                        .url("https://$domain/media/albums/422866_3x4.jpg")
                        .header("User-Agent", API_USER_AGENT)
                        .header("Referer", ref)
                        .header("X-Requested-With", "com.JMComic3.app")
                        .header("Accept", "image/avif,image/webp,image/apng,image/*,*/*;q=0.8")
                        .build()
                    val res = probeClient.newCall(req).awaitBytes()
                    val ms = (System.currentTimeMillis() - start).toInt()
                    val ok = res.isSuccessful && res.body.size > 1024
                    DomainProbeResult(domain, isImage = true, latencyMs = if (ok) ms else null, reachable = ok)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    DomainProbeResult(domain, isImage = true, latencyMs = null, reachable = false)
                }
            }
        }.awaitAll()

        val sorted = results.sortedWith(
            compareByDescending<DomainProbeResult> { it.reachable }
                .thenBy { it.latencyMs ?: Int.MAX_VALUE }
        )
        sorted.firstOrNull { it.reachable }?.let { fastest ->
            lock.withLock { preferredImageDomain = fastest.domain }
        }
        sorted
    }

    private fun buildUrl(domain: String, path: String, query: Map<String, String>): String {
        val cleanPath = path.trimStart('/')
        val builder = "https://$domain/$cleanPath".toHttpUrlOrNull()!!.newBuilder()
        query.keys.sorted().forEach { k ->
            builder.addQueryParameter(k, query[k] ?: "")
        }
        return builder.build().toString()
    }

    private suspend fun requestJson(
        path: String,
        query: Map<String, String> = emptyMap(),
        secret: String = JMCrypto.TOKEN_SECRET
    ): JSONObject {
        val domains = currentAPIDomains()
        var lastError: Exception = JMAPIException("无可用域名")

        for (domain in domains) {
            try {
                val ts = System.currentTimeMillis() / 1000L
                val (token, tokenparam) = JMCrypto.tokenAndParam(ts, secret = secret)
                val url = buildUrl(domain, path, query)
                val req = Request.Builder()
                    .url(url)
                    .header("user-agent", API_USER_AGENT)
                    .header("token", token)
                    .header("tokenparam", tokenparam)
                    .build()

                val res = client.newCall(req).awaitBytes()
                if (!res.isSuccessful) throw JMAPIException("接口返回 HTTP ${res.code}")

                val root = JSONObject(String(res.body, Charsets.UTF_8))
                val code = root.optInt("code", -1)
                if (code != 200) {
                    val msg = root.optString("errorMsg", "")
                    throw JMAPIException(msg.ifEmpty { "接口错误 code=$code" })
                }
                val encoded = root.optString("data", "")
                if (encoded.isEmpty()) throw JMAPIException("接口未返回有效 data 字段")

                val plainBytes = JMCrypto.decryptResponseData(encoded, ts)
                val plainText = String(plainBytes, Charsets.UTF_8).trim()
                preferredAPIDomain = domain
                return if (plainText.startsWith("[")) {
                    JSONObject().apply { put("content", JSONArray(plainText)) }
                } else {
                    JSONObject(plainText)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw JMAPIException("全部接口域名均连接失败：${lastError.message}")
    }

    private suspend fun requestText(
        path: String,
        query: Map<String, String> = emptyMap(),
        secret: String = JMCrypto.SCRAMBLE_TOKEN_SECRET
    ): String {
        val domains = currentAPIDomains()
        var lastError: Exception = JMAPIException("无可用域名")
        for (domain in domains) {
            try {
                val ts = System.currentTimeMillis() / 1000L
                val (token, tokenparam) = JMCrypto.tokenAndParam(ts, secret = secret)
                val url = buildUrl(domain, path, query)
                val req = Request.Builder()
                    .url(url)
                    .header("user-agent", API_USER_AGENT)
                    .header("token", token)
                    .header("tokenparam", tokenparam)
                    .build()
                val res = client.newCall(req).awaitBytes()
                if (!res.isSuccessful) throw JMAPIException("HTTP ${res.code}")
                preferredAPIDomain = domain
                return String(res.body, Charsets.UTF_8)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw lastError
    }

    suspend fun ranking(
        kind: RankingKind,
        category: JMComicCategory = JMComicCategory.ALL,
        page: Int = 1,
        forceRefresh: Boolean = false
    ): RankingResponse {
        val cacheKey = "${kind.rawValue}:${category.rawValue}:$page"
        if (!forceRefresh) {
            lock.withLock {
                rankingCache[cacheKey]?.takeIf { it.isValid }?.let { return it.value }
            }
        }

        val data = requestJson(
            path = "/categories/filter",
            query = mapOf(
                "page" to page.coerceAtLeast(1).toString(),
                "order" to "",
                "c" to category.rawValue,
                "o" to kind.apiOrder
            )
        )
        var items = parseSummaryList(data.opt("content"))
        var total = asInt(data.opt("total"), items.size)
        var fallback = false

        if (kind == RankingKind.DAY && items.isEmpty()) {
            val weekData = requestJson(
                path = "/categories/filter",
                query = mapOf(
                    "page" to page.coerceAtLeast(1).toString(),
                    "order" to "",
                    "c" to category.rawValue,
                    "o" to RankingKind.WEEK.apiOrder
                )
            )
            items = parseSummaryList(weekData.opt("content"))
            total = asInt(weekData.opt("total"), items.size)
            fallback = true
        }

        val resp = RankingResponse(items, total, page, kind, fallback)
        if (resp.items.isNotEmpty()) {
            lock.withLock {
                if (rankingCache.size >= 40) {
                    val now = System.currentTimeMillis()
                    rankingCache.entries.removeAll { it.value.expiresAtMs <= now }
                    if (rankingCache.size >= 40) rankingCache.clear()
                }
                rankingCache[cacheKey] = CacheBox(resp, System.currentTimeMillis() + 600_000L)
            }
        }
        return resp
    }

    suspend fun categoryFilter(
        category: JMComicCategory,
        order: SearchOrder,
        page: Int = 1,
        localFavoriteIds: Set<String> = emptySet()
    ): RankingResponse {
        val data = requestJson(
            path = "/categories/filter",
            query = mapOf(
                "page" to page.coerceAtLeast(1).toString(),
                "order" to "",
                "c" to category.rawValue,
                "o" to order.serverOrder
            )
        )
        var items = parseSummaryList(data.opt("content"), localFavoriteIds)
        if (order == SearchOrder.FAVORITE_FIRST) {
            items = items.filter { it.isFavorite } + items.filter { !it.isFavorite }
        }
        val total = asInt(data.opt("total"), items.size)
        return RankingResponse(items, total, page, RankingKind.WEEK, fallbackToWeek = false)
    }

    suspend fun promoteSections(forceRefresh: Boolean = false): List<PromoteSection> {
        if (!forceRefresh) {
            lock.withLock {
                promoteCache?.takeIf { it.isValid }?.let { return it.value }
            }
        }
        val data = requestJson(path = "/promote", query = mapOf("page" to "0"))
        val arr = data.optJSONArray("content") ?: return emptyList()
        val sections = mutableListOf<PromoteSection>()
        for (i in 0 until arr.length()) {
            val row = arr.optJSONObject(i) ?: continue
            val title = asString(row.opt("title"))
            val type = asString(row.opt("type"))
            if (type == "library" || type == "novels") continue
            val items = parseSummaryList(row.opt("content"))
            if (items.isEmpty()) continue
            val rawId = asString(row.opt("id"))
            val slug = asString(row.opt("slug"))
            val sectionId = if (type == "category_id" && slug.isNotEmpty()) slug else rawId.ifEmpty { title }
            sections.add(PromoteSection(sectionId, title.ifEmpty { "推荐" }, type, slug, items))
        }
        if (sections.isNotEmpty()) {
            lock.withLock {
                promoteCache = CacheBox(sections, System.currentTimeMillis() + 600_000L)
            }
        }
        return sections
    }

    suspend fun promoteList(section: PromoteSection, page: Int = 1): Pair<List<AlbumSummary>, Int> {
        if (section.type == "category_id" && section.slug.isNotEmpty()) {
            val data = requestJson(
                path = "/categories/filter",
                query = mapOf(
                    "page" to page.coerceAtLeast(1).toString(),
                    "order" to "",
                    "c" to section.slug,
                    "o" to "mr"
                )
            )
            val items = parseSummaryList(data.opt("content"))
            val total = asInt(data.opt("total"), items.size)
            return items to total
        }
        val data = requestJson(
            path = "/promote_list",
            query = mapOf("id" to section.id, "page" to page.coerceAtLeast(1).toString())
        )
        val items = parseSummaryList(data.opt("list") ?: data.opt("content"))
        val total = asInt(data.opt("total"), items.size)
        return items to total
    }

    suspend fun latest(page: Int = 1): List<AlbumSummary> {
        val data = requestJson(path = "/latest", query = mapOf("page" to page.coerceAtLeast(1).toString()))
        return parseSummaryList(data.opt("content") ?: data.opt("list"))
    }

    suspend fun hotTags(forceRefresh: Boolean = false): List<String> {
        if (!forceRefresh) {
            lock.withLock {
                hotTagsCache?.takeIf { it.isValid }?.let { return it.value }
            }
        }
        val data = runCatching { requestJson(path = "/hot_tags") }.getOrNull() ?: return emptyList()
        val tags = asStringArray(data.opt("content"))
        if (tags.isNotEmpty()) {
            lock.withLock {
                hotTagsCache = CacheBox(tags, System.currentTimeMillis() + 3_600_000L)
            }
        }
        return tags
    }

    /** 官方分组标签表（GET /categories -> blocks），用于搜索首页标签分类与多标签筛选 */
    suspend fun tagBlocks(forceRefresh: Boolean = false): List<TagBlock> {
        if (!forceRefresh) {
            lock.withLock {
                tagBlocksCache?.takeIf { it.isValid }?.let { return it.value }
            }
        }
        val data = try {
            requestJson(path = "/categories")
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return emptyList()
        }
        val arr = data.optJSONArray("blocks") ?: return emptyList()
        val blocks = mutableListOf<TagBlock>()
        val seenTitles = HashSet<String>()
        for (i in 0 until arr.length()) {
            val row = arr.optJSONObject(i) ?: continue
            val title = asString(row.opt("title")).trim()
            val tags = asStringArray(row.opt("content"))
            if (title.isNotEmpty() && tags.isNotEmpty() && seenTitles.add(title)) {
                blocks.add(TagBlock(title, tags))
            }
        }
        if (blocks.isNotEmpty()) {
            lock.withLock {
                tagBlocksCache = CacheBox(blocks, System.currentTimeMillis() + 3_600_000L)
            }
        }
        return blocks
    }

    private fun extractDirectJMId(raw: String): String? {
        val s = raw.trim()
        if (s.isEmpty()) return null
        val stripped = if (s.startsWith("jm", ignoreCase = true)) {
            s.substring(2).trim()
        } else {
            s
        }
        return if (stripped.length in 4..9 && stripped.all { it.isDigit() }) stripped else null
    }

    private fun applyFavorites(
        items: List<AlbumSummary>,
        localFavoriteIds: Set<String>,
        order: SearchOrder
    ): List<AlbumSummary> {
        val updated = items.map { item ->
            if (localFavoriteIds.contains(item.id)) item.copy(isFavorite = true) else item
        }
        return if (order == SearchOrder.FAVORITE_FIRST) {
            updated.filter { it.isFavorite } + updated.filter { !it.isFavorite }
        } else {
            updated
        }
    }

    private suspend fun storeSearchCache(key: String, response: SearchResponse) {
        lock.withLock {
            if (searchCache.size >= 64) {
                val now = System.currentTimeMillis()
                searchCache.entries.removeAll { it.value.expiresAtMs <= now }
                if (searchCache.size >= 64) searchCache.clear()
            }
            searchCache[key] = CacheBox(response, System.currentTimeMillis() + 300_000L)
        }
    }

    suspend fun search(
        keyword: String,
        page: Int = 1,
        order: SearchOrder = SearchOrder.LATEST,
        scope: SearchScope = SearchScope.ALL,
        timeRange: SearchTimeRange = SearchTimeRange.ALL,
        localFavoriteIds: Set<String> = emptySet()
    ): SearchResponse {
        val trimmed = keyword.trim()
        if (trimmed.isEmpty()) {
            return SearchResponse(emptyList(), 0, 1, "", order)
        }

        val cacheKey = "$trimmed|$page|${order.serverOrder}|${scope.rawValue}|${timeRange.rawValue}"
        lock.withLock { searchCache[cacheKey]?.takeIf { it.isValid }?.value }?.let { cached ->
            return cached.copy(
                items = applyFavorites(cached.items, localFavoriteIds, order),
                order = order
            )
        }

        // 综合模式下输入纯数字车号或 JM+数字：先尝试精确定位，未命中再回退关键词搜索
        var lookupNotice: String? = null
        if (scope == SearchScope.ALL && page == 1) {
            val directId = extractDirectJMId(trimmed)
            if (directId != null) {
                try {
                    val detail = album(directId)
                    val summary = AlbumSummary(
                        id = detail.id,
                        title = detail.title,
                        author = detail.authors.firstOrNull() ?: "",
                        isFavorite = localFavoriteIds.contains(detail.id)
                    )
                    val exact = SearchResponse(
                        items = listOf(summary),
                        total = 1,
                        page = 1,
                        keyword = trimmed,
                        order = order,
                        effectiveScope = SearchScope.ALL,
                        hasMore = false,
                        notice = "已通过车号 JM${detail.id} 精确定位"
                    )
                    storeSearchCache(cacheKey, exact)
                    return exact
                } catch (e: CancellationException) {
                    throw e
                } catch (e: JMAPIException) {
                    lookupNotice = if (e.message?.contains("找不到") == true) {
                        "未找到车号 JM$directId（可能车号有误或仅登录可见），以下为关键词搜索结果"
                    } else {
                        "车号 JM$directId 精确定位失败，已自动回退关键词搜索"
                    }
                } catch (_: Exception) {
                    lookupNotice = "车号 JM$directId 精确定位失败，已自动回退关键词搜索"
                }
            }
        }

        var response = searchWithScope(trimmed, page, order, scope, timeRange, localFavoriteIds)
        if (response.items.isEmpty() && page == 1 && scope == SearchScope.AUTHOR) {
            val fallback = try {
                searchWithScope(trimmed, page, order, SearchScope.ALL, timeRange, localFavoriteIds)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (fallback != null && fallback.items.isNotEmpty()) {
                response = fallback.copy(effectiveScope = SearchScope.ALL)
            }
        }
        if (lookupNotice != null) {
            response = response.copy(notice = lookupNotice)
        }
        if (response.items.isNotEmpty()) {
            storeSearchCache(cacheKey, response)
        }
        return response
    }

    /** 多标签组合筛选（借鉴 NoAD-Smiple-JMReader：单标签直走原生 main_tag=3；多标签各取前 3 页在本地做交集/并集） */
    suspend fun tagSearch(
        tags: List<String>,
        mode: TagFilterMode = TagFilterMode.AND,
        order: SearchOrder = SearchOrder.LATEST,
        timeRange: SearchTimeRange = SearchTimeRange.ALL,
        page: Int = 1,
        pageSize: Int = 80,
        localFavoriteIds: Set<String> = emptySet()
    ): SearchResponse {
        val cleaned = LinkedHashSet<String>()
        for (raw in tags) {
            val t = raw.trim()
            if (t.isNotEmpty()) {
                cleaned.add(t)
                if (cleaned.size >= 5) break
            }
        }
        val tagList = cleaned.toList()
        if (tagList.isEmpty()) {
            return SearchResponse(emptyList(), 0, 1, "", order, effectiveScope = SearchScope.TAG)
        }
        if (tagList.size == 1) {
            return search(
                keyword = tagList[0],
                page = page,
                order = order,
                scope = SearchScope.TAG,
                timeRange = timeRange,
                localFavoriteIds = localFavoriteIds
            )
        }

        val maxPagesPerTag = 3
        val cacheKey = "${tagList.joinToString(",")}|${mode.rawValue}|${order.serverOrder}|${timeRange.rawValue}"
        val combined: List<AlbumSummary> = lock.withLock {
            tagSearchCache[cacheKey]?.takeIf { it.isValid }?.value
        } ?: run {
            val target = (page + 1) * pageSize
            val seen = LinkedHashMap<String, AlbumSummary>()
            val ranks = tagList.associateWith { mutableMapOf<String, Int>() }
            val exhausted = tagList.associateWith { false }.toMutableMap()
            val counts = tagList.associateWith { 0 }.toMutableMap()

            for (pageNo in 1..maxPagesPerTag) {
                var progressed = false
                for (tag in tagList) {
                    if (exhausted[tag] == true) continue
                    val resp = searchWithScope(
                        trimmed = tag,
                        page = pageNo,
                        order = order,
                        scope = SearchScope.TAG,
                        timeRange = timeRange,
                        localFavoriteIds = localFavoriteIds
                    )
                    val batch = resp.items
                    if (batch.size < pageSize) exhausted[tag] = true
                    if (batch.isEmpty()) continue
                    progressed = true
                    val base = counts[tag] ?: 0
                    counts[tag] = base + batch.size
                    val tagRank = ranks[tag]!!
                    batch.forEachIndexed { offset, item ->
                        tagRank.putIfAbsent(item.id, base + offset)
                        seen.putIfAbsent(item.id, item)
                    }
                }
                if (!progressed) break
                val matched = combinedTagIds(seen, ranks, tagList, mode)
                if (matched.size >= target || exhausted.values.all { it }) break
            }

            val keepIds = combinedTagIds(seen, ranks, tagList, mode).sortedBy { aid ->
                tagList.mapNotNull { ranks[it]?.get(aid) }.minOrNull() ?: Int.MAX_VALUE
            }
            val resultList = keepIds.mapNotNull { seen[it] }
            lock.withLock {
                if (tagSearchCache.size >= 32) {
                    val now = System.currentTimeMillis()
                    tagSearchCache.entries.removeAll { it.value.expiresAtMs <= now }
                    if (tagSearchCache.size >= 32) tagSearchCache.clear()
                }
                tagSearchCache[cacheKey] = CacheBox(resultList, System.currentTimeMillis() + 3_600_000L)
            }
            resultList
        }

        val ordered = applyFavorites(combined, localFavoriteIds, order)
        val start = ((page - 1) * pageSize).coerceAtLeast(0)
        val end = (start + pageSize).coerceAtMost(ordered.size)
        val slice = if (start < end) ordered.subList(start, end) else emptyList()
        return SearchResponse(
            items = slice,
            total = ordered.size,
            page = page,
            keyword = tagList.joinToString(" + "),
            order = order,
            effectiveScope = SearchScope.TAG,
            hasMore = end < ordered.size,
            isApproximate = true
        )
    }

    private fun combinedTagIds(
        seen: Map<String, AlbumSummary>,
        ranks: Map<String, Map<String, Int>>,
        tags: List<String>,
        mode: TagFilterMode
    ): List<String> = when (mode) {
        TagFilterMode.AND -> seen.keys.filter { aid -> tags.all { ranks[it]?.containsKey(aid) == true } }
        TagFilterMode.OR -> seen.keys.toList()
    }

    private suspend fun searchWithScope(
        trimmed: String,
        page: Int,
        order: SearchOrder,
        scope: SearchScope,
        timeRange: SearchTimeRange,
        localFavoriteIds: Set<String>
    ): SearchResponse {
        val serverOrder = order.serverOrder
        val variants = ChineseTextHelper.searchVariants(trimmed)
        if (variants.size <= 1) {
            return searchSingleVariant(trimmed, page, order, serverOrder, scope, timeRange, localFavoriteIds)
        }

        val results = coroutineScope {
            variants.mapIndexed { idx, variant ->
                async {
                    idx to try {
                        searchSingleVariant(variant, page, order, serverOrder, scope, timeRange, localFavoriteIds)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                }
            }.awaitAll()
                .mapNotNull { (idx, r) -> if (r != null) idx to r else null }
                .sortedBy { it.first }
        }

        if (results.isEmpty()) {
            return searchSingleVariant(trimmed, page, order, serverOrder, scope, timeRange, localFavoriteIds)
        }

        val seen = HashSet<String>()
        val merged = mutableListOf<AlbumSummary>()
        val lists = results.map { it.second.items }
        val maxLen = lists.maxOfOrNull { it.size } ?: 0
        for (rowIdx in 0 until maxLen) {
            for (list in lists) {
                if (rowIdx < list.size) {
                    val item = list[rowIdx]
                    if (seen.add(item.id)) merged.add(item)
                }
            }
        }

        val finalItems = if (order == SearchOrder.FAVORITE_FIRST) {
            merged.filter { it.isFavorite } + merged.filter { !it.isFavorite }
        } else {
            merged
        }
        val maxTotal = results.maxOfOrNull { it.second.total } ?: finalItems.size
        val anyHasMore = results.any { it.second.hasMore }
        return SearchResponse(
            items = finalItems,
            total = maxOf(maxTotal, finalItems.size),
            page = page,
            keyword = trimmed,
            order = order,
            hasMore = anyHasMore || finalItems.size >= 80
        )
    }

    private suspend fun searchSingleVariant(
        keyword: String,
        page: Int,
        order: SearchOrder,
        serverOrder: String,
        scope: SearchScope,
        timeRange: SearchTimeRange,
        localFavoriteIds: Set<String>
    ): SearchResponse {
        val data = requestJson(
            path = "/search",
            query = mapOf(
                "main_tag" to scope.rawValue,
                "search_query" to keyword,
                "page" to page.coerceAtLeast(1).toString(),
                "o" to serverOrder,
                "t" to timeRange.rawValue
            )
        )
        val redirectAid = asString(data.opt("redirect_aid"))
        if (redirectAid.isNotEmpty() && redirectAid != "0") {
            val detail = album(redirectAid)
            val summary = AlbumSummary(
                id = detail.id,
                title = detail.title,
                author = detail.authors.firstOrNull() ?: "",
                isFavorite = localFavoriteIds.contains(detail.id)
            )
            return SearchResponse(
                items = listOf(summary),
                total = 1,
                page = 1,
                keyword = keyword,
                order = order,
                hasMore = false,
                notice = "已通过车号 JM${detail.id} 精确定位"
            )
        }

        var items = parseSummaryList(data.opt("content"), localFavoriteIds)
        if (order == SearchOrder.FAVORITE_FIRST) {
            items = items.filter { it.isFavorite } + items.filter { !it.isFavorite }
        }
        val total = asInt(data.opt("total"), items.size)
        val hasMore = items.size >= 80 || page * 80 < total
        return SearchResponse(items, total, page, keyword, order, hasMore = hasMore)
    }

    suspend fun album(
        id: String,
        allowRedirect: Boolean = true,
        forceRefresh: Boolean = false
    ): AlbumDetail {
        val aid = id.trim()
        if (!forceRefresh) {
            lock.withLock {
                albumCache[aid]?.takeIf { it.isValid }?.let { return it.value }
            }
        }
        val data = requestJson(path = "/album", query = mapOf("id" to aid))
        val albumId = asString(data.opt("id"), aid)
        val seriesId = asString(data.opt("series_id"))
        if (allowRedirect && seriesId.isNotEmpty() && seriesId != "0" && seriesId != albumId) {
            val redirected = album(seriesId, allowRedirect = false, forceRefresh = forceRefresh)
            lock.withLock {
                albumCache[aid] = CacheBox(redirected, System.currentTimeMillis() + 1_800_000L)
            }
            return redirected
        }

        val title = asString(data.opt("name"))
        if (title.isEmpty()) {
            throw JMAPIException("找不到本子 $aid，可能不存在或仅登录可见")
        }

        val authors = asAuthorList(data.opt("author"))
        val tags = asStringArray(data.opt("tags"))
        val desc = asString(data.opt("description"))
        val pageCount = asInt(data.opt("total_photos"))
        val views = asString(data.opt("total_views"))
        val likes = asString(data.opt("likes"))

        val chapters = mutableListOf<ChapterItem>()
        val seriesArr = data.optJSONArray("series")
        if (seriesArr != null && seriesArr.length() > 0) {
            for (i in 0 until seriesArr.length()) {
                val row = seriesArr.optJSONObject(i) ?: continue
                val cid = asString(row.opt("id"))
                val ctitle = asString(row.opt("name"))
                if (cid.isNotEmpty()) {
                    val nextIndex = chapters.size + 1
                    chapters.add(ChapterItem(cid, ctitle.ifEmpty { "第 $nextIndex 话" }, nextIndex))
                }
            }
        }
        if (chapters.isEmpty()) {
            chapters.add(ChapterItem(albumId, title, 1))
        }

        val detail = AlbumDetail(albumId, title, authors, tags, desc, pageCount, views, likes, chapters)
        val box = CacheBox(detail, System.currentTimeMillis() + 1_800_000L)
        lock.withLock {
            if (albumCache.size >= 60) {
                val now = System.currentTimeMillis()
                albumCache.entries.removeAll { it.value.expiresAtMs <= now }
                if (albumCache.size >= 60) albumCache.clear()
            }
            albumCache[aid] = box
            albumCache[albumId] = box
        }
        return detail
    }

    suspend fun chapter(photoId: String): PhotoDetail {
        val pid = photoId.trim()
        lock.withLock {
            photoCache[pid]?.let { return it }
        }
        val data = requestJson(path = "/chapter", query = mapOf("id" to pid))
        val images = asStringArray(data.opt("images"))
        val title = asString(data.opt("name"))
        val scrambleId = fetchScrambleId(pid)
        val domain = currentImageDomains().firstOrNull() ?: DEFAULT_IMAGE_DOMAINS[0]
        val detail = PhotoDetail(pid, title, images, scrambleId, domain)
        lock.withLock {
            photoCache[pid] = detail
        }
        return detail
    }

    private suspend fun fetchScrambleId(photoId: String): Int {
        lock.withLock {
            scrambleCache[photoId]?.let { return it }
        }
        val ts = System.currentTimeMillis() / 1000L
        val html = runCatching {
            requestText(
                path = "/chapter_view_template",
                query = mapOf(
                    "id" to photoId,
                    "mode" to "vertical",
                    "page" to "0",
                    "app_img_shunt" to "1",
                    "express" to "off",
                    "v" to ts.toString()
                ),
                secret = JMCrypto.SCRAMBLE_TOKEN_SECRET
            )
        }.getOrNull()

        if (!html.isNullOrEmpty()) {
            val m = Regex("""var\s+scramble_id\s*=\s*(\d+);""").find(html)
            val parsed = m?.groupValues?.getOrNull(1)?.toIntOrNull()
            if (parsed != null) {
                lock.withLock { scrambleCache[photoId] = parsed }
                return parsed
            }
        }
        lock.withLock { scrambleCache[photoId] = ImageDescrambler.SCRAMBLE_220980 }
        return ImageDescrambler.SCRAMBLE_220980
    }

    private fun makeImageRequest(url: String): Request {
        val refDomain = preferredAPIDomain ?: DEFAULT_API_DOMAINS[0]
        return Request.Builder()
            .url(url)
            .header("Referer", "https://$refDomain/")
            .header("User-Agent", API_USER_AGENT)
            .header("X-Requested-With", "com.JMComic3.app")
            .header("Accept", "image/avif,image/webp,image/apng,image/*,*/*;q=0.8")
            .build()
    }

    suspend fun loadCoverBitmap(albumId: String): Bitmap? {
        getMemoryCover(albumId)?.let { return it }
        val bytes = fetchCoverData(albumId)
        val bmp = withContext(Dispatchers.Default) {
            ImageSizingHelper.decode(bytes, maxPixelDimension = 640)
        }
        if (bmp != null) {
            putMemoryCover(albumId, bmp)
        }
        return bmp
    }

    suspend fun fetchCoverData(albumId: String): ByteArray {
        val cachedFile = File(coverCacheDir, "$albumId.jpg")
        if (cachedFile.exists() && cachedFile.length() > 1024L) {
            return withContext(Dispatchers.IO) { cachedFile.readBytes() }
        }

        val (deferred, isOwner) = lock.withLock {
            val existing = inFlightCovers[albumId]
            if (existing != null) {
                existing to false
            } else {
                val created = CompletableDeferred<ByteArray>()
                inFlightCovers[albumId] = created
                created to true
            }
        }

        if (!isOwner) return deferred.await()

        return try {
            val data = performFetchCover(albumId, cachedFile)
            (deferred as CompletableDeferred<ByteArray>).complete(data)
            data
        } catch (t: Throwable) {
            (deferred as CompletableDeferred<ByteArray>).completeExceptionally(t)
            throw t
        } finally {
            lock.withLock { inFlightCovers.remove(albumId) }
        }
    }

    private suspend fun performFetchCover(albumId: String, cachedFile: File): ByteArray {
        val domains = currentImageDomains()
        var lastError: Exception = JMAPIException("封面加载失败")
        for (domain in domains) {
            for (suffix in listOf("_3x4", "")) {
                try {
                    val req = makeImageRequest("https://$domain/media/albums/$albumId$suffix.jpg")
                    val res = client.newCall(req).awaitBytes()
                    if (res.isSuccessful && res.body.size > 2048) {
                        preferredImageDomain = domain
                        withContext(Dispatchers.IO) {
                            runCatching { cachedFile.writeBytes(res.body) }
                        }
                        return res.body
                    } else {
                        lastError = JMAPIException("HTTP ${res.code}")
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    lastError = e
                }
            }
        }
        throw lastError
    }

    suspend fun fetchPageData(
        photoId: String,
        imageName: String,
        scrambleId: Int,
        forceRefresh: Boolean = false
    ): ByteArray {
        val chapterDir = File(pageCacheDir, photoId).apply { mkdirs() }
        val safeName = imageName.replace('/', '_')
        val cachedFile = File(chapterDir, "$safeName.decoded.jpg")
        if (forceRefresh) {
            withContext(Dispatchers.IO) { runCatching { cachedFile.delete() } }
        } else if (cachedFile.exists() && cachedFile.length() > 1024L) {
            return withContext(Dispatchers.IO) { cachedFile.readBytes() }
        }

        val key = "$photoId/$imageName"
        if (!forceRefresh) {
            val existing = lock.withLock { inFlightPages[key] }
            if (existing != null) return existing.await()
        }

        val created = CompletableDeferred<ByteArray>()
        lock.withLock { inFlightPages[key] = created }

        return try {
            val data = performFetchPage(photoId, imageName, scrambleId, cachedFile)
            created.complete(data)
            data
        } catch (t: Throwable) {
            created.completeExceptionally(t)
            throw t
        } finally {
            lock.withLock { inFlightPages.remove(key) }
        }
    }

    private suspend fun performFetchPage(
        photoId: String,
        imageName: String,
        scrambleId: Int,
        cachedFile: File
    ): ByteArray {
        val domains = currentImageDomains()
        var lastError: Exception = JMAPIException("页图加载失败")
        val encodedName = imageName.split("/").joinToString("/") { part ->
            URLEncoder.encode(part, "UTF-8").replace("+", "%20")
        }

        for (domain in domains) {
            try {
                val req = makeImageRequest("https://$domain/media/photos/$photoId/$encodedName")
                val res = client.newCall(req).awaitBytes()
                if (res.isSuccessful && res.body.size > 512) {
                    preferredImageDomain = domain
                    val decoded = withContext(Dispatchers.Default) {
                        ImageDescrambler.descramble(res.body, photoId, scrambleId, imageName)
                    }
                    withContext(Dispatchers.IO) {
                        runCatching { cachedFile.writeBytes(decoded) }
                    }
                    return decoded
                } else {
                    lastError = JMAPIException("HTTP ${res.code}")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw lastError
    }

    private suspend fun Call.awaitBytes(): HttpResult = suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation { cancel() }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) cont.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                try {
                    response.use { resp ->
                        val bytes = resp.body?.bytes() ?: ByteArray(0)
                        if (cont.isActive) {
                            cont.resume(HttpResult(resp.code, resp.isSuccessful, bytes))
                        }
                    }
                } catch (t: Throwable) {
                    if (cont.isActive) cont.resumeWithException(t)
                }
            }
        })
    }

    private fun parseSummaryList(raw: Any?, localFavoriteIds: Set<String> = emptySet()): List<AlbumSummary> {
        val arr = raw as? JSONArray ?: return emptyList()
        val result = mutableListOf<AlbumSummary>()
        for (i in 0 until arr.length()) {
            val row = arr.optJSONObject(i) ?: continue
            val aid = asString(row.opt("id"))
            if (aid.isEmpty()) continue
            val title = asString(row.opt("name"))
            val author = asString(row.opt("author"))
            val serverFav = asBool(row.opt("is_favorite"))
            result.add(AlbumSummary(aid, title, author, localFavoriteIds.contains(aid) || serverFav))
        }
        return result
    }

    private fun asString(value: Any?, fallback: String = ""): String {
        if (value == null || value === JSONObject.NULL) return fallback
        return when (value) {
            is String -> value
            is Number -> value.toString()
            else -> value.toString()
        }
    }

    private fun asInt(value: Any?, fallback: Int = 0): Int {
        if (value == null || value === JSONObject.NULL) return fallback
        return when (value) {
            is Number -> value.toInt()
            is String -> value.trim().toIntOrNull() ?: fallback
            else -> fallback
        }
    }

    private fun asBool(value: Any?): Boolean {
        if (value == null || value === JSONObject.NULL) return false
        return when (value) {
            is Boolean -> value
            is Number -> value.toInt() != 0
            is String -> value.trim().lowercase() in setOf("1", "true", "yes", "on")
            else -> false
        }
    }

    private fun asAuthorList(value: Any?): List<String> {
        return when (value) {
            is JSONArray -> buildList {
                for (i in 0 until value.length()) {
                    val s = asString(value.opt(i)).trim()
                    if (s.isNotEmpty()) add(s)
                }
            }
            is String -> {
                val trimmed = value.trim()
                if (trimmed.isEmpty()) emptyList()
                else trimmed.split(",", "，", "、").map { it.trim() }.filter { it.isNotEmpty() }
            }
            else -> emptyList()
        }
    }

    private fun asStringArray(value: Any?): List<String> {
        return when (value) {
            is JSONArray -> buildList {
                for (i in 0 until value.length()) {
                    val s = asString(value.opt(i)).trim()
                    if (s.isNotEmpty()) add(s)
                }
            }
            is String -> value.split(" ").map { it.trim() }.filter { it.isNotEmpty() }
            else -> emptyList()
        }
    }
}
