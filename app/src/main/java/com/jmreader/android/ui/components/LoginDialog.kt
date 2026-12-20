package com.jmreader.android.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jmreader.android.core.LocalStore
import com.jmreader.android.ui.theme.LocalJMColors
import kotlinx.coroutines.launch

@Composable
fun LoginDialog(
    store: LocalStore,
    onDismiss: () -> Unit,
    onSuccess: () -> Unit = onDismiss
) {
    val jm = LocalJMColors.current
    val scope = rememberCoroutineScope()
    var mode by remember { mutableIntStateOf(0) } // 0 = password, 1 = AVS
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var avsText by remember { mutableStateOf("") }
    var isSubmitting by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    val canSubmit = if (mode == 0) {
        username.trim().isNotEmpty() && password.isNotEmpty()
    } else {
        avsText.trim().isNotEmpty()
    }

    AlertDialog(
        onDismissRequest = { if (!isSubmitting) onDismiss() },
        title = {
            Text(
                text = "登录禁漫官方账号",
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "直连禁漫官方接口，无任何中转服务器；会话凭证仅保存在本机应用私有存储。",
                    fontSize = 12.sp,
                    color = jm.textDim
                )

                Surface(
                    shape = CircleShape,
                    color = jm.card,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(modifier = Modifier.padding(3.dp)) {
                        listOf("账号密码", "AVS Cookie").forEachIndexed { idx, label ->
                            val selected = mode == idx
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(CircleShape)
                                    .background(if (selected) jm.accent else Color.Transparent)
                                    .clickable(enabled = !isSubmitting) {
                                        mode = idx
                                        errorMsg = null
                                    }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = label,
                                    fontSize = 12.5.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (selected) jm.accentForeground else jm.textDim
                                )
                            }
                        }
                    }
                }

                if (mode == 0) {
                    OutlinedTextField(
                        value = username,
                        onValueChange = { username = it },
                        label = { Text("禁漫用户名（非邮箱优先填用户名）") },
                        singleLine = true,
                        enabled = !isSubmitting,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("密码") },
                        singleLine = true,
                        enabled = !isSubmitting,
                        visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        trailingIcon = {
                            IconButton(onClick = { showPassword = !showPassword }) {
                                Icon(
                                    imageVector = if (showPassword) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                    contentDescription = if (showPassword) "隐藏密码" else "显示密码"
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    OutlinedTextField(
                        value = avsText,
                        onValueChange = { avsText = it },
                        label = { Text("AVS Cookie（支持粘贴 AVS=xxx 或纯值）") },
                        minLines = 2,
                        maxLines = 4,
                        enabled = !isSubmitting,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                if (!errorMsg.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = Color(0x1AE53935),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = errorMsg!!,
                            fontSize = 12.sp,
                            color = Color(0xFFD32F2F),
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = jm.card,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "登录后解锁：浏览「仅登录可见」作品 · 管理云端收藏夹并同步本地 · 点赞爱心 · 云观看记录 · 每日签到领 J 币",
                        fontSize = 11.5.sp,
                        lineHeight = 16.sp,
                        color = jm.textDim,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !isSubmitting && canSubmit,
                onClick = {
                    isSubmitting = true
                    errorMsg = null
                    scope.launch {
                        runCatching {
                            if (mode == 0) {
                                store.login(username, password)
                            } else {
                                store.loginWithAVS(avsText)
                            }
                        }.onSuccess {
                            isSubmitting = false
                            onSuccess()
                        }.onFailure { err ->
                            isSubmitting = false
                            errorMsg = err.message ?: "登录失败"
                        }
                    }
                }
            ) {
                if (isSubmitting) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(6.dp))
                        Text("登录中…")
                    }
                } else {
                    Text("登录")
                }
            }
        },
        dismissButton = {
            TextButton(enabled = !isSubmitting, onClick = onDismiss) {
                Text("取消")
            }
        }
    )
}
