package com.jmreader.android.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Book
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jmreader.android.core.AlbumSummary
import com.jmreader.android.core.ImageSizingHelper
import com.jmreader.android.core.LocalStore
import com.jmreader.android.ui.theme.LocalJMColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

enum class MainTab(val title: String) {
    LIBRARY("书架"),
    DISCOVER("发现"),
    SETTINGS("我的")
}

@Composable
fun CoverImageView(
    albumId: String,
    store: LocalStore,
    localFile: File? = null,
    modifier: Modifier = Modifier
) {
    val jm = LocalJMColors.current
    var bitmap by remember(albumId, localFile?.absolutePath) {
        mutableStateOf<ImageBitmap?>(store.api.getMemoryCover(albumId)?.asImageBitmap())
    }
    var failed by remember(albumId, localFile?.absolutePath) { mutableStateOf(false) }

    LaunchedEffect(albumId, localFile?.absolutePath) {
        if (bitmap != null) return@LaunchedEffect
        failed = false
        if (localFile != null && localFile.exists()) {
            val localBmp: Bitmap? = withContext(Dispatchers.Default) {
                runCatching {
                    val bytes = localFile.readBytes()
                    ImageSizingHelper.decode(bytes, 640)
                }.getOrNull()
            }
            if (localBmp != null) {
                store.api.putMemoryCover(albumId, localBmp)
                bitmap = localBmp.asImageBitmap()
                return@LaunchedEffect
            }
        }
        val remoteBmp = runCatching { store.api.loadCoverBitmap(albumId) }.getOrNull()
        if (remoteBmp != null) {
            bitmap = remoteBmp.asImageBitmap()
        } else {
            failed = true
        }
    }

    Box(
        modifier = modifier.background(jm.card),
        contentAlignment = Alignment.Center
    ) {
        val img = bitmap
        if (img != null) {
            Image(
                bitmap = img,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else if (failed) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    imageVector = Icons.Rounded.Book,
                    contentDescription = null,
                    tint = jm.textDim,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "JM$albumId",
                    fontSize = 10.sp,
                    color = jm.textDim
                )
            }
        } else {
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                strokeWidth = 2.dp,
                color = jm.textDim
            )
        }
    }
}

@Composable
fun AlbumGridCard(
    album: AlbumSummary,
    isFavorite: Boolean,
    store: LocalStore,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val jm = LocalJMColors.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.74f)
                .clip(RoundedCornerShape(10.dp))
        ) {
            CoverImageView(
                albumId = album.id,
                store = store,
                modifier = Modifier.fillMaxSize()
            )
            if (isFavorite) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.55f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Star,
                        contentDescription = null,
                        tint = jm.starAccent,
                        modifier = Modifier.size(13.dp)
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = album.title,
            color = jm.text,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium,
            lineHeight = 16.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        if (album.author.isNotBlank()) {
            Spacer(Modifier.height(2.dp))
            Text(
                text = album.author,
                color = jm.textDim,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun FloatingBottomDock(
    currentTab: MainTab,
    onSelectTab: (MainTab) -> Unit,
    onOpenSearch: () -> Unit,
    modifier: Modifier = Modifier
) {
    val jm = LocalJMColors.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            modifier = Modifier.weight(1f),
            shape = CircleShape,
            color = jm.glassSurface,
            border = BorderStroke(0.8.dp, jm.glassBorder),
            shadowElevation = 10.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val items = listOf(
                    Triple(MainTab.LIBRARY, Icons.Rounded.Book, "书架"),
                    Triple(MainTab.DISCOVER, Icons.Rounded.Explore, "发现"),
                    Triple(MainTab.SETTINGS, Icons.Rounded.Person, "我的")
                )
                items.forEach { (tab, icon, label) ->
                    val selected = tab == currentTab
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(CircleShape)
                            .background(if (selected) jm.accent.copy(alpha = 0.12f) else Color.Transparent)
                            .clickable { onSelectTab(tab) }
                            .padding(vertical = 6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                imageVector = icon,
                                contentDescription = label,
                                tint = if (selected) jm.text else jm.textDim,
                                modifier = Modifier.size(19.dp)
                            )
                            Spacer(Modifier.height(1.dp))
                            Text(
                                text = label,
                                fontSize = 10.5.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (selected) jm.text else jm.textDim
                            )
                        }
                    }
                }
            }
        }

        Surface(
            modifier = Modifier
                .size(54.dp)
                .clip(CircleShape)
                .clickable(onClick = onOpenSearch),
            shape = CircleShape,
            color = jm.glassSurface,
            border = BorderStroke(0.8.dp, jm.glassBorder),
            shadowElevation = 10.dp
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = "搜索",
                    tint = jm.text,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

@Composable
fun ClipboardCodeBanner(
    code: String,
    onOpen: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val jm = LocalJMColors.current
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        shape = CircleShape,
        color = jm.glassSurface,
        border = BorderStroke(0.8.dp, jm.glassBorder),
        shadowElevation = 8.dp
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Rounded.Tag,
                contentDescription = null,
                tint = jm.starAccent,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "检测到车号 JM$code",
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = jm.text,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Surface(
                shape = CircleShape,
                color = jm.accent,
                modifier = Modifier.clickable(onClick = onOpen)
            ) {
                Text(
                    text = "直达",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = jm.accentForeground,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.size(30.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "关闭",
                    tint = jm.textDim,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
fun AppLockOverlay(
    onUnlockClick: () -> Unit
) {
    val jm = LocalJMColors.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(jm.background),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(32.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Lock,
                contentDescription = null,
                tint = jm.text,
                modifier = Modifier.size(48.dp)
            )
            Spacer(Modifier.height(14.dp))
            Text(
                text = "已开启隐私保护锁",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = jm.text
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "验证指纹、面容或锁屏密码后继续阅读",
                fontSize = 13.sp,
                color = jm.textDim
            )
            Spacer(Modifier.height(22.dp))
            Button(
                onClick = onUnlockClick,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = jm.accent,
                    contentColor = jm.accentForeground
                )
            ) {
                Text("解锁", modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp))
            }
        }
    }
}

@Composable
fun DirectCodeDialog(
    onDismiss: () -> Unit,
    onOpenAlbum: (String) -> Unit
) {
    var text by remember { mutableStateOf("") }
    val digits = text.filter { it.isDigit() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("车号直达") },
        text = {
            Column {
                Text("输入作品 JM 车号即可直接打开详情页：", fontSize = 13.sp)
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    placeholder = { Text("例如 422866 或 JM422866") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    keyboardActions = KeyboardActions(onDone = {
                        if (digits.isNotEmpty()) {
                            onOpenAlbum(digits)
                            onDismiss()
                        }
                    }),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = digits.isNotEmpty(),
                onClick = {
                    onOpenAlbum(digits)
                    onDismiss()
                }
            ) {
                Text("打开")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        }
    )
}
