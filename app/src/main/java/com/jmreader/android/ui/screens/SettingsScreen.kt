package com.jmreader.android.ui.screens

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jmreader.android.BuildConfig
import com.jmreader.android.core.DomainProbeResult
import com.jmreader.android.core.LocalStore
import com.jmreader.android.core.ThemePreference
import com.jmreader.android.ui.ScrollPositionHolder
import com.jmreader.android.ui.components.LoginDialog
import com.jmreader.android.ui.rememberRestorableLazyListState
import com.jmreader.android.ui.theme.LocalJMColors
import com.jmreader.android.ui.theme.formatBytes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

@Composable
fun SettingsScreen(
    store: LocalStore,
    scrollHolder: ScrollPositionHolder = remember { ScrollPositionHolder() }
) {
    val jm = LocalJMColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val listState = rememberRestorableLazyListState(scrollHolder)

    val settings by store.settings.collectAsState()
    val userProfile by store.userProfile.collectAsState()
    val cacheSize by store.cacheSizeBytes.collectAsState()
    val cacheCount by store.cacheFileCount.collectAsState()
    val lastRefreshMs by store.lastDomainRefreshMs.collectAsState()

    var alertMsg by remember { mutableStateOf<String?>(null) }
    var updateReleaseUrl by remember { mutableStateOf<String?>(null) }
    var showLoginDialog by remember { mutableStateOf(false) }
    var showProbeDialog by remember { mutableStateOf(false) }
    var showDomainEditor by remember { mutableStateOf(false) }
    var isCheckingUpdate by remember { mutableStateOf(false) }
    var isCheckingIn by remember { mutableStateOf(false) }
    var isSyncingSetting by remember { mutableStateOf(false) }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                val json = store.exportBackupJson()
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(json.toByteArray(Charsets.UTF_8))
                    }
                }
            }.onSuccess {
                Toast.makeText(context, "备份文件已导出（兼容 iOS / 桌面版）", Toast.LENGTH_SHORT).show()
            }.onFailure {
                alertMsg = "导出失败：${it.message}"
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                val text = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.readText()
                        ?: throw IllegalStateException("无法读取文件")
                }
                store.importBackupJson(text)
            }.onSuccess { res ->
                val authorPart = if (res.favoriteAuthors > 0) "、收藏作者 ${res.favoriteAuthors} 位" else ""
                alertMsg = "导入完成：收藏 ${res.favorites} 项$authorPart、阅读历史 ${res.history} 项、搜索记录 ${res.searches} 项。"
            }.onFailure {
                alertMsg = "导入失败：${it.message}"
            }
        }
    }

    LaunchedEffect(Unit) {
        store.refreshCacheStats()
    }

    if (alertMsg != null) {
        val releaseUrl = updateReleaseUrl
        AlertDialog(
            onDismissRequest = {
                alertMsg = null
                updateReleaseUrl = null
            },
            title = { Text("提示") },
            text = { Text(alertMsg ?: "") },
            confirmButton = {
                if (releaseUrl != null) {
                    TextButton(onClick = {
                        alertMsg = null
                        updateReleaseUrl = null
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(releaseUrl)))
                        }
                    }) { Text("前往下载") }
                } else {
                    TextButton(onClick = { alertMsg = null }) { Text("好") }
                }
            },
            dismissButton = if (releaseUrl != null) {
                {
                    TextButton(onClick = {
                        alertMsg = null
                        updateReleaseUrl = null
                    }) { Text("稍后") }
                }
            } else null
        )
    }

    if (showLoginDialog) {
        LoginDialog(
            store = store,
            onDismiss = { showLoginDialog = false },
            onSuccess = {
                showLoginDialog = false
                Toast.makeText(context, "登录成功", Toast.LENGTH_SHORT).show()
            }
        )
    }

    if (showProbeDialog) {
        DomainProbeDialog(store = store, onDismiss = { showProbeDialog = false })
    }

    if (showDomainEditor) {
        var apiInput by remember { mutableStateOf(settings.apiDomains) }
        var imgInput by remember { mutableStateOf(settings.imageDomains) }
        AlertDialog(
            onDismissRequest = { showDomainEditor = false },
            title = { Text("自定义域名（逗号分隔）") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = apiInput,
                        onValueChange = { apiInput = it },
                        label = { Text("API 域名（留空用内置+云端）") },
                        maxLines = 3
                    )
                    OutlinedTextField(
                        value = imgInput,
                        onValueChange = { imgInput = it },
                        label = { Text("图床 CDN 域名") },
                        maxLines = 3
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    store.updateSettings { it.copy(apiDomains = apiInput.trim(), imageDomains = imgInput.trim()) }
                    showDomainEditor = false
                }) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { showDomainEditor = false }) { Text("取消") }
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(jm.background)
            .statusBarsPadding()
    ) {
        Text(
            text = "我的",
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold,
            color = jm.text,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
        )

        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 104.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Official JM Account Card
            item {
                SettingsGroupCard(title = "禁漫官方账号") {
                    val profile = userProfile
                    if (profile == null) {
                        SettingsRowButton(
                            title = "登录禁漫账号",
                            subtitle = "解锁仅登录可见作品、云端收藏夹、云观看记录与每日签到",
                            onClick = { showLoginDialog = true }
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = profile.displayName,
                                        fontSize = 15.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = jm.text
                                    )
                                    val meta = buildString {
                                        if (profile.level > 0) append("Lv.${profile.level} ")
                                        if (profile.levelName.isNotBlank()) append(profile.levelName)
                                        if (!profile.isAVSOnly) {
                                            if (isNotEmpty()) append(" · ")
                                            append("J币 ${profile.coin}")
                                        }
                                        if (profile.albumFavoritesMax > 0) {
                                            append(" · 收藏 ${profile.albumFavorites}/${profile.albumFavoritesMax}")
                                        } else if (profile.albumFavorites > 0) {
                                            append(" · 云收藏 ${profile.albumFavorites}")
                                        }
                                    }
                                    if (meta.isNotEmpty()) {
                                        Text(meta, fontSize = 12.sp, color = jm.textDim)
                                    }
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (!profile.isAVSOnly && profile.uid.isNotBlank()) {
                                    Surface(
                                        shape = CircleShape,
                                        color = jm.accent,
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .clickable(enabled = !isCheckingIn) {
                                                isCheckingIn = true
                                                scope.launch {
                                                    runCatching { store.dailyCheckin() }
                                                        .onSuccess { res ->
                                                            isCheckingIn = false
                                                            alertMsg = res.message
                                                        }
                                                        .onFailure { err ->
                                                            isCheckingIn = false
                                                            alertMsg = "签到失败：${err.message}"
                                                        }
                                                }
                                            }
                                    ) {
                                        Text(
                                            text = if (isCheckingIn) "签到中…" else "每日签到",
                                            fontSize = 12.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = jm.accentForeground,
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                                        )
                                    }
                                }
                                Surface(
                                    shape = CircleShape,
                                    color = jm.card,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable {
                                            scope.launch {
                                                store.logout()
                                                Toast.makeText(context, "已退出禁漫账号", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                ) {
                                    Text(
                                        text = "退出登录",
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = jm.text,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Appearance
            item {
                SettingsGroupCard(title = "外观主题") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ThemePreference.entries.forEach { pref ->
                            val selected = settings.theme == pref
                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { store.updateSettings { it.copy(theme = pref) } },
                                shape = RoundedCornerShape(10.dp),
                                color = if (selected) jm.accent else jm.card
                            ) {
                                Box(
                                    modifier = Modifier.padding(vertical = 10.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = pref.title,
                                        fontSize = 13.sp,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (selected) jm.accentForeground else jm.text
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Network & Domains
            item {
                SettingsGroupCard(title = "网络与线路") {
                    SettingsRowButton(
                        title = "并行测速与选线",
                        subtitle = "测试全部 API 与图床节点延迟并优选最快线路",
                        onClick = { showProbeDialog = true }
                    )
                    HorizontalDivider(color = jm.stroke)
                    SettingsRowButton(
                        title = "立即更新云端动态域名",
                        subtitle = lastRefreshMs?.let {
                            "上次更新：${SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(it))}"
                        } ?: "从上游域名配置中心拉取最新可用节点",
                        onClick = {
                            scope.launch {
                                val domains = store.refreshDynamicDomainsIfNeeded(force = true)
                                alertMsg = if (!domains.isNullOrEmpty()) {
                                    "已获取 ${domains.size} 个动态 API 域名：\n${domains.joinToString("\n")}"
                                } else {
                                    "动态域名刷新失败，请检查网络连接或开启代理后重试。"
                                }
                            }
                        }
                    )
                    HorizontalDivider(color = jm.stroke)
                    SettingsRowButton(
                        title = if (isSyncingSetting) "正在同步官方配置…" else "同步官方协议配置 (/setting)",
                        subtitle = "当前协议版本 v${store.api.activeAppVersion} · 自动获取官方图床与切片参数",
                        onClick = {
                            if (!isSyncingSetting) {
                                isSyncingSetting = true
                                scope.launch {
                                    val res = store.syncServerSettingIfNeeded(force = true)
                                    isSyncingSetting = false
                                    alertMsg = if (res != null) {
                                        "同步成功：\n协议版本：${res.appVersion}\n官方图床：${res.imageHosts.ifEmpty { listOf("使用内置") }.joinToString(", ")}" +
                                            (res.scrambleId?.let { "\nScramble ID：$it" } ?: "")
                                    } else {
                                        "同步 /setting 失败，请检查网络连接或先测速选线。"
                                    }
                                }
                            }
                        }
                    )
                    HorizontalDivider(color = jm.stroke)
                    SettingsSwitchRow(
                        title = "每日自动热更新域名",
                        checked = settings.autoRefreshDomains,
                        onCheckedChange = { c -> store.updateSettings { it.copy(autoRefreshDomains = c) } }
                    )
                    HorizontalDivider(color = jm.stroke)
                    SettingsRowButton(
                        title = "自定义域名列表",
                        subtitle = "手动覆盖 API / 图床域名",
                        onClick = { showDomainEditor = true }
                    )
                }
            }

            // Reader & Storage
            item {
                SettingsGroupCard(title = "阅读与缓存") {
                    SettingsSwitchRow(
                        title = "单/双页切片自动拼合",
                        checked = settings.autoStitchSlices,
                        onCheckedChange = { c -> store.updateSettings { it.copy(autoStitchSlices = c) } }
                    )
                    HorizontalDivider(color = jm.stroke)
                    SettingsSwitchRow(
                        title = "阅读时保持屏幕常亮",
                        checked = settings.keepScreenAwake,
                        onCheckedChange = { c -> store.updateSettings { it.copy(keepScreenAwake = c) } }
                    )
                    HorizontalDivider(color = jm.stroke)
                    SettingsSwitchRow(
                        title = "记录阅读历史",
                        checked = settings.recordHistory,
                        onCheckedChange = { c -> store.updateSettings { it.copy(recordHistory = c) } }
                    )
                    HorizontalDivider(color = jm.stroke)
                    Column(modifier = Modifier.padding(vertical = 8.dp)) {
                        Text("磁盘缓存上限（当前 ${formatBytes(cacheSize)} / $cacheCount 文件）", fontSize = 13.5.sp, color = jm.text)
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(256, 512, 1024, 2048, 4096).forEach { mb ->
                                FilterChipPill(
                                    label = if (mb >= 1024) "${mb / 1024} GB" else "$mb MB",
                                    selected = settings.cacheLimitMB == mb
                                ) {
                                    store.updateSettings { it.copy(cacheLimitMB = mb) }
                                    scope.launch { store.trimCacheIfNeeded() }
                                }
                            }
                        }
                    }
                    HorizontalDivider(color = jm.stroke)
                    SettingsRowButton(
                        title = "清空图片缓存",
                        subtitle = "仅清除在线浏览缓存，不影响已离线下载的作品",
                        onClick = {
                            scope.launch {
                                store.clearCache()
                                Toast.makeText(context, "图片缓存已清空", Toast.LENGTH_SHORT).show()
                            }
                        }
                    )
                }
            }

            // Privacy & Cross-device Sync
            item {
                SettingsGroupCard(title = "隐私与跨端同步") {
                    SettingsSwitchRow(
                        title = "生物识别隐私应用锁",
                        checked = settings.enableAppLock,
                        onCheckedChange = { c -> store.updateSettings { it.copy(enableAppLock = c) } }
                    )
                    HorizontalDivider(color = jm.stroke)
                    SettingsSwitchRow(
                        title = "剪切板车号静默识别",
                        checked = settings.clipboardCodeDetect,
                        onCheckedChange = { c -> store.updateSettings { it.copy(clipboardCodeDetect = c) } }
                    )
                    HorizontalDivider(color = jm.stroke)
                    SettingsRowButton(
                        title = "导出跨端备份（JSON）",
                        subtitle = "与 JMReader-iOS 及 Windows 桌面版通用",
                        onClick = {
                            val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.getDefault()).format(Date())
                            exportLauncher.launch("JMReader_Backup_$stamp.json")
                        }
                    )
                    HorizontalDivider(color = jm.stroke)
                    SettingsRowButton(
                        title = "导入备份恢复数据",
                        subtitle = "合并收藏、阅读进度、书签与搜索历史",
                        onClick = { importLauncher.launch(arrayOf("application/json", "*/*")) }
                    )
                }
            }

            // About & Update
            item {
                SettingsGroupCard(title = "关于 JMReader-Android") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("当前版本", fontSize = 14.sp, color = jm.text, modifier = Modifier.weight(1f))
                        Text("v${BuildConfig.VERSION_NAME}", fontSize = 13.5.sp, color = jm.textDim)
                    }
                    HorizontalDivider(color = jm.stroke)
                    SettingsRowButton(
                        title = if (isCheckingUpdate) "正在检查 GitHub Releases…" else "检查版本更新",
                        subtitle = "仓库：atomic-lnn/JMReader-Android",
                        onClick = {
                            if (isCheckingUpdate) return@SettingsRowButton
                            isCheckingUpdate = true
                            updateReleaseUrl = null
                            scope.launch {
                                val (resultMsg, releaseLink) = withContext(Dispatchers.IO) {
                                    checkGitHubAndroidUpdate(BuildConfig.VERSION_NAME)
                                }
                                isCheckingUpdate = false
                                updateReleaseUrl = releaseLink
                                alertMsg = resultMsg
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun DomainProbeDialog(
    store: LocalStore,
    onDismiss: () -> Unit
) {
    val jm = LocalJMColors.current
    val scope = rememberCoroutineScope()
    var probing by remember { mutableStateOf(true) }
    var apiResults by remember { mutableStateOf<List<DomainProbeResult>>(emptyList()) }
    var imgResults by remember { mutableStateOf<List<DomainProbeResult>>(emptyList()) }
    var selectedApi by remember { mutableStateOf("") }
    var selectedImg by remember { mutableStateOf("") }

    fun runProbe() {
        probing = true
        scope.launch {
            val apiDef = async { store.api.probeAPIDomains() }
            val imgDef = async { store.api.probeImageDomains() }
            apiResults = apiDef.await()
            imgResults = imgDef.await()
            selectedApi = store.api.currentPreferredAPIDomain() ?: ""
            selectedImg = store.api.currentPreferredImageDomain() ?: ""
            probing = false
        }
    }

    LaunchedEffect(Unit) { runProbe() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Speed, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("节点延迟测速")
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(340.dp)
            ) {
                if (probing) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(modifier = Modifier.size(26.dp))
                            Spacer(Modifier.height(10.dp))
                            Text("正在并行测试 API 与图床节点…", fontSize = 13.sp, color = jm.textDim)
                        }
                    }
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        item { Text("API 节点（点击切换）", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = jm.textDim) }
                        items(apiResults.size) { idx ->
                            val r = apiResults[idx]
                            ProbeResultRow(r, r.domain == selectedApi) {
                                selectedApi = r.domain
                                scope.launch { store.api.selectAPIDomain(r.domain) }
                            }
                        }
                        item {
                            Spacer(Modifier.height(8.dp))
                            Text("图床节点（点击切换）", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = jm.textDim)
                        }
                        items(imgResults.size) { idx ->
                            val r = imgResults[idx]
                            ProbeResultRow(r, r.domain == selectedImg) {
                                selectedImg = r.domain
                                scope.launch { store.api.selectImageDomain(r.domain) }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { runProbe() }) { Text("重新测速") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("完成") }
        }
    )
}

@Composable
private fun ProbeResultRow(
    result: DomainProbeResult,
    selected: Boolean,
    onClick: () -> Unit
) {
    val jm = LocalJMColors.current
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (selected) jm.accent.copy(alpha = 0.14f) else jm.card,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = result.domain,
                fontSize = 12.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = jm.text,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = if (result.reachable && result.latencyMs != null) "${result.latencyMs}ms" else "超时",
                fontSize = 12.sp,
                color = when {
                    !result.reachable -> Color(0xFFE53935)
                    (result.latencyMs ?: 9999) < 800 -> Color(0xFF2E7D32)
                    else -> Color(0xFFEF6C00)
                }
            )
        }
    }
}

@Composable
private fun SettingsGroupCard(
    title: String,
    content: @Composable () -> Unit
) {
    val jm = LocalJMColors.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = jm.textDim,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = jm.surface,
            border = BorderStroke(0.6.dp, jm.stroke),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                content()
            }
        }
    }
}

@Composable
private fun SettingsRowButton(
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    val jm = LocalJMColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp)
    ) {
        Text(title, fontSize = 14.5.sp, color = jm.text, fontWeight = FontWeight.Medium)
        if (subtitle.isNotBlank()) {
            Spacer(Modifier.height(2.dp))
            Text(subtitle, fontSize = 12.sp, color = jm.textDim)
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val jm = LocalJMColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, fontSize = 14.5.sp, color = jm.text, modifier = Modifier.weight(1f))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = jm.toggleTrackChecked,
                checkedBorderColor = Color.Transparent,
                uncheckedThumbColor = Color.White.copy(alpha = if (jm.isDark) 0.92f else 0.98f),
                uncheckedTrackColor = jm.toggleTrackUnchecked,
                uncheckedBorderColor = Color.Transparent
            )
        )
    }
}

private fun checkGitHubAndroidUpdate(currentVersion: String): Pair<String, String?> {
    val repoWeb = "https://github.com/atomic-lnn/JMReader-Android"
    val latestWeb = "$repoWeb/releases/latest"
    val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    // 1. 优先用 HEAD 重定向解析最新 Release tag，避免 api.github.com 60次/小时限流
    val redirectResult = runCatching {
        val headReq = Request.Builder()
            .url(latestWeb)
            .head()
            .header("User-Agent", "JMReader-Android")
            .build()
        client.newCall(headReq).execute().use { resp ->
            val finalUrl = resp.request.url.toString()
            val segments = resp.request.url.pathSegments
            val tagIdx = segments.indexOf("tag")
            if (resp.code in 200..399 && tagIdx >= 0 && tagIdx + 1 < segments.size) {
                val tag = segments[tagIdx + 1].trim()
                if (tag.isNotEmpty()) tag to finalUrl else null
            } else {
                null
            }
        }
    }.getOrNull()

    if (redirectResult != null) {
        val (tag, url) = redirectResult
        return formatUpdateMessage(tag, currentVersion, url)
    }

    // 2. 回退到 GitHub REST API
    return runCatching {
        val apiReq = Request.Builder()
            .url("https://api.github.com/repos/atomic-lnn/JMReader-Android/releases/latest")
            .header("User-Agent", "JMReader-Android")
            .header("Accept", "application/vnd.github+json")
            .build()
        client.newCall(apiReq).execute().use { resp ->
            when (resp.code) {
                404 -> "当前版本 v$currentVersion（仓库暂无已发布的正式 Release，或网络节点拦截了 GitHub API）。" to null
                403 -> "当前出口 IP 触发了 GitHub API 频率限制（HTTP 403），可直接打开 Releases 页面查看。" to latestWeb
                in 200..299 -> {
                    val json = JSONObject(resp.body?.string() ?: "{}")
                    val tag = json.optString("tag_name", "").trim()
                    val htmlUrl = json.optString("html_url", "").ifBlank { latestWeb }
                    if (tag.isEmpty()) {
                        "检查更新失败：未解析到版本号。" to null
                    } else {
                        formatUpdateMessage(tag, currentVersion, htmlUrl)
                    }
                }
                else -> "检查更新失败（HTTP ${resp.code}）。" to null
            }
        }
    }.getOrElse { "检查更新失败：${it.message}" to null }
}

private fun formatUpdateMessage(tag: String, currentVersion: String, releaseUrl: String): Pair<String, String?> {
    val clean = tag.trim().trimStart('v', 'V')
    return if (isVersionNewer(clean, currentVersion)) {
        "发现新版本 $tag（当前 v$currentVersion），可前往 GitHub Releases 下载最新 .apk。" to releaseUrl
    } else {
        "当前已是最新版本 v$currentVersion（最新 Release：$tag）。" to null
    }
}

private fun isVersionNewer(lhs: String, rhs: String): Boolean {
    val a = lhs.split(".").map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
    val b = rhs.split(".").map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
    val count = maxOf(a.size, b.size)
    for (i in 0 until count) {
        val av = a.getOrElse(i) { 0 }
        val bv = b.getOrElse(i) { 0 }
        if (av != bv) return av > bv
    }
    return false
}
