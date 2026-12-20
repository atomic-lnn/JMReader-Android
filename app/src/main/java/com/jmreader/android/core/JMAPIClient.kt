package com.jmreader.android.core

import android.content.SharedPreferences
import android.graphics.Bitmap
import android.util.LruCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.ConnectException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

open class JMAPIException(message: String) : Exception(message)
class JMAuthRequiredException(message: String) : JMAPIException(message)
class JMBusinessException(val code: Int, message: String) : JMAPIException(message.ifEmpty { "接口错误 code=$code" })

class JMAPIClient(
    initialSettings: AppSettings,
    cacheRoot: File,
    private val prefs: SharedPreferences? = null,
    initialAuthAVS: String? = null,
    initialAuthJWT: String? = null,
    initialDynamicDomains: List<String> = emptyList(),
    initialDynamicImageDomains: List<String> = emptyList()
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

        private const val PREF_API_DOMAIN = "preferred_api_domain"
        private const val PREF_IMAGE_DOMAIN = "preferred_image_domain"
        private const val DOMAIN_COOLDOWN_MS = 90_000L
    }

    private data class CacheBox<T>(val value: T, val expiresAtMs: Long) {
        val isValid: Boolean get() = System.currentTimeMillis() < expiresAtMs
    }

    private data class HttpResult(
        val code: Int,
        val isSuccessful: Boolean,
        val body: ByteArray,
        val setCookies: List<String> = emptyList()
    )

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .build()

    private val probeClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .callTimeout(6, TimeUnit.SECONDS)
        .build()

    private val lock = Mutex()
    private var settings: AppSettings = initialSettings
    @Volatile var activeAppVersion: String = JMCrypto.DEFAULT_APP_VERSION
        private set
    private var dynamicAPIDomains: List<String> = initialDynamicDomains
        .map { cleanDomain(it) }.filter { it.isNotEmpty() }.distinct()
    private var dynamicImageDomains: List<String> = initialDynamicImageDomains
        .map { cleanDomain(it) }.filter { it.isNotEmpty() }.distinct()
    @Volatile var preferredAPIDomain: String? =
        prefs?.getString(PREF_API_DOMAIN, null)?.trim()?.takeIf { it.isNotEmpty() }
        private set
    @Volatile var preferredImageDomain: String? =
        prefs?.getString(PREF_IMAGE_DOMAIN, null)?.trim()?.takeIf { it.isNotEmpty() }
        private set

    private val failedAPIDomains = mutableMapOf<String, Long>()
    private val failedImageDomains = mutableMapOf<String, Long>()

    @Volatile private var authAVS: String? = initialAuthAVS?.trim()?.takeIf { it.isNotEmpty() }
    @Volatile private var authJWT: String? = initialAuthJWT?.trim()?.takeIf { it.isNotEmpty() }

    private var serverSettingCache: CacheBox<JMServerSetting>? = null
    private var serverScrambleId: Int? = null
    private var serverScrambleIdFetchedAtMs: Long = 0L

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

    private fun savePreferredAPIDomainLocked(domain: String?) {
        val cleaned = domain?.trim()?.takeIf { it.isNotEmpty() }
        preferredAPIDomain = cleaned
        prefs?.edit()?.apply {
            if (cleaned != null) putString(PREF_API_DOMAIN, cleaned) else remove(PREF_API_DOMAIN)
            apply()
        }
    }

    private fun savePreferredImageDomainLocked(domain: String?) {
        val cleaned = domain?.trim()?.takeIf { it.isNotEmpty() }
        preferredImageDomain = cleaned
        prefs?.edit()?.apply {
            if (cleaned != null) putString(PREF_IMAGE_DOMAIN, cleaned) else remove(PREF_IMAGE_DOMAIN)
            apply()
        }
    }

    suspend fun updateSettings(newSettings: AppSettings) = lock.withLock {
        if (newSettings.apiDomains != settings.apiDomains) {
            savePreferredAPIDomainLocked(null)
            failedAPIDomains.clear()
            promoteCache = null
            rankingCache.clear()
            hotTagsCache = null
            tagBlocksCache = null
            searchCache.clear()
            tagSearchCache.clear()
        }
        if (newSettings.imageDomains != settings.imageDomains) {
            savePreferredImageDomainLocked(null)
            failedImageDomains.clear()
        }
        settings = newSettings
    }

    suspend fun setAuth(avs: String?, jwtToken: String?) = lock.withLock {
        authAVS = avs?.trim()?.takeIf { it.isNotEmpty() }
        authJWT = jwtToken?.trim()?.takeIf { it.isNotEmpty() }
        clearUserScopedCachesLocked()
    }

    suspend fun clearAuth() = lock.withLock {
        authAVS = null
        authJWT = null
        clearUserScopedCachesLocked()
    }

    fun hasAuth(): Boolean = !authAVS.isNullOrEmpty()

    private fun clearUserScopedCachesLocked() {
        albumCache.clear()
        promoteCache = null
        rankingCache.clear()
        searchCache.clear()
        tagSearchCache.clear()
    }

    suspend fun setDynamicDomains(domains: List<String>) = lock.withLock {
        val seen = LinkedHashSet<String>()
        domains.map { cleanDomain(it) }.filter { it.isNotEmpty() }.forEach { seen.add(it) }
        dynamicAPIDomains = seen.toList()
    }

    suspend fun setDynamicImageDomains(domains: List<String>) = lock.withLock {
        val seen = LinkedHashSet<String>()
        domains.map { cleanDomain(it) }.filter { it.isNotEmpty() }.forEach { seen.add(it) }
        dynamicImageDomains = seen.toList()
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
        if (c.isNotEmpty()) {
            failedAPIDomains.remove(c)
            savePreferredAPIDomainLocked(c)
        }
    }

    suspend fun selectImageDomain(domain: String) = lock.withLock {
        val c = cleanDomain(domain)
        if (c.isNotEmpty()) {
            failedImageDomains.remove(c)
            savePreferredImageDomainLocked(c)
        }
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
        val base = when {
            custom.isNotEmpty() -> custom
            dynamicImageDomains.isNotEmpty() -> (dynamicImageDomains + DEFAULT_IMAGE_DOMAINS).distinct()
            else -> DEFAULT_IMAGE_DOMAINS
        }.toMutableList()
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

    private suspend fun orderedAPIDomains(): List<String> = lock.withLock {
        val all = apiDomainsLocked()
        val now = System.currentTimeMillis()
        val fresh = mutableListOf<String>()
        val cooling = mutableListOf<String>()
        for (domain in all) {
            val until = failedAPIDomains[domain]
            if (until != null && until > now) cooling.add(domain) else fresh.add(domain)
        }
        fresh + cooling
    }

    private suspend fun orderedImageDomains(): List<String> = lock.withLock {
        val all = imageDomainsLocked()
        val now = System.currentTimeMillis()
        val fresh = mutableListOf<String>()
        val cooling = mutableListOf<String>()
        for (domain in all) {
            val until = failedImageDomains[domain]
            if (until != null && until > now) cooling.add(domain) else fresh.add(domain)
        }
        fresh + cooling
    }

    private fun mapAllDomainsError(err: Throwable): JMAPIException {
        if (err is JMAPIException && err !is JMAuthRequiredException && err !is JMBusinessException) {
            if (err.message?.startsWith("全部接口域名均连接失败") == true) return err
        }
        val msg = err.message ?: err.javaClass.simpleName
        return if (err is SSLException || err is ConnectException) {
            JMAPIException("全部接口域名均连接失败：$msg（请确认已开启代理/VPN 并放行禁漫域名，或在「我的 → 线路测速」检查连通性）")
        } else {
            JMAPIException("全部接口域名均连接失败：$msg")
        }
    }

    /** 调用禁漫官方 GET /setting，同步最新客户端版本号、动态图床域名（img_host）与全局 scramble_id */
    suspend fun syncServerSetting(forceRefresh: Boolean = false): JMServerSetting {
        if (!forceRefresh) {
            lock.withLock {
                serverSettingCache?.takeIf { it.isValid }?.let { return it.value }
            }
        }
        val data = requestJson(path = "/setting", includeAuth = false)
        val rawVersion = asString(data.opt("jm3_version"), asString(data.opt("version"))).trim()
        if (rawVersion.isNotEmpty() && JMCrypto.isVersionNewer(rawVersion, activeAppVersion)) {
            activeAppVersion = rawVersion
        }

        val hosts = LinkedHashSet<String>()
        fun addHost(raw: String) {
            val cleaned = cleanDomain(raw)
            if (cleaned.isNotEmpty() && cleaned.contains(".")) hosts.add(cleaned)
        }
        addHost(asString(data.opt("img_host")))
        for (extra in asStringArray(data.opt("img_hosts") ?: data.opt("cdn_list"))) {
            addHost(extra)
        }
        val hostList = hosts.toList()
        if (hostList.isNotEmpty()) {
            setDynamicImageDomains(hostList)
        }

        val sid = asInt(data.opt("scramble_id"))
        val parsedScrambleId = sid.takeIf { it > 0 }
        lock.withLock {
            if (parsedScrambleId != null) {
                serverScrambleId = parsedScrambleId
                serverScrambleIdFetchedAtMs = System.currentTimeMillis()
            }
        }
        val setting = JMServerSetting(
            appVersion = activeAppVersion,
            imageHosts = hostList,
            scrambleId = parsedScrambleId
        )
        lock.withLock {
            serverSettingCache = CacheBox(setting, System.currentTimeMillis() + 21_600_000L)
        }
        return setting
    }

    suspend fun refreshDynamicDomains(): List<String> = coroutineScope {
        val jobs = DOMAIN_SERVER_URLS.map { urlStr ->
            async(Dispatchers.IO) {
                runCatching {
                    val req = Request.Builder()
                        .url(urlStr)
                        .header("User-Agent", API_USER_AGENT)
                        .build()
                    val res = probeClient.newCall(req).awaitBytes()
                    if (!res.isSuccessful) throw JMAPIException("HTTP ${res.code}")
                    val text = String(res.body, Charsets.UTF_8)
                    if (text.isEmpty()) throw JMAPIException("动态域名返回为空")
                    val parsed = JMCrypto.decryptDomainServerText(text)
                    if (parsed.isEmpty()) throw JMAPIException("动态域名配置为空")
                    parsed
                }
            }
        }
        var lastErr: Throwable = JMAPIException("动态域名配置获取失败")
        for (job in jobs) {
            val outcome = job.await()
            val parsed = outcome.getOrNull()
            if (parsed != null) {
                jobs.forEach { it.cancel() }
                lock.withLock {
                    dynamicAPIDomains = parsed
                    failedAPIDomains.clear()
                    if (preferredAPIDomain == null || !parsed.contains(preferredAPIDomain)) {
                        savePreferredAPIDomainLocked(parsed.first())
                    }
                }
                return@coroutineScope parsed
            }
            val err = outcome.exceptionOrNull()
            if (err != null) {
                if (err is CancellationException) throw err
                lastErr = err
            }
        }
        throw (lastErr as? Exception) ?: JMAPIException(lastErr.message ?: "动态域名配置获取失败")
    }

    suspend fun probeAPIDomains(): List<DomainProbeResult> = coroutineScope {
        val candidates = orderedAPIDomains()
        val appVer = activeAppVersion
        val results = candidates.map { domain ->
            async(Dispatchers.IO) {
                val start = System.currentTimeMillis()
                try {
                    val ts = System.currentTimeMillis() / 1000L
                    val (token, tokenparam) = JMCrypto.tokenAndParam(ts, appVersion = appVer)
                    val url = "https://$domain/categories/filter?page=1&order=&c=0&o=mv_w"
                    val req = Request.Builder()
                        .url(url)
                        .header("user-agent", API_USER_AGENT)
                        .header("token", token)
                        .header("tokenparam", tokenparam)
                        .build()
                    val res = probeClient.newCall(req).awaitBytes()
                    val ms = (System.currentTimeMillis() - start).toInt()
                    val validJM = if (res.isSuccessful) {
                        val root = JMCrypto.extractJsonObject(res.body)
                        val code = root?.optInt("code", -1) ?: -1
                        val encoded = root?.optString("data", "") ?: ""
                        code == 200 && encoded.isNotEmpty() && runCatching {
                            JMCrypto.decryptResponseData(encoded, ts)
                        }.isSuccess
                    } else false
                    DomainProbeResult(domain, isImage = false, latencyMs = if (validJM) ms else null, reachable = validJM)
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
        lock.withLock {
            val now = System.currentTimeMillis()
            for (r in sorted) {
                if (r.reachable) failedAPIDomains.remove(r.domain)
                else failedAPIDomains[r.domain] = now + DOMAIN_COOLDOWN_MS
            }
            sorted.firstOrNull { it.reachable }?.let { fastest ->
                savePreferredAPIDomainLocked(fastest.domain)
            }
        }
        sorted
    }

    suspend fun probeImageDomains(): List<DomainProbeResult> = coroutineScope {
        val candidates = orderedImageDomains()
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
                    val ok = res.isSuccessful && res.body.size > 1024 && OfflineExportHelper.isValidImageBytes(res.body)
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
        lock.withLock {
            val now = System.currentTimeMillis()
            for (r in sorted) {
                if (r.reachable) failedImageDomains.remove(r.domain)
                else failedImageDomains[r.domain] = now + DOMAIN_COOLDOWN_MS
            }
            sorted.firstOrNull { it.reachable }?.let { fastest ->
                savePreferredImageDomainLocked(fastest.domain)
            }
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

    private suspend fun performSingleAPIRequest(
        domain: String,
        path: String,
        query: Map<String, String>,
        method: String,
        formBody: Map<String, String>?,
        includeAuth: Boolean,
        secret: String
    ): Pair<JSONObject, List<String>> {
        val ts = System.currentTimeMillis() / 1000L
        val (token, tokenparam) = JMCrypto.tokenAndParam(ts, appVersion = activeAppVersion, secret = secret)
        val url = buildUrl(domain, path, query)
        val reqBuilder = Request.Builder()
            .url(url)
            .header("user-agent", API_USER_AGENT)
            .header("token", token)
            .header("tokenparam", tokenparam)

        if (includeAuth) {
            val avs = authAVS
            if (!avs.isNullOrEmpty()) {
                reqBuilder.header("Cookie", "AVS=$avs")
            }
            val jwt = authJWT
            if (!jwt.isNullOrEmpty() && path != "/login") {
                reqBuilder.header("Authorization", "Bearer $jwt")
            }
        }

        if (method.equals("POST", ignoreCase = true)) {
            val fb = FormBody.Builder()
            formBody?.forEach { (k, v) -> fb.add(k, v) }
            reqBuilder.post(fb.build())
        }

        val res = client.newCall(reqBuilder.build()).awaitBytes()
        if (!res.isSuccessful) {
            val serverErr = JMCrypto.extractJsonObject(res.body)?.optString("errorMsg", "")?.trim().orEmpty()
            if (res.code == 401) {
                if (path == "/login") {
                    throw JMBusinessException(401, serverErr.ifEmpty { "账号或密码错误" })
                }
                throw JMAuthRequiredException(serverErr.ifEmpty { "登录状态已过期，请重新登录" })
            }
            if (serverErr.isNotEmpty()) {
                throw JMBusinessException(res.code, serverErr)
            }
            throw JMAPIException("接口返回 HTTP ${res.code}")
        }

        val root = JMCrypto.extractJsonObject(res.body)
            ?: throw JMAPIException("接口返回的不是合法 JSON")
        val code = asInt(root.opt("code"), -1)
        if (code != 200) {
            val msg = asString(root.opt("errorMsg")).trim()
            if (code == 401) {
                throw JMAuthRequiredException(msg.ifEmpty { "请先登录禁漫账号" })
            }
            throw JMBusinessException(code, msg)
        }
        val encoded = root.optString("data", "")
        if (encoded.isEmpty()) {
            val msg = asString(root.opt("errorMsg")).trim()
            if (msg.isNotEmpty()) throw JMBusinessException(code, msg)
            throw JMAPIException("接口未返回有效 data 字段")
        }

        val plainBytes = JMCrypto.decryptResponseData(encoded, ts)
        val plainText = String(plainBytes, Charsets.UTF_8).trim()
        val jsonObj = if (plainText.startsWith("[")) {
            JSONObject().apply { put("content", JSONArray(plainText)) }
        } else {
            JMCrypto.extractJsonObject(plainBytes) ?: JSONObject(plainText)
        }
        return jsonObj to res.setCookies
    }

    private suspend fun requestJson(
        path: String,
        query: Map<String, String> = emptyMap(),
        method: String = "GET",
        formBody: Map<String, String>? = null,
        includeAuth: Boolean = true,
        retryDomains: Boolean = true,
        secret: String = JMCrypto.TOKEN_SECRET
    ): JSONObject = requestJsonWithCookies(
        path = path,
        query = query,
        method = method,
        formBody = formBody,
        includeAuth = includeAuth,
        retryDomains = retryDomains,
        secret = secret
    ).first

    private suspend fun requestJsonWithCookies(
        path: String,
        query: Map<String, String> = emptyMap(),
        method: String = "GET",
        formBody: Map<String, String>? = null,
        includeAuth: Boolean = true,
        retryDomains: Boolean = true,
        secret: String = JMCrypto.TOKEN_SECRET
    ): Pair<JSONObject, List<String>> {
        val domains = orderedAPIDomains().take(if (retryDomains) 6 else 1)
        if (domains.isEmpty()) throw JMAPIException("无可用域名")

        if (!retryDomains || domains.size == 1) {
            val domain = domains[0]
            return try {
                val out = performSingleAPIRequest(domain, path, query, method, formBody, includeAuth, secret)
                lock.withLock {
                    failedAPIDomains.remove(domain)
                    if (domain != preferredAPIDomain) savePreferredAPIDomainLocked(domain)
                }
                out
            } catch (e: CancellationException) {
                throw e
            } catch (e: JMAuthRequiredException) {
                throw e
            } catch (e: JMBusinessException) {
                throw e
            } catch (e: Exception) {
                lock.withLock { failedAPIDomains[domain] = System.currentTimeMillis() + DOMAIN_COOLDOWN_MS }
                throw mapAllDomainsError(e)
            }
        }

        // 错峰竞速：首选域名 450ms 未返回则并发试探下一个，最快成功者胜出并取消其余请求
        return coroutineScope {
            val winner = CompletableDeferred<Pair<String, Pair<JSONObject, List<String>>>>()
            var terminalError: Throwable? = null
            var lastError: Throwable = JMAPIException("无可用域名")
            val errLock = Mutex()
            var remaining = domains.size

            val jobs = domains.mapIndexed { idx, domain ->
                launch(Dispatchers.IO) {
                    if (idx > 0) delay(idx * 450L)
                    if (winner.isCompleted) return@launch
                    try {
                        val res = performSingleAPIRequest(domain, path, query, method, formBody, includeAuth, secret)
                        winner.complete(domain to res)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: JMAuthRequiredException) {
                        errLock.withLock { if (terminalError == null) terminalError = e }
                        winner.completeExceptionally(e)
                    } catch (e: JMBusinessException) {
                        errLock.withLock { if (terminalError == null) terminalError = e }
                        winner.completeExceptionally(e)
                    } catch (e: Throwable) {
                        lock.withLock {
                            if (e.message?.contains("HTTP 404") != true) {
                                failedAPIDomains[domain] = System.currentTimeMillis() + DOMAIN_COOLDOWN_MS
                            }
                        }
                        val allDone = errLock.withLock {
                            lastError = e
                            remaining--
                            remaining <= 0
                        }
                        if (allDone && !winner.isCompleted) {
                            winner.completeExceptionally(terminalError ?: mapAllDomainsError(lastError))
                        }
                    }
                }
            }

            try {
                val (winDomain, result) = winner.await()
                jobs.forEach { it.cancel() }
                lock.withLock {
                    failedAPIDomains.remove(winDomain)
                    if (winDomain != preferredAPIDomain) savePreferredAPIDomainLocked(winDomain)
                }
                result
            } catch (e: Throwable) {
                jobs.forEach { it.cancel() }
                throw e
            }
        }
    }

    private fun extractAVSFromCookies(setCookies: List<String>): String? {
        val regex = Regex("""AVS=([^;,\s]+)""")
        for (raw in setCookies) {
            val m = regex.find(raw)
            val token = m?.groupValues?.getOrNull(1)?.trim()
            if (!token.isNullOrEmpty()) return token
        }
        return null
    }

    // MARK: - Official JM Account Auth & Social Endpoints

    suspend fun login(username: String, password: String): Triple<JMUserProfile, String, String?> {
        val user = username.trim()
        if (user.isEmpty() || password.isEmpty()) {
            throw JMAPIException("请输入账号和密码")
        }
        val (data, cookies) = requestJsonWithCookies(
            path = "/login",
            method = "POST",
            formBody = mapOf("username" to user, "password" to password),
            includeAuth = false,
            retryDomains = true
        )
        val avsFromBody = asString(data.opt("s")).trim()
        val avs = avsFromBody.ifEmpty { extractAVSFromCookies(cookies).orEmpty() }
        if (avs.isEmpty()) {
            val msg = asString(data.opt("message")).trim()
            throw JMAPIException(msg.ifEmpty { "登录失败：服务端未返回有效会话凭证" })
        }
        val jwt = asString(data.opt("jwttoken")).trim().takeIf { it.isNotEmpty() }
        val profile = JMUserProfile(
            uid = asString(data.opt("uid")),
            username = asString(data.opt("username"), user),
            nickname = asString(data.opt("fname")),
            email = asString(data.opt("email")),
            photo = asString(data.opt("photo")),
            level = asInt(data.opt("level"), 1),
            levelName = asString(data.opt("level_name")),
            coin = asInt(data.opt("coin")),
            exp = asString(data.opt("exp")),
            nextLevelExp = asInt(data.opt("nextLevelExp")),
            expPercent = asInt(data.opt("expPercent")),
            albumFavorites = asInt(data.opt("album_favorites")),
            albumFavoritesMax = asInt(data.opt("album_favorites_max")),
            loggedInAt = System.currentTimeMillis() / 1000.0,
            isAVSOnly = false
        )
        setAuth(avs, jwt)
        return Triple(profile, avs, jwt)
    }

    suspend fun loginWithAVS(rawInput: String): Pair<JMUserProfile, String> {
        var cleaned = rawInput.trim()
        Regex("""AVS=([^;,\s]+)""").find(cleaned)?.groupValues?.getOrNull(1)?.let {
            cleaned = it
        }
        cleaned = cleaned.trim(';', '"', '\'', ' ')
        if (cleaned.isEmpty()) throw JMAPIException("请输入有效的 AVS Cookie 值")

        val prevAVS = authAVS
        val prevJWT = authJWT
        setAuth(cleaned, null)
        return try {
            val favPage = favoriteFolder(page = 1, folderId = "0", order = JMFavoriteOrder.FAVORITE_TIME)
            val profile = JMUserProfile(
                uid = "",
                username = "AVS 会话用户",
                nickname = "AVS 会话用户",
                email = "",
                photo = "",
                level = 0,
                levelName = "Cookie 登录",
                coin = 0,
                exp = "",
                nextLevelExp = 0,
                expPercent = 0,
                albumFavorites = favPage.total,
                albumFavoritesMax = 0,
                loggedInAt = System.currentTimeMillis() / 1000.0,
                isAVSOnly = true
            )
            profile to cleaned
        } catch (e: CancellationException) {
            setAuth(prevAVS, prevJWT)
            throw e
        } catch (e: Exception) {
            setAuth(prevAVS, prevJWT)
            throw JMAuthRequiredException("AVS 无效或已过期：${e.message}")
        }
    }

    suspend fun favoriteFolder(
        page: Int = 1,
        folderId: String = "0",
        order: JMFavoriteOrder = JMFavoriteOrder.FAVORITE_TIME
    ): JMFavoritePage {
        if (!hasAuth()) throw JMAuthRequiredException("请先登录禁漫账号")
        val data = requestJson(
            path = "/favorite",
            query = mapOf(
                "page" to page.coerceAtLeast(1).toString(),
                "folder_id" to folderId.ifEmpty { "0" },
                "o" to order.rawValue
            ),
            includeAuth = true
        )
        val items = parseSummaryList(data.opt("list") ?: data.opt("content"))
        val total = asInt(data.opt("total"), items.size)

        val folders = mutableListOf(JMFavoriteFolder("0", "全部收藏"))
        val seen = HashSet<String>().apply { add("0") }
        val rawFolders = data.optJSONArray("folder_list")
        if (rawFolders != null) {
            for (i in 0 until rawFolders.length()) {
                val row = rawFolders.optJSONObject(i) ?: continue
                val fid = asString(row.opt("FID"), asString(row.opt("0")))
                val name = asString(row.opt("name"), asString(row.opt("2")))
                if (fid.isNotEmpty() && seen.add(fid)) {
                    folders.add(JMFavoriteFolder(fid, name.ifEmpty { "收藏夹 $fid" }))
                }
            }
        }
        return JMFavoritePage(items, folders, total, page.coerceAtLeast(1))
    }

    suspend fun toggleCloudFavorite(albumId: String): Pair<Boolean, String> {
        if (!hasAuth()) throw JMAuthRequiredException("请先登录禁漫账号")
        val data = requestJson(
            path = "/favorite",
            method = "POST",
            formBody = mapOf("aid" to albumId),
            includeAuth = true,
            retryDomains = false
        )
        val status = asString(data.opt("status")).lowercase()
        val typeStr = asString(data.opt("type")).lowercase()
        val msg = asString(data.opt("msg")).trim()
        if (status.isNotEmpty() && status != "ok" && status != "success") {
            throw JMBusinessException(400, msg.ifEmpty { "云端收藏操作失败" })
        }
        val added = when (typeStr) {
            "add" -> true
            "remove", "del" -> false
            else -> !(msg.contains("移除") || msg.contains("刪除") || msg.contains("删除") || msg.contains("取消"))
        }
        lock.withLock { albumCache.remove(albumId) }
        return added to msg.ifEmpty { if (added) "已加入云端收藏" else "已移出云端收藏" }
    }

    suspend fun createFavoriteFolder(name: String): String {
        if (!hasAuth()) throw JMAuthRequiredException("请先登录禁漫账号")
        val trimmed = name.trim()
        if (trimmed.isEmpty()) throw JMAPIException("收藏夹名称不能为空")
        val data = requestJson(
            path = "/favorite_folder",
            method = "POST",
            formBody = mapOf("type" to "add", "folder_name" to trimmed),
            includeAuth = true,
            retryDomains = false
        )
        val status = asString(data.opt("status")).lowercase()
        val msg = asString(data.opt("msg")).trim()
        if (status.isNotEmpty() && status != "ok" && status != "success") {
            throw JMBusinessException(400, msg.ifEmpty { "新建收藏夹失败" })
        }
        return msg.ifEmpty { "已创建收藏夹「$trimmed」" }
    }

    suspend fun deleteFavoriteFolder(folderId: String): String {
        if (!hasAuth()) throw JMAuthRequiredException("请先登录禁漫账号")
        val data = requestJson(
            path = "/favorite_folder",
            method = "POST",
            formBody = mapOf("type" to "del", "folder_id" to folderId),
            includeAuth = true,
            retryDomains = false
        )
        val status = asString(data.opt("status")).lowercase()
        val msg = asString(data.opt("msg")).trim()
        if (status.isNotEmpty() && status != "ok" && status != "success") {
            throw JMBusinessException(400, msg.ifEmpty { "删除失败（请先清空该收藏夹）" })
        }
        return msg.ifEmpty { "已删除收藏夹" }
    }

    suspend fun moveFavoriteAlbum(albumId: String, folderId: String): String {
        if (!hasAuth()) throw JMAuthRequiredException("请先登录禁漫账号")
        if (folderId.isEmpty() || folderId == "0") throw JMAPIException("请选择一个自定义收藏夹")
        val data = requestJson(
            path = "/favorite_folder",
            method = "POST",
            formBody = mapOf("type" to "move", "folder_id" to folderId, "aid" to albumId),
            includeAuth = true,
            retryDomains = false
        )
        val status = asString(data.opt("status")).lowercase()
        val msg = asString(data.opt("msg")).trim()
        if (status.isNotEmpty() && status != "ok" && status != "success") {
            throw JMBusinessException(400, msg.ifEmpty { "移动收藏失败" })
        }
        return msg.ifEmpty { "已移入目标收藏夹" }
    }

    suspend fun likeAlbum(id: String): String {
        if (!hasAuth()) throw JMAuthRequiredException("请先登录禁漫账号")
        val data = requestJson(
            path = "/like",
            method = "POST",
            formBody = mapOf("id" to id),
            includeAuth = true,
            retryDomains = false
        )
        val status = asString(data.opt("status")).lowercase()
        val msg = asString(data.opt("msg")).trim()
        if (status.isNotEmpty() && status != "ok" && status != "success") {
            throw JMBusinessException(400, msg.ifEmpty { "点赞失败" })
        }
        lock.withLock { albumCache.remove(id) }
        return msg.ifEmpty { "已点赞爱心" }
    }

    suspend fun dailyCheckin(userId: String): JMDailyCheckinResult {
        if (!hasAuth()) throw JMAuthRequiredException("请先登录禁漫账号")
        if (userId.isEmpty()) {
            throw JMAPIException("AVS 单独登录缺少 UID，请使用账号密码登录以支持每日签到")
        }
        val dailyInfo = requestJson(
            path = "/daily",
            query = mapOf("user_id" to userId),
            includeAuth = true
        )
        val dailyId = asString(dailyInfo.opt("daily_id")).trim()
        if (dailyId.isEmpty()) throw JMAPIException("获取签到任务 ID 失败")
        val res = requestJson(
            path = "/daily_chk",
            method = "POST",
            formBody = mapOf("user_id" to userId, "daily_id" to dailyId),
            includeAuth = true,
            retryDomains = false
        )
        val msg = asString(res.opt("msg")).trim()
        val status = asString(res.opt("status")).lowercase()
        val already = msg.contains("已經簽到") || msg.contains("已经签到") || msg.contains("已簽到") || msg.contains("已签到")
        if (already) {
            return JMDailyCheckinResult(alreadyCheckedIn = true, message = msg.ifEmpty { "今天已经签到过了" })
        }
        val succeeded = msg.contains("Jcoin") || msg.contains("EXP") || msg.contains("成功") || status == "ok" || status == "success"
        if (!succeeded) {
            throw JMBusinessException(400, msg.ifEmpty { "签到失败，请稍后重试" })
        }
        return JMDailyCheckinResult(alreadyCheckedIn = false, message = msg.ifEmpty { "每日签到成功" })
    }

    suspend fun cloudWatchList(page: Int = 1): Pair<List<AlbumSummary>, Int> {
        if (!hasAuth()) throw JMAuthRequiredException("请先登录禁漫账号")
        val data = requestJson(
            path = "/watch_list",
            query = mapOf("page" to page.coerceAtLeast(1).toString()),
            includeAuth = true
        )
        val items = parseSummaryList(data.opt("list") ?: data.opt("content"))
        val total = asInt(data.opt("total"), items.size)
        return items to total
    }

    /** 获取作品评论列表（GET /forum?mode=manhua&aid=<albumId>&page=<page>） */
    suspend fun albumComments(albumId: String, page: Int = 1): JMForumPage {
        val aid = albumId.trim()
        if (aid.isEmpty()) return JMForumPage(emptyList(), 0, page.coerceAtLeast(1))
        val data = requestJson(
            path = "/forum",
            query = mapOf(
                "mode" to "manhua",
                "aid" to aid,
                "page" to page.coerceAtLeast(1).toString()
            ),
            includeAuth = true
        )
        val rawList = data.optJSONArray("list") ?: data.optJSONArray("content")
        val comments = mutableListOf<JMForumComment>()
        if (rawList != null) {
            for (i in 0 until rawList.length()) {
                val row = rawList.optJSONObject(i) ?: continue
                val content = asString(row.opt("content")).trim()
                if (content.isEmpty()) continue
                val cid = asString(row.opt("CID"), asString(row.opt("id")))
                val username = asString(row.opt("username"))
                val nickname = asString(row.opt("nickname"), username).ifEmpty { "禁漫用户" }
                comments.add(
                    JMForumComment(
                        id = cid.ifEmpty { "$aid-$page-${comments.size}" },
                        username = username,
                        nickname = nickname,
                        avatar = asString(row.opt("photo")),
                        content = content,
                        addtime = asString(row.opt("addtime")),
                        likes = asInt(row.opt("likes"))
                    )
                )
            }
        }
        val total = asInt(data.opt("total"), comments.size)
        return JMForumPage(comments, total, page.coerceAtLeast(1))
    }

    private suspend fun requestText(
        path: String,
        query: Map<String, String> = emptyMap(),
        secret: String = JMCrypto.SCRAMBLE_TOKEN_SECRET
    ): String {
        val domains = orderedAPIDomains().take(6)
        var lastError: Exception = JMAPIException("无可用域名")
        for (domain in domains) {
            try {
                val ts = System.currentTimeMillis() / 1000L
                val (token, tokenparam) = JMCrypto.tokenAndParam(ts, appVersion = activeAppVersion, secret = secret)
                val url = buildUrl(domain, path, query)
                val reqBuilder = Request.Builder()
                    .url(url)
                    .header("user-agent", API_USER_AGENT)
                    .header("token", token)
                    .header("tokenparam", tokenparam)
                authAVS?.takeIf { it.isNotEmpty() }?.let { reqBuilder.header("Cookie", "AVS=$it") }
                val res = client.newCall(reqBuilder.build()).awaitBytes()
                if (!res.isSuccessful) throw JMAPIException("HTTP ${res.code}")
                lock.withLock {
                    failedAPIDomains.remove(domain)
                    if (domain != preferredAPIDomain) savePreferredAPIDomainLocked(domain)
                }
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
        val works = asStringArray(data.opt("works"))
        val actors = asStringArray(data.opt("actors"))
        val relatedAlbums = parseSummaryList(data.opt("related_list"))
        val desc = asString(data.opt("description"))
        val pageCount = asInt(data.opt("total_photos"))
        val views = asString(data.opt("total_views"))
        val likes = asString(data.opt("likes"))
        val commentCount = asInt(data.opt("comment_total"))
        val isFavorite = asBool(data.opt("is_favorite"))
        val isLiked = asBool(data.opt("liked"))

        val chapters = mutableListOf<ChapterItem>()
        val seenChapterIds = HashSet<String>()
        val seriesArr = data.optJSONArray("series")
        if (seriesArr != null && seriesArr.length() > 0) {
            for (i in 0 until seriesArr.length()) {
                val row = seriesArr.optJSONObject(i) ?: continue
                val cid = asString(row.opt("id"))
                if (cid.isEmpty() || !seenChapterIds.add(cid)) continue
                val ctitle = asString(row.opt("name")).trim()
                val sortLabel = asString(row.opt("sort")).trim()
                val nextIndex = chapters.size + 1
                val fallbackTitle = if (sortLabel.isEmpty()) "第 $nextIndex 话" else "第 $sortLabel 话"
                chapters.add(ChapterItem(cid, ctitle.ifEmpty { fallbackTitle }, nextIndex))
            }
        }
        if (chapters.isEmpty()) {
            chapters.add(ChapterItem(albumId, title, 1))
        }

        val detail = AlbumDetail(
            id = albumId,
            title = title,
            authors = authors,
            tags = tags,
            description = desc,
            pageCount = pageCount,
            views = views,
            likes = likes,
            chapters = chapters,
            works = works,
            actors = actors,
            relatedAlbums = relatedAlbums,
            commentCount = commentCount,
            isFavorite = isFavorite,
            isLiked = isLiked
        )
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

    suspend fun chapter(photoId: String): PhotoDetail = coroutineScope {
        val pid = photoId.trim()
        lock.withLock {
            photoCache[pid]?.let { return@coroutineScope it }
        }
        val chapterDeferred = async { requestJson(path = "/chapter", query = mapOf("id" to pid)) }
        val scrambleDeferred = async { fetchScrambleId(pid) }
        val data = chapterDeferred.await()
        val images = asStringArray(data.opt("images"))
        if (images.isEmpty()) throw JMAPIException("未获取到章节图片，请重试")
        val title = asString(data.opt("name"))
        val scrambleId = scrambleDeferred.await()
        val domain = currentImageDomains().firstOrNull() ?: DEFAULT_IMAGE_DOMAINS[0]
        val detail = PhotoDetail(pid, title, images, scrambleId, domain)
        lock.withLock {
            if (photoCache.size >= 120) photoCache.clear()
            photoCache[pid] = detail
        }
        detail
    }

    private suspend fun fetchScrambleId(photoId: String): Int {
        lock.withLock {
            scrambleCache[photoId]?.let { return it }
            val known = serverScrambleId
            if (known != null && System.currentTimeMillis() - serverScrambleIdFetchedAtMs < 21_600_000L) {
                if (scrambleCache.size >= 200) scrambleCache.clear()
                scrambleCache[photoId] = known
                return known
            }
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
                lock.withLock {
                    serverScrambleId = parsed
                    serverScrambleIdFetchedAtMs = System.currentTimeMillis()
                    if (scrambleCache.size >= 200) scrambleCache.clear()
                    scrambleCache[photoId] = parsed
                }
                return parsed
            }
        }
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

    private suspend fun fetchImageWithFailover(
        candidates: List<Pair<String, List<String>>>,
        minBytes: Int
    ): Pair<ByteArray, String> {
        if (candidates.isEmpty()) throw JMAPIException("没有可用的图片线路")
        var lastError: Throwable = JMAPIException("图片加载失败")
        val batchSize = 2
        for (start in candidates.indices step batchSize) {
            val slice = candidates.subList(start, minOf(start + batchSize, candidates.size))
            try {
                return raceImages(slice, minBytes)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                lastError = e
            }
        }
        throw (lastError as? Exception) ?: JMAPIException(lastError.message ?: "图片加载失败")
    }

    private suspend fun raceImages(
        candidates: List<Pair<String, List<String>>>,
        minBytes: Int
    ): Pair<ByteArray, String> = coroutineScope {
        val winner = CompletableDeferred<Pair<ByteArray, String>>()
        val errLock = Mutex()
        var lastError: Throwable = JMAPIException("图片加载失败")
        var remaining = candidates.size

        val jobs = candidates.mapIndexed { idx, (domain, urls) ->
            launch(Dispatchers.IO) {
                if (idx > 0) delay(idx * 750L)
                if (winner.isCompleted) return@launch
                var domainErr: Throwable = JMAPIException("图片加载失败")
                var hitNotFound = false
                for ((uIdx, url) in urls.withIndex()) {
                    if (winner.isCompleted) return@launch
                    try {
                        val res = client.newCall(makeImageRequest(url)).awaitBytes()
                        if (res.isSuccessful && res.body.size > minBytes && OfflineExportHelper.isValidImageBytes(res.body)) {
                            winner.complete(res.body to domain)
                            return@launch
                        }
                        if (res.code == 404 && uIdx + 1 < urls.size) {
                            continue
                        }
                        hitNotFound = (res.code == 404)
                        domainErr = JMAPIException(if (res.isSuccessful) "线路返回了无效图片" else "HTTP ${res.code}")
                        break
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        domainErr = e
                        break
                    }
                }
                if (!hitNotFound) {
                    lock.withLock { failedImageDomains[domain] = System.currentTimeMillis() + DOMAIN_COOLDOWN_MS }
                }
                val allDone = errLock.withLock {
                    lastError = domainErr
                    remaining--
                    remaining <= 0
                }
                if (allDone && !winner.isCompleted) {
                    winner.completeExceptionally(lastError)
                }
            }
        }

        try {
            val (data, winDomain) = winner.await()
            jobs.forEach { it.cancel() }
            lock.withLock {
                failedImageDomains.remove(winDomain)
                if (winDomain != preferredImageDomain) savePreferredImageDomainLocked(winDomain)
            }
            data to winDomain
        } catch (e: Throwable) {
            jobs.forEach { it.cancel() }
            throw e
        }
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
        val cached = withContext(Dispatchers.IO) {
            if (cachedFile.exists()) {
                if (OfflineExportHelper.isValidImageFile(cachedFile)) {
                    runCatching { cachedFile.readBytes() }.getOrNull()
                } else {
                    runCatching { cachedFile.delete() }
                    null
                }
            } else null
        }
        if (cached != null) return cached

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
        val candidates = orderedImageDomains().map { domain ->
            domain to listOf(
                "https://$domain/media/albums/${albumId}_3x4.jpg",
                "https://$domain/media/albums/$albumId.jpg"
            )
        }
        val (data, _) = fetchImageWithFailover(candidates, minBytes = 32)
        withContext(Dispatchers.IO) {
            runCatching {
                val tmp = File(coverCacheDir, "$albumId.jpg.tmp")
                tmp.writeBytes(data)
                if (cachedFile.exists()) cachedFile.delete()
                tmp.renameTo(cachedFile)
            }
        }
        return data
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
        } else {
            val cached = withContext(Dispatchers.IO) {
                if (cachedFile.exists()) {
                    if (OfflineExportHelper.isValidImageFile(cachedFile)) {
                        runCatching { cachedFile.readBytes() }.getOrNull()
                    } else {
                        runCatching { cachedFile.delete() }
                        null
                    }
                } else null
            }
            if (cached != null) return cached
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
        val encodedName = imageName.split("/").joinToString("/") { part ->
            URLEncoder.encode(part, "UTF-8").replace("+", "%20")
        }
        val candidates = orderedImageDomains().map { domain ->
            domain to listOf("https://$domain/media/photos/$photoId/$encodedName")
        }
        val (rawBytes, _) = fetchImageWithFailover(candidates, minBytes = 32)
        val decoded = withContext(Dispatchers.Default) {
            ImageDescrambler.descramble(rawBytes, photoId, scrambleId, imageName)
        }
        withContext(Dispatchers.IO) {
            runCatching {
                val tmp = File(cachedFile.parentFile, "${cachedFile.name}.tmp")
                tmp.writeBytes(decoded)
                if (cachedFile.exists()) cachedFile.delete()
                tmp.renameTo(cachedFile)
            }
        }
        return decoded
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
                        val cookies = resp.headers("Set-Cookie")
                        if (cont.isActive) {
                            cont.resume(HttpResult(resp.code, resp.isSuccessful, bytes, cookies))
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
