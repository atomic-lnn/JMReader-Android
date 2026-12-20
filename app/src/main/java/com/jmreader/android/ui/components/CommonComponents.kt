package com.jmreader.android.ui.components

import android.graphics.Bitmap
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jmreader.android.core.AlbumSummary
import com.jmreader.android.core.ImageSizingHelper
import com.jmreader.android.core.LocalStore
import com.jmreader.android.ui.theme.JMColors
import com.jmreader.android.ui.theme.LocalJMColors
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeChild
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

enum class MainTab(val title: String) {
    LIBRARY("书架"),
    DISCOVER("发现"),
    SETTINGS("我的")
}

/**
 * 悬浮液态玻璃容器：
 * - 传入 [hazeState] 时，Android 12+ 启用实时 GPU 背景模糊（RenderEffect），旧系统自动回退为高通透半透明材质；
 * - 叠加上缘镜面高光与菲涅尔渐变描边，保持与 iOS 26 Liquid Glass 一致的通透层次。
 */
@Composable
fun LiquidGlassBox(
    modifier: Modifier = Modifier,
    shape: Shape = CircleShape,
    hazeState: HazeState? = null,
    colors: JMColors = LocalJMColors.current,
    shadowElevation: Dp = 12.dp,
    contentAlignment: Alignment = Alignment.Center,
    content: @Composable BoxScope.() -> Unit
) {
    val shadowColor = if (colors.isDark) Color.Black.copy(alpha = 0.45f) else Color.Black.copy(alpha = 0.14f)
    val baseModifier = modifier
        .shadow(
            elevation = shadowElevation,
            shape = shape,
            ambientColor = shadowColor,
            spotColor = shadowColor
        )
        .clip(shape)
        .then(
            if (hazeState != null) {
                Modifier.hazeChild(state = hazeState, style = colors.hazeStyle())
            } else {
                Modifier.background(colors.glassSurface)
            }
        )
        .background(colors.glassSheenBrush())
        .border(BorderStroke(0.9.dp, colors.glassRimBrush()), shape)

    Box(
        modifier = baseModifier,
        contentAlignment = contentAlignment,
        content = content
    )
}

@Composable
fun LiquidGlassBackButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    hazeState: HazeState? = null,
    colors: JMColors = LocalJMColors.current
) {
    LiquidGlassBox(
        modifier = modifier
            .size(42.dp)
            .clickable(onClick = onClick),
        shape = CircleShape,
        hazeState = hazeState,
        colors = colors,
        shadowElevation = 8.dp
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
            contentDescription = "返回",
            tint = colors.text,
            modifier = Modifier.size(20.dp)
        )
    }
}

/**
 * 带弹簧滑动高亮指示器的液态玻璃分段胶囊条。
 */
@Composable
fun LiquidSegmentedBar(
    labels: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    hazeState: HazeState? = null
) {
    if (labels.isEmpty()) return
    val jm = LocalJMColors.current
    val safeIdx = selectedIndex.coerceIn(0, labels.lastIndex)

    LiquidGlassBox(
        modifier = modifier
            .fillMaxWidth()
            .height(42.dp),
        shape = CircleShape,
        hazeState = hazeState,
        colors = jm,
        shadowElevation = 6.dp
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(4.dp)
        ) {
            val segWidth = maxWidth / labels.size
            val thumbOffset by animateDpAsState(
                targetValue = segWidth * safeIdx,
                animationSpec = spring(
                    dampingRatio = 0.82f,
                    stiffness = Spring.StiffnessMedium
                ),
                label = "segmentThumbOffset"
            )

            Box(
                modifier = Modifier
                    .offset(x = thumbOffset)
                    .width(segWidth)
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(jm.activeThumb)
                    .border(BorderStroke(0.6.dp, jm.activeThumbBorder), CircleShape)
            )

            Row(
                modifier = Modifier.fillMaxSize(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                labels.forEachIndexed { idx, label ->
                    val selected = idx == safeIdx
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .clickable { onSelect(idx) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            fontSize = if (labels.size >= 5) 12.sp else 13.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) jm.text else jm.textDim,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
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
    val coverShape = RoundedCornerShape(13.dp)
    val shadowColor = if (jm.isDark) Color.Black.copy(alpha = 0.42f) else Color.Black.copy(alpha = 0.12f)
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(13.dp))
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.74f)
                .shadow(
                    elevation = 6.dp,
                    shape = coverShape,
                    ambientColor = shadowColor,
                    spotColor = shadowColor
                )
                .clip(coverShape)
                .border(BorderStroke(0.6.dp, jm.stroke), coverShape)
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
                        .background(Color.Black.copy(alpha = 0.52f)),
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
    hazeState: HazeState? = null,
    modifier: Modifier = Modifier
) {
    val jm = LocalJMColors.current
    val items = remember {
        listOf(
            Triple(MainTab.LIBRARY, Icons.Rounded.Book, "书架"),
            Triple(MainTab.DISCOVER, Icons.Rounded.Explore, "发现"),
            Triple(MainTab.SETTINGS, Icons.Rounded.Person, "我的")
        )
    }
    val activeIdx = items.indexOfFirst { it.first == currentTab }.coerceAtLeast(0)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 18.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        LiquidGlassBox(
            modifier = Modifier
                .weight(1f)
                .height(58.dp),
            shape = CircleShape,
            hazeState = hazeState,
            colors = jm,
            shadowElevation = 14.dp
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(5.dp)
            ) {
                val tabWidth = maxWidth / items.size
                val thumbOffset by animateDpAsState(
                    targetValue = tabWidth * activeIdx,
                    animationSpec = spring(
                        dampingRatio = 0.80f,
                        stiffness = Spring.StiffnessMedium
                    ),
                    label = "dockThumbOffset"
                )

                Box(
                    modifier = Modifier
                        .offset(x = thumbOffset)
                        .width(tabWidth)
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .background(jm.activeThumb)
                        .border(BorderStroke(0.6.dp, jm.activeThumbBorder), CircleShape)
                )

                Row(
                    modifier = Modifier.fillMaxSize(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    items.forEach { (tab, icon, label) ->
                        val selected = tab == currentTab
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clip(CircleShape)
                                .clickable { onSelectTab(tab) },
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
        }

        LiquidGlassBox(
            modifier = Modifier
                .size(58.dp)
                .clickable(onClick = onOpenSearch),
            shape = CircleShape,
            hazeState = hazeState,
            colors = jm,
            shadowElevation = 14.dp
        ) {
            Icon(
                imageVector = Icons.Rounded.Search,
                contentDescription = "搜索",
                tint = jm.text,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

@Composable
fun ClipboardCodeBanner(
    code: String,
    onOpen: () -> Unit,
    onDismiss: () -> Unit,
    hazeState: HazeState? = null,
    modifier: Modifier = Modifier
) {
    val jm = LocalJMColors.current
    var dragAccum by remember(code) { mutableFloatStateOf(0f) }

    LiquidGlassBox(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .pointerInput(code) {
                detectVerticalDragGestures(
                    onDragStart = { dragAccum = 0f },
                    onVerticalDrag = { _, dragAmount -> dragAccum += dragAmount },
                    onDragEnd = {
                        if (dragAccum < -28f) onDismiss()
                        dragAccum = 0f
                    }
                )
            },
        shape = CircleShape,
        hazeState = hazeState,
        colors = jm,
        shadowElevation = 12.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 4.dp, top = 5.dp, bottom = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Rounded.Tag,
                contentDescription = null,
                tint = jm.text,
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
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(onClick = onOpen)
            ) {
                Text(
                    text = "直达",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = jm.accentForeground,
                    modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp)
                )
            }
            Spacer(Modifier.width(2.dp))
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onDismiss),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "关闭",
                    tint = jm.textDim,
                    modifier = Modifier.size(17.dp)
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
        LiquidGlassBox(
            shape = RoundedCornerShape(28.dp),
            colors = jm,
            modifier = Modifier.padding(28.dp)
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(horizontal = 28.dp, vertical = 28.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = null,
                    tint = jm.text,
                    modifier = Modifier.size(46.dp)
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
