package com.qian.jianyin

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.collections.immutable.persistentListOf
import ui.feice.mochi.basic.MochiConfirmationDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.theme.animateMochiColorScheme
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.net.URLDecoder


/** 页面加载后把二维码单独拎出来铺满整屏，其他界面一律盖掉 */
private const val FOCUS_QR_JS = """(function(){
  if (window.__trmQr) return 'already';
  function pick(){
    var list = document.querySelectorAll('img,canvas,div,iframe');
    for (var i=0;i<list.length;i++){
      var el = list[i], r = el.getBoundingClientRect();
      if (r.width < 140 || r.height < 140) continue;
      var tag = el.tagName.toLowerCase();
      var cls = (el.className||'').toString().toLowerCase();
      var src = (el.getAttribute && el.getAttribute('src')) || '';
      var looksQr = cls.indexOf('qr')>=0 || (el.id||'').toLowerCase().indexOf('qr')>=0 || src.indexOf('data:image')===0;
      if (!looksQr) continue;
      if (tag !== 'img' && tag !== 'canvas') continue;
      return el;
    }
    return null;
  }
  function build(el){
    var node = el;
    if (el.tagName.toLowerCase() === 'canvas') {
      var img = document.createElement('img');
      try { img.src = el.toDataURL(); } catch(e) { return false; }
      node = img;
    }
    var mask = document.createElement('div');
    mask.style.cssText = 'position:fixed;left:0;top:0;right:0;bottom:0;background:#ffffff;z-index:2147483647;display:flex;align-items:center;justify-content:center;flex-direction:column;';
    var tip = document.createElement('div');
    tip.textContent = '用手机扫码登录';
    tip.style.cssText = 'font:14px/1.6 -apple-system,sans-serif;color:#888;margin-bottom:16px;';
    node.style.cssText = 'width:min(74vw,320px);height:min(74vw,320px);object-fit:contain;';
    mask.appendChild(tip);
    mask.appendChild(node);
    document.body.appendChild(mask);
    window.__trmQr = mask;
    return true;
  }
  var first = pick();
  if (first) build(first);
  var tries = 0;
  var timer = setInterval(function(){
    if (window.__trmQr) { clearInterval(timer); return; }
    var el = pick();
    if (el && build(el)) { clearInterval(timer); return; }
    if (++tries > 20) clearInterval(timer);
  }, 700);
  return 'ok';
})();"""

/** 在首页上找「登录」入口并点它，尽可能把二维码叫出来 */
private const val AUTO_TAP_LOGIN_JS = """(function(){
  function clickableAncestor(el){
    var a=el;
    for(var i=0;i<4&&a;i++){
      if(a.tagName==='A'||a.tagName==='BUTTON'||a.getAttribute('role')==='button'||a.onclick)return a;
      a=a.parentElement;
    }
    return el;
  }
  function visible(el){
    if(!el)return false;
    var r=el.getBoundingClientRect();
    return r.width>0&&r.height>0;
  }
  function byText(){
    var re=/^(登录|立即登录|登录\/注册|登陆|Sign in|Log in|Sign In)$/i;
    var nodes=document.querySelectorAll('a,button,span,div,li');
    for(var i=0;i<nodes.length;i++){
      var t=(nodes[i].innerText||'').replace(/\s+/g,'');
      if(re.test(t)&&visible(nodes[i]))return clickableAncestor(nodes[i]);
    }
    return null;
  }
  var sels=['.login','.login-btn','.header-login','.top-login','.user-login','#loginBtn',
            '.loginBtn','a[href*="login"]','a[href*="passport"]','.header__login','[class*="login"]'];
  var n=0;
  var timer=setInterval(function(){
    n++;
    if(n>30){clearInterval(timer);return;}
    for(var i=0;i<sels.length;i++){
      var el=document.querySelector(sels[i]);
      if(el&&visible(el)){try{el.click();clearInterval(timer);return;}catch(e){}}
    }
    var t=byText();
    if(t){try{t.click();clearInterval(timer);return;}catch(e){}}
  },800);
  return 'ok';
})();"""

/**
 * 网页账号登录：内嵌 WebView 用桌面版 UA 打开各平台 PC 站，
 * 扫码 / 账号密码登录后把 Cookie 存进加密 SharedPreferences。
 */
enum class WebAccount(
    val key: String,
    val title: String,
    val homeUrl: String,
    val cookieHost: String,
    val brand: Color,
    val iconRes: Int,
    val hint: String,
    /** 直接打开登录页（有二维码的那种）；留空就用首页 */
    val loginUrl: String = "",
    /** 首页没有独立登录页的平台：加载完自动点一下「登录」把二维码叫出来 */
    val autoTapLogin: Boolean = false
) {
    QQ(
        key = "qq",
        title = "QQ音乐账号",
        homeUrl = "https://y.qq.com/",
        cookieHost = "y.qq.com",
        brand = Color(0xFF31C27C),
        iconRes = R.drawable.ic_plat_qq,
        hint = "点扫码登录直接出二维码，用手机 QQ 扫一下就行",
        loginUrl = "https://xui.ptlogin2.qq.com/cgi-bin/xlogin?appid=716027609&daid=383&style=33&hide_title_bar=1&low_login=0&s_url=https%3A%2F%2Fy.qq.com%2F&target=self"
    ),
    KUGOU(
        key = "kugou",
        title = "酷狗音乐账号",
        homeUrl = "https://www.kugou.com/",
        cookieHost = "www.kugou.com",
        brand = Color(0xFF2CA2F9),
        iconRes = R.drawable.ic_plat_kugou,
        hint = "酷狗没有公开的扫码接口，这里打开网页版：会自动点「登录」，没弹出来就点右上角登录再扫码",
        autoTapLogin = true
    ),
    BODIAN(
        key = "bodian",
        title = "波点音乐账号",
        homeUrl = "https://www.kuwo.cn/",
        cookieHost = "www.kuwo.cn",
        brand = Color(0xFFFF5C8A),
        iconRes = R.drawable.ic_plat_bodian,
        hint = "波点没有独立网页版，账号体系由酷我提供；酷我登录页有时打不开，可以用 Cookie 登录",
        autoTapLogin = true
    );

    val hasWebLogin: Boolean get() = homeUrl.isNotBlank()
}

object WebAccountStore {
    private const val FILE = "tourimusic_web_accounts"

    private fun prefs(context: Context): android.content.SharedPreferences {
        return try {
            val master = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                context,
                FILE,
                master,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (t: Throwable) {
            context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        }
    }

    fun cookie(context: Context, account: WebAccount): String =
        runCatching { prefs(context).getString(account.key, "").orEmpty() }.getOrDefault("")

    fun label(context: Context, account: WebAccount): String =
        runCatching { prefs(context).getString(account.key + "_label", "").orEmpty() }.getOrDefault("")

    fun isLoggedIn(context: Context, account: WebAccount): Boolean = cookie(context, account).isNotBlank()

    fun save(context: Context, account: WebAccount, cookie: String) {
        runCatching {
            prefs(context).edit()
                .putString(account.key, cookie)
                .putString(account.key + "_label", guessLabel(cookie))
                .apply()
        }
    }

    fun clear(context: Context, account: WebAccount) {
        runCatching {
            prefs(context).edit().remove(account.key).remove(account.key + "_label").apply()
        }
    }

    /** 从 Cookie 里挑出能代表「谁登录了」的字段，读不到就返回空 */
    private fun guessLabel(cookie: String): String {
        val map = cookie.split(";").mapNotNull { part ->
            val i = part.indexOf('=')
            if (i <= 0) null else part.substring(0, i).trim() to part.substring(i + 1).trim()
        }.toMap()

        map["nickname"]?.let { if (it.isNotBlank()) return decode(it) }
        map["nick"]?.let { if (it.isNotBlank()) return decode(it) }
        map["qqmusic_uin"]?.let { if (it != "0" && it.isNotBlank()) return "QQ " + it }
        map["uin"]?.let { u ->
            val clean = u.removePrefix("o").removePrefix("0")
            if (clean.isNotBlank() && clean != "0") return "QQ " + clean
        }
        map["userid"]?.let { if (it.isNotBlank() && it != "0") return "ID " + it }
        return ""
    }

    private fun decode(raw: String): String =
        runCatching { URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)
}

/** 平台图标，账号管理里直接用各家的应用图标 */
@Composable
fun WebAccountBadge(account: WebAccount, size: Int = 26) {
    Image(
        painter = painterResource(id = account.iconRes),
        contentDescription = account.title,
        contentScale = ContentScale.Fit,
        modifier = Modifier
            .size(size.dp)
            .clip(RoundedCornerShape((size / 3.4).dp))
    )
}

private const val DESKTOP_UA =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"

/** 登录弹窗：整页 WebView（桌面版站点）+ 顶部保存 / 退出 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebLoginDialog(
    account: WebAccount,
    onDismiss: () -> Unit,
    onSaved: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var webView by remember { mutableStateOf<WebView?>(null) }
    var tip by remember { mutableStateOf(account.hint) }
    val loggedIn = remember { WebAccountStore.isLoggedIn(context, account) }

    fun saveNow() {
        val wv = webView
        val cookies = wv?.let { CookieManager.getInstance().getCookie("https://" + account.cookieHost + "/") }
            .orEmpty()
        if (cookies.isBlank()) {
            tip = "还没检测到登录状态，先在页面里扫码或登录"
            return
        }
        WebAccountStore.save(context, account, cookies)
        onSaved()
        onDismiss()
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .background(Color.White)
                .padding(top = 26.dp)
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                WebAccountBadge(account, 22)
                Spacer(Modifier.size(8.dp))
                Text(
                    text = account.title,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF1B1B1F),
                    modifier = Modifier.weight(1f)
                )
                if (loggedIn) {
                    Text(
                        text = "退出",
                        fontSize = 14.sp,
                        color = Color(0xFFD9534F),
                        modifier = Modifier
                            .clickableNoRipple {
                                WebAccountStore.clear(context, account)
                                onSaved()
                                onDismiss()
                            }
                            .padding(horizontal = 10.dp)
                    )
                }
                Text(
                    text = "保存",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF2C6BE4),
                    modifier = Modifier
                        .clickableNoRipple { saveNow() }
                        .padding(horizontal = 10.dp)
                )
                Text(
                    text = "关闭",
                    fontSize = 15.sp,
                    color = Color(0xFF6B6B72),
                    modifier = Modifier.clickableNoRipple { onDismiss() }
                )
            }

            Text(
                text = tip,
                fontSize = 12.sp,
                color = Color(0xFF6B6B72),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )

            AndroidView(
                modifier = Modifier.fillMaxWidth().weight(1f),
                factory = { ctx ->
                    WebView(ctx).apply {
                        webView = this
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.databaseEnabled = true
                        settings.loadsImagesAutomatically = true
                        settings.cacheMode = WebSettings.LOAD_DEFAULT
                        settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                        settings.useWideViewPort = true
                        settings.loadWithOverviewMode = true
                        settings.userAgentString = DESKTOP_UA
                        CookieManager.getInstance().setAcceptCookie(true)
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                        webViewClient = object : WebViewClient() {
                            override fun onPageFinished(view: WebView?, url: String?) {
                                super.onPageFinished(view, url)
                                // 没有独立登录页的平台：页面好了替用户点一下登录，二维码自己弹出来
                                if (view != null) {
                                    if (account.autoTapLogin) {
                                        view.postDelayed({
                                            view.evaluateJavascript(AUTO_TAP_LOGIN_JS, null)
                                        }, 1500)
                                    }
                                    // 之后把二维码单独抠出来铺满，其他界面盖掉
                                    view.postDelayed({
                                        view.evaluateJavascript(FOCUS_QR_JS, null)
                                    }, if (account.autoTapLogin) 3500 else 2000)
                                }
                            }
                        }
                        loadUrl(account.loginUrl.ifBlank { account.homeUrl })
                    }
                }
            )
        }
    }
}

/** 没有网页端的平台占位说明，保留给以后新增来源用 */
@Composable
fun NoWebLoginDialog(account: WebAccount, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .background(Color.White, RoundedCornerShape(24.dp))
                .padding(24.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                WebAccountBadge(account, 28)
                Spacer(Modifier.size(10.dp))
                Text(
                    account.title,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF1B1B1F)
                )
            }
            Spacer(Modifier.size(12.dp))
            Text(
                text = "这个平台没有可用的网页版登录入口，第三方接入需要官方授权，所以这里暂时没有登录方式。",
                fontSize = 14.sp,
                color = Color(0xFF4A4A52),
                lineHeight = 22.sp
            )
            Spacer(Modifier.size(18.dp))
            Text(
                text = "知道了",
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = Color(0xFF2C6BE4),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickableNoRipple(onDismiss),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
        }
    }
}

/** 去掉水波纹的点击 */
private fun Modifier.clickableNoRipple(onClick: () -> Unit): Modifier =
    this.then(
        clickable(
            interactionSource = MutableInteractionSource(),
            indication = null,
            onClick = onClick
        )
    )

/**
 * 其他平台的账号弹窗：和网易云那套一样，先问「怎么登录」再动手。
 * 扫码走 WebView 网页版；Cookie 登录是直接粘贴浏览器里复制的那串。
 */
@Composable
fun WebAccountMethodDialog(
    account: WebAccount,
    loggedIn: Boolean,
    onScan: () -> Unit,
    onCookie: () -> Unit,
    onLogout: (() -> Unit)?,
    onDismiss: () -> Unit
) {
    val actions = mutableListOf<MochiDialogAction>()
    if (account.hasWebLogin) {
        actions += MochiDialogAction("扫码登录") { onScan() }
    }
    actions += MochiDialogAction("Cookie 登录") { onCookie() }
    if (loggedIn && onLogout != null) {
        actions += MochiDialogAction("退出登录", MochiDialogActionRole.Destructive) { onLogout() }
    }
    actions += MochiDialogAction("取消", MochiDialogActionRole.Cancel)

    AppMochiTheme(colors = animateMochiColorScheme(rememberMochiScheme())) {
        MochiConfirmationDialog(
            visible = true,
            onDismissRequest = onDismiss,
            title = account.title,
            message = if (loggedIn) {
                "当前已登录。可以换一个账号，或退出当前登录。"
            } else if (account == WebAccount.QQ) {
                "点「扫码登录」直接显示二维码，用手机 QQ 扫一下就会自动登录，不打开网页。"
            } else if (account.hasWebLogin) {
                "用网页版扫码，或直接粘贴已登录浏览器的 Cookie。"
            } else {
                "这个平台没有独立网页版，扫的是同源的酷我音乐；也可以直接粘贴 Cookie。"
            },
            actions = persistentListOf(*actions.toTypedArray())
        )
    }
}

/** 粘贴 Cookie 的输入框 */
@Composable
fun WebCookieLoginDialog(
    account: WebAccount,
    onDismiss: () -> Unit,
    onSaved: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var text by remember { mutableStateOf("") }
    MochiInputDialog(
        visible = true,
        title = "粘贴 Cookie",
        value = text,
        placeholder = "uin=...; qm_keyst=...; 整串粘贴即可",
        onValueChange = { text = it },
        onDismiss = onDismiss,
        onConfirm = {
            val cookie = text.trim()
            if (cookie.isNotBlank()) {
                WebAccountStore.save(context, account, cookie)
                onSaved()
            }
            onDismiss()
        },
        message = "在浏览器里登录 ${account.brand} 后，从开发者工具复制 Cookie 整串贴进来。",
        confirmLabel = "保存"
    )
}

