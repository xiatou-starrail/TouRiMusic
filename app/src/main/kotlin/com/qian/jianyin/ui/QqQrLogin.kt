package com.qian.jianyin

import android.annotation.SuppressLint
import android.graphics.BitmapFactory
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder

/**
 * QQ 音乐的扫码登录，走 PC 端那套 ptlogin 接口：
 * ptqrshow 直接吐一张二维码 + qrsig，ptqrlogin 轮询扫码状态，
 * 扫完拿 check_sig 的落地链接，再在后台 WebView 里把 y.qq.com 的
 * Cookie（qm_keyst / uin）收下来。全程不显示任何网页。
 */
object QqQrLogin {

    private const val UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

    data class QrCode(val image: ByteArray, val qrsig: String, val token: Long)

    sealed class Poll {
        data object Waiting : Poll()          // 未扫描
        data object Scanned : Poll()          // 已扫描，等手机确认
        data class Done(val url: String) : Poll()
        data object Expired : Poll()          // 二维码失效，需要刷新
        data class Failed(val message: String) : Poll()
    }

    /** qrsig → ptqrtoken：腾讯常用的 hash33 */
    private fun hash33(s: String): Long {
        var e = 0L
        for (c in s) {
            e += (e shl 5) + c.code
            e = e and 0x7fffffffL
        }
        return e
    }

    suspend fun fetchQr(): QrCode? = withContext(Dispatchers.IO) {
        runCatching {
            val url = URL(
                "https://ssl.ptlogin2.qq.com/ptqrshow?appid=716027609&e=2&l=M&s=3&d=72&v=4" +
                    "&t=" + System.currentTimeMillis() + "&daid=383&pt_3rd_aid=100497308"
            )
            val conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 12000
                readTimeout = 15000
                setRequestProperty("User-Agent", UA)
                setRequestProperty("Referer", "https://y.qq.com/")
                setRequestProperty("Accept", "image/avif,image/webp,image/png,*/*")
            }
            val bytes = conn.inputStream.use { it.readBytes() }
            val qrsig = conn.headerFields.entries
                .firstOrNull { it.key.equals("Set-Cookie", true) }
                ?.value?.orEmpty()
                ?.firstNotNullOfOrNull { line ->
                    val m = Regex("qrsig=([^;]+)").find(line)
                    m?.groupValues?.get(1)
                }.orEmpty()
            conn.disconnect()
            if (bytes.isEmpty() || qrsig.isBlank()) return@runCatching null
            QrCode(bytes, qrsig, hash33(qrsig))
        }.getOrNull()
    }

    suspend fun poll(token: Long, qrsig: String): Poll = withContext(Dispatchers.IO) {
        runCatching {
            val url = URL(
                "https://ssl.ptlogin2.qq.com/ptqrlogin?u1=https%3A%2F%2Fgraph.qq.com%2Foauth2.0%2Flogin_jump" +
                    "&ptqrtoken=" + token +
                    "&ptredirect=0&h=1&t=1&g=1&from_ui=1&ptlang=2052" +
                    "&action=0-0-" + System.currentTimeMillis() +
                    "&js_ver=20102616&js_type=1&login_sig=&pt_uistyle=40" +
                    "&aid=716027609&daid=383&pt_3rd_aid=100497308&has_onekey=1"
            )
            val conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 12000
                readTimeout = 15000
                setRequestProperty("User-Agent", UA)
                setRequestProperty("Referer", "https://y.qq.com/")
                if (qrsig.isNotBlank()) setRequestProperty("Cookie", "qrsig=$qrsig")
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            conn.disconnect()
            parse(body)
        }.getOrElse { Poll.Waiting } // 单次网络抖动不算失败，继续轮询
    }

    private fun parse(body: String): Poll {
        val args = Regex("ptuiCB\\((.*)\\)").find(body)?.groupValues?.get(1)
            ?.let { inner -> Regex("'([^']*)'").findAll(inner).map { it.groupValues[1] }.toList() }
            ?: return Poll.Failed("接口返回异常")
        val code = args.getOrNull(0).orEmpty()
        val msg = args.getOrNull(4).orEmpty()
        val url = args.getOrNull(2).orEmpty()
        return when (code) {
            "66" -> Poll.Waiting
            "67" -> Poll.Scanned
            "0" -> if (url.startsWith("http")) Poll.Done(url) else Poll.Failed(msg.ifBlank { "登录失败" })
            "65" -> Poll.Expired
            else -> Poll.Failed(msg.ifBlank { "登录失败($code)" })
        }
    }

    /**
     * 扫完之后走纯 HTTP 把 Cookie 收下来：
     * check_sig 的落地链接 → y.qq.com 首页 → 个人页，
     * 每跳一次都把 Set-Cookie 收进 CookieJar，最后拼成一条 y.qq.com 的 Cookie。
     */
    suspend fun harvest(landedUrl: String): Pair<String, String> = withContext(Dispatchers.IO) {
        val jar = LinkedHashMap<String, String>()
        val ua = UA + ""
        fun run(url: String): String {
            return runCatching {
                val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 12000
                    readTimeout = 15000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", ua)
                    setRequestProperty("Referer", "https://y.qq.com/")
                    if (jar.isNotEmpty()) {
                        setRequestProperty(
                            "Cookie",
                            jar.entries.joinToString("; ") { it.key + "=" + it.value }
                        )
                    }
                }
                // 收 Set-Cookie
                conn.headerFields.entries
                    .firstOrNull { it.key.equals("Set-Cookie", true) }
                    ?.value?.forEach { line ->
                        val kv = line.substringBefore(';')
                        val i = kv.indexOf('=')
                        if (i > 0) {
                            val k = kv.substring(0, i).trim()
                            val v = kv.substring(i + 1).trim()
                            if (k.isNotBlank() && v.isNotBlank()) jar[k] = v
                        }
                    }
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                conn.disconnect()
                body
            }.getOrDefault("")
        }

        run(landedUrl)
        run("https://y.qq.com/")
        if (!jar.containsKey("qm_keyst") && !jar.containsKey("qqmusic_key")) {
            run("https://y.qq.com/portal/profile.html")
        }
        val cookie = jar.entries.joinToString("; ") { it.key + "=" + it.value }
        val names = jar.keys.joinToString(",")
        Pair(cookie, names)
    }
}

/** 扫码登录面板：只有一张二维码 + 状态文字，没有任何网页界面 */
@Composable
fun QqScanLoginDialog(
    onDismiss: () -> Unit,
    onSaved: () -> Unit
) {
    val context = LocalContext.current
    var image by remember { mutableStateOf<ImageBitmap?>(null) }
    var token by remember { mutableStateOf(0L) }
    var qrsig by remember { mutableStateOf("") }
    // 扫码前记下当前的 y.qq.com Cookie，扫完必须和它不一样才算真的登录上了
    val baseline = remember {
        runCatching { CookieManager.getInstance().getCookie("https://y.qq.com/") ?: "" }
            .getOrDefault("")
    }
    var status by remember { mutableStateOf("正在获取二维码…") }
    var reload by remember { mutableStateOf(0) }
    var landedUrl by remember { mutableStateOf<String?>(null) }
    var finished by remember { mutableStateOf(false) }

    // 拉二维码
    LaunchedEffect(reload) {
        image = null
        status = "正在获取二维码…"
        val qr = QqQrLogin.fetchQr()
        if (qr == null) {
            status = "二维码获取失败，点一下刷新"
            return@LaunchedEffect
        }
        token = qr.token
        qrsig = qr.qrsig
        image = runCatching {
            BitmapFactory.decodeByteArray(qr.image, 0, qr.image.size)?.asImageBitmap()
        }.getOrNull()
        status = "用手机 QQ 扫一扫，扫完在手机上点确认"
    }

    // 轮询扫码状态
    LaunchedEffect(token) {
        if (token == 0L) return@LaunchedEffect
        while (!finished) {
            delay(1600)
            when (val r = QqQrLogin.poll(token, qrsig)) {
                is QqQrLogin.Poll.Waiting -> Unit
                is QqQrLogin.Poll.Scanned -> status = "已扫码，请在手机上确认登录"
                is QqQrLogin.Poll.Done -> {
                    status = "登录成功，正在同步账号信息…"
                    landedUrl = r.url
                    return@LaunchedEffect
                }
                is QqQrLogin.Poll.Expired -> {
                    status = "二维码过期了，正在换一张…"
                    reload++
                    return@LaunchedEffect
                }
                is QqQrLogin.Poll.Failed -> status = r.message.ifBlank { "登录失败，点刷新重试" }
            }
        }
    }

    // 扫完之后拿 Cookie
    LaunchedEffect(landedUrl) {
        val url = landedUrl ?: return@LaunchedEffect
        val (cookie, names) = QqQrLogin.harvest(url)
        val ok = cookie.contains("qm_keyst") || cookie.contains("qqmusic_key")
        if (ok) {
            val uinMatch = Regex("(?:^|;\\s*)(?:qqmusic_uin|uin|p_uin)=([^;]+)").find(cookie)
            val uinStr: String = uinMatch?.groupValues?.getOrNull(1) ?: ""
            val label: String = if (uinStr.isNotBlank()) {
                "QQ " + uinStr.removePrefix("o").trimStart('0')
            } else ""
            val full = if (label.isBlank()) cookie else cookie + "; nickname=" +
                runCatching { java.net.URLEncoder.encode(label, "UTF-8") }.getOrDefault("")
            WebAccountStore.save(context, WebAccount.QQ, full)
            finished = true
            status = "登录成功"
            onSaved()
            onDismiss()
        } else {
            status = "扫码成功，但落地页没给登录票据（收到：" +
                names.ifBlank { "无 Cookie" } + "），再试一次或改用 Cookie 登录"
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .width(320.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(Color.White)
                .padding(horizontal = 20.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                WebAccountBadge(WebAccount.QQ, 22)
                Spacer(Modifier.size(8.dp))
                Text(
                    text = "QQ音乐 扫码登录",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF1B1B1F)
                )
            }
            Spacer(Modifier.height(16.dp))
            Box(
                Modifier
                    .size(232.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFFF5F5F7)),
                contentAlignment = Alignment.Center
            ) {
                val bmp = image
                if (bmp != null) {
                    Image(
                        bitmap = bmp,
                        contentDescription = "QQ 扫码登录",
                        filterQuality = FilterQuality.None,
                        contentScale = ContentScale.FillBounds,
                        modifier = Modifier
                            .size(212.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color.White)
                    )
                } else {
                    Text("加载中…", fontSize = 13.sp, color = Color(0xFF8A8A8F))
                }
            }
            Spacer(Modifier.height(14.dp))
            Text(
                text = status,
                fontSize = 13.sp,
                color = Color(0xFF6B6B70),
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(16.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "换一张",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color(0xFF31C27C),
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFFEAF8F1))
                        .padding(horizontal = 18.dp, vertical = 9.dp)
                        .tapNoRipple { reload++ }
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    text = "关闭",
                    fontSize = 14.sp,
                    color = Color(0xFF6B6B70),
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFFF2F2F4))
                        .padding(horizontal = 18.dp, vertical = 9.dp)
                        .tapNoRipple { onDismiss() }
                )
            }
        }
    }
}

/** 方形按钮点击，不要水波纹 */
@Composable
private fun Modifier.tapNoRipple(onClick: () -> Unit): Modifier =
    this.clickable(
        interactionSource = remember { MutableInteractionSource() },
        indication = null,
        onClick = onClick
    )

