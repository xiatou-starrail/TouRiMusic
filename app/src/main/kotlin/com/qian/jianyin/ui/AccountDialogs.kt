package com.qian.jianyin

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import android.widget.Toast
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import com.qian.jianyin.netease.api.NeteaseApiService
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.collections.immutable.persistentListOf
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiCodeField
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiDialogTextField
import ui.feice.mochi.basic.MochiTextField
import ui.feice.mochi.basic.Text as MochiText
import ui.feice.mochi.theme.MochiTheme
import ui.feice.mochi.theme.animateMochiColorScheme

/**
 * 手动 Cookie 登录。
 *
 * 网易云网页登录在部分设备 / 网络环境下拿不到 Cookie（WebView 被风控、扫码页不渲染），
 * 这里兜底让用户从浏览器复制请求头里的 Cookie 粘贴进来。登录前会先请求账号接口验证。
 */
@Composable
fun NeteaseCookieLoginDialog(
    show: Boolean,
    onDismiss: () -> Unit,
    onLogin: suspend (String) -> Boolean
) {
    if (!show) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var cookieText by remember(show) { mutableStateOf("") }
    var busy by remember(show) { mutableStateOf(false) }
    var error by remember(show) { mutableStateOf<String?>(null) }

    fun submit() {
        if (busy || cookieText.isBlank()) return
        busy = true
        error = null
        scope.launch {
            val ok = runCatching { onLogin(cookieText) }.getOrElse { e ->
                error = e.message ?: "登录失败"
                false
            }
            busy = false
            if (ok) {
                Toast.makeText(context, "网易云登录成功", Toast.LENGTH_SHORT).show()
                onDismiss()
            } else if (error == null) {
                error = "Cookie 无效或已失效，请确认包含 MUSIC_U 后重试"
            }
        }
    }

    AppMochiTheme(colors = animateMochiColorScheme(rememberMochiScheme())) {
        MochiDialog(
            visible = true,
            onDismissRequest = { if (!busy) onDismiss() },
            title = "Cookie 登录",
            message = "在浏览器登录 music.163.com，打开开发者工具，复制请求头里的 Cookie，粘贴到下方。至少需要包含 MUSIC_U。",
            actions = persistentListOf(
                MochiDialogAction(
                    label = if (busy) "登录中…" else "登录",
                    role = MochiDialogActionRole.Primary,
                    enabled = !busy && cookieText.isNotBlank()
                ) { submit() },
                MochiDialogAction("取消", MochiDialogActionRole.Cancel, enabled = !busy)
            ),
            dismissOnOutsideTap = true
        ) {
            MochiTextField(
                value = cookieText,
                onValueChange = {
                    cookieText = it
                    error = null
                },
                modifier = Modifier.fillMaxWidth(),
                placeholder = "MUSIC_U=...; __csrf=...",
                enabled = !busy,
                singleLine = false,
                maxLines = 6,
                error = error
            )
        }
    }
}

/**
 * 手机号 + 短信验证码登录。
 *
 * 与 MeloX 一致，发送验证码和登录复用同一个会话；网易云触发额外安全验证时
 * 会直接提示改用网页登录，而不是把风控响应当成普通密码错误。
 */
@Composable
fun NeteasePhoneCodeLoginDialog(
    show: Boolean,
    onDismiss: () -> Unit,
    onSendCode: suspend (String) -> String?,
    onLogin: suspend (String, String) -> Boolean
) {
    if (!show) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var phone by remember(show) { mutableStateOf("") }
    var code by remember(show) { mutableStateOf("") }
    var busy by remember(show) { mutableStateOf(false) }
    var sending by remember(show) { mutableStateOf(false) }
    var error by remember(show) { mutableStateOf<String?>(null) }
    var resendSeconds by remember(show) { mutableIntStateOf(0) }

    LaunchedEffect(resendSeconds) {
        if (resendSeconds > 0) {
            delay(1000)
            resendSeconds--
        }
    }

    fun sendCode() {
        if (phone.length < 11 || sending || busy || resendSeconds > 0) return
        sending = true
        error = null
        scope.launch {
            val message = runCatching { onSendCode(phone) }
                .getOrElse { it.message ?: "验证码发送失败" }
            sending = false
            if (message == null) {
                resendSeconds = 60
                Toast.makeText(context, "验证码已发送", Toast.LENGTH_SHORT).show()
            } else {
                error = message
            }
        }
    }

    fun submit() {
        if (busy || sending || phone.length < 11 || code.isBlank()) return
        busy = true
        error = null
        scope.launch {
            val ok = runCatching { onLogin(phone, code) }.getOrElse { e ->
                error = e.message ?: "登录失败"
                false
            }
            busy = false
            if (ok) {
                Toast.makeText(context, "网易云登录成功", Toast.LENGTH_SHORT).show()
                onDismiss()
            } else if (error == null) {
                error = "验证码错误或已过期，请重试"
            }
        }
    }

    AppMochiTheme(colors = animateMochiColorScheme(rememberMochiScheme())) {
        MochiDialog(
            visible = true,
            onDismissRequest = { if (!busy && !sending) onDismiss() },
            title = "验证码登录",
            message = "输入网易云绑定的手机号，短信验证码会由网易云发送。",
            actions = persistentListOf(
                MochiDialogAction(
                    label = if (busy) "登录中…" else "登录",
                    role = MochiDialogActionRole.Primary,
                    enabled = !busy && !sending && phone.length >= 11 && code.isNotBlank()
                ) { submit() },
                MochiDialogAction(
                    "取消",
                    MochiDialogActionRole.Cancel,
                    enabled = !busy && !sending
                )
            ),
            dismissOnOutsideTap = true
        ) {
            MochiDialogTextField(
                value = phone,
                onValueChange = {
                    phone = it.filter(Char::isDigit).take(11)
                    error = null
                },
                placeholder = "手机号",
                autoFocus = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Phone,
                    imeAction = ImeAction.Next
                )
            )
            MochiButton(
                onClick = { sendCode() },
                modifier = Modifier.fillMaxWidth(),
                style = MochiButtonStyle.Tonal,
                enabled = phone.length >= 11 && !sending && !busy && resendSeconds == 0
            ) {
                MochiText(
                    when {
                        sending -> "发送中…"
                        resendSeconds > 0 -> "${resendSeconds}s 后重新发送"
                        else -> "获取验证码"
                    }
                )
            }
            MochiCodeField(
                value = code,
                onValueChange = {
                    code = it
                    error = null
                },
                modifier = Modifier.fillMaxWidth(),
                length = 4,
                enabled = !busy && !sending,
                error = error != null
            )
            error?.let {
                MochiText(
                    text = it,
                    style = MochiTheme.textStyles.footnote,
                    color = MochiTheme.colorScheme.error
                )
            }
        }
    }
}

@Composable
fun NeteaseLogoutDialog(
    show: Boolean,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val colorScheme = MaterialTheme.colorScheme
    if (show) {
        AlertDialog(
            onDismissRequest = onDismiss,
            containerColor = colorScheme.surface,
            title = { Text("网易云账号") },
            text = { Text("确定要退出网易云登录吗？") },
            confirmButton = {
                TextButton(onClick = {
                    NeteaseApiService.logout()
                    onDismiss()
                    Toast.makeText(context, "已退出网易云登录", Toast.LENGTH_SHORT).show()
                }) { Text("退出", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = onDismiss) { Text("取消") }
            }
        )
    }
}

@Composable
fun BiliLogoutDialog(
    show: Boolean,
    onDismiss: () -> Unit,
    vm: MusicViewModel
) {
    val context = LocalContext.current
    val colorScheme = MaterialTheme.colorScheme
    if (show) {
        AlertDialog(
            onDismissRequest = onDismiss,
            containerColor = colorScheme.surface,
            title = { Text("B站账号") },
            text = { Text("确定要退出B站登录吗？") },
            confirmButton = {
                TextButton(onClick = {
                    val biliApi = com.qian.jianyin.bili.BiliApi.getInstance(context)
                    biliApi.clearCookies()
                    vm.biliLoginState.value = MusicViewModel.BiliLoginState.NotLoggedIn
                    onDismiss()
                    Toast.makeText(context, "已退出B站登录", Toast.LENGTH_SHORT).show()
                }) { Text("退出", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = onDismiss) { Text("取消") }
            }
        )
    }
}

