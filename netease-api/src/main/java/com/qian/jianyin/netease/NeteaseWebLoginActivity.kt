package com.qian.jianyin.netease

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.qian.jianyin.netease.api.NeteaseApiService
import com.qian.jianyin.netease.auth.shouldAutoCompleteNeteaseWebLogin
import org.json.JSONObject

/**
 * 网易云网页登录。
 *
 * 交互按 MeloX 的做法：
 * - 打开带 hash 路由的 `#/login`，页面加载完自动点「登录」→「扫码登录」；
 * - 每 500ms 汇总 music.163.com / interface.music.163.com 的 Cookie；
 * - 发现新的 MUSIC_U 后先请求账号接口校验，校验通过才回传，避免把失效 Cookie 存进本地；
 * - 校验期间显示遮罩，失败给出可读提示，返回键优先后退网页。
 */
class NeteaseWebLoginActivity : ComponentActivity() {

    companion object {
        const val RESULT_COOKIE_MAP_JSON = "result_cookie_map_json"
        private const val TARGET_URL = "https://music.163.com/#/login"
        private const val POLL_INTERVAL_MS = 500L
        private const val DESKTOP_UA =
            "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) " +
                "AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/124.0.0.0 Safari/537.36"
        private val ALLOWED_LOGIN_DOMAINS = setOf(
            "163.com",
            "126.net",
            "163yun.com"
        )
        private val COOKIE_URLS = listOf(
            "https://music.163.com/",
            "https://interface.music.163.com/",
            "https://interface3.music.163.com/"
        )
    }

    private lateinit var webView: WebView
    private lateinit var progressBar: ProgressBar
    private lateinit var verifyingOverlay: View
    private lateinit var errorText: TextView

    private val handler = Handler(Looper.getMainLooper())
    private var hasReturned = false
    private var verifying = false
    private var handledCookie: String? = null
    private var nextVerifyAt = 0L
    private var initialCookies: Map<String, String> = emptyMap()

    private val pollRunnable = object : Runnable {
        override fun run() {
            if (hasReturned) return
            if (!verifying) {
                val currentCookies = readCookieMap()
                val header = cookieHeader(currentCookies)
                if (
                    header.isNotBlank() &&
                    header != handledCookie &&
                    System.currentTimeMillis() >= nextVerifyAt &&
                    shouldAutoCompleteNeteaseWebLogin(initialCookies, currentCookies)
                ) {
                    handledCookie = header
                    verifyAndReturn(currentCookies)
                }
            }
            handler.postDelayed(this, POLL_INTERVAL_MS)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = true
            isAppearanceLightNavigationBars = true
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.WHITE)
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        root.addView(buildHeader(), LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ))

        val content = FrameLayout(this).apply {
            setBackgroundColor(Color.WHITE)
        }
        webView = WebView(this).apply {
            setBackgroundColor(Color.WHITE)
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = true
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                allowFileAccess = false
                allowContentAccess = false
                useWideViewPort = true
                loadWithOverviewMode = true
                setSupportZoom(true)
                builtInZoomControls = true
                displayZoomControls = false
                userAgentString = DESKTOP_UA
            }
            val cookieManager = CookieManager.getInstance()
            cookieManager.setAcceptCookie(true)
            cookieManager.setAcceptThirdPartyCookies(this, true)
            webChromeClient = WebChromeClient()
            webViewClient = InnerClient()
        }
        content.addView(webView, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ))

        progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = true
            visibility = View.GONE
        }
        content.addView(progressBar, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            3.dp,
            Gravity.TOP
        ))

        verifyingOverlay = buildVerifyingOverlay()
        content.addView(verifyingOverlay, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ))

        errorText = TextView(this).apply {
            textSize = 13f
            setTextColor(Color.rgb(179, 38, 30))
            setBackgroundColor(Color.rgb(253, 231, 233))
            setPadding(16.dp, 12.dp, 16.dp, 12.dp)
            visibility = View.GONE
            isClickable = true
            setOnClickListener { visibility = View.GONE }
        }
        content.addView(errorText, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM
        ))

        root.addView(content, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            0,
            1f
        ))
        setContentView(root)

        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (::webView.isInitialized && webView.canGoBack()) {
                        webView.goBack()
                    } else {
                        finish()
                    }
                }
            }
        )

        initialCookies = readCookieMap()
        handler.postDelayed(pollRunnable, POLL_INTERVAL_MS)
        webView.loadUrl(TARGET_URL)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        if (::webView.isInitialized) {
            (webView.parent as? ViewGroup)?.removeView(webView)
            webView.stopLoading()
            webView.destroy()
        }
        super.onDestroy()
    }

    private fun buildHeader(): View {
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(8.dp, 4.dp, 8.dp, 4.dp)
            setBackgroundColor(Color.WHITE)
        }
        val cancel = TextView(this).apply {
            text = "取消"
            textSize = 15f
            setTextColor(Color.rgb(221, 0, 27))
            setPadding(16.dp, 12.dp, 16.dp, 12.dp)
            setOnClickListener { finish() }
        }
        val title = TextView(this).apply {
            text = "登录网易云"
            textSize = 17f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(51, 51, 51))
        }
        header.addView(cancel)
        header.addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(View(this), LinearLayout.LayoutParams(64.dp, 1.dp))
        return header
    }

    private fun buildVerifyingOverlay(): View {
        val dark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val box = FrameLayout(this).apply {
            visibility = View.GONE
            isClickable = true
            setBackgroundColor(if (dark) 0xCC000000.toInt() else 0xD9FFFFFF.toInt())
        }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        column.addView(ProgressBar(this).apply { isIndeterminate = true })
        column.addView(TextView(this).apply {
            text = "正在验证登录…"
            textSize = 15f
            setTextColor(if (dark) Color.WHITE else Color.BLACK)
            setPadding(0, 20.dp, 0, 0)
        })
        box.addView(column, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER
        ))
        return box
    }

    private inner class InnerClient : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
            val currentRequest = request ?: return false
            return !isAllowedLoginUri(currentRequest.url)
        }

        override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
            super.onPageStarted(view, url, favicon)
            progressBar.visibility = View.VISIBLE
        }

        override fun onPageFinished(view: WebView?, url: String?) {
            super.onPageFinished(view, url)
            progressBar.visibility = View.GONE
            view?.evaluateJavascript(NETEASE_AUTO_CLICK_QR_TAB_JS, null)
        }

        override fun shouldInterceptRequest(
            view: WebView?,
            request: WebResourceRequest?
        ): WebResourceResponse? {
            return super.shouldInterceptRequest(view, request)
        }

        override fun onReceivedError(
            view: WebView?,
            request: WebResourceRequest?,
            error: WebResourceError?
        ) {
            if (request?.isForMainFrame == true) {
                progressBar.visibility = View.GONE
                showError("网页加载失败：${error?.description ?: "未知错误"}")
            }
        }
    }

    private fun verifyAndReturn(cookies: Map<String, String>) {
        if (verifying || hasReturned) return
        verifying = true
        errorText.visibility = View.GONE
        verifyingOverlay.visibility = View.VISIBLE
        Thread {
            val ok = NeteaseApiService.validateCookies(cookies)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                verifyingOverlay.visibility = View.GONE
                verifying = false
                if (ok) {
                    CookieManager.getInstance().flush()
                    hasReturned = true
                    val json = JSONObject(cookies as Map<*, *>).toString()
                    setResult(Activity.RESULT_OK, Intent().putExtra(RESULT_COOKIE_MAP_JSON, json))
                    finish()
                } else {
                    showError("登录凭证验证失败，请重新扫码登录")
                    handledCookie = null
                    nextVerifyAt = System.currentTimeMillis() + 5_000L
                }
            }
        }.start()
    }

    private fun showError(message: String) {
        errorText.text = message
        errorText.visibility = View.VISIBLE
    }

    private fun readCookieMap(): Map<String, String> {
        val manager = CookieManager.getInstance()
        val cookies = linkedMapOf<String, String>()
        COOKIE_URLS.forEach { url ->
            manager.getCookie(url).orEmpty()
                .split(';')
                .forEach { item ->
                    val parts = item.trim().split('=', limit = 2)
                    if (parts.size == 2 && parts[0].isNotBlank()) {
                        cookies[parts[0].trim()] = parts[1].trim()
                    }
                }
        }
        return cookies
    }

    private fun cookieHeader(cookies: Map<String, String>): String =
        cookies.toSortedMap().entries.joinToString("; ") { (key, value) -> "$key=$value" }

    private fun isAllowedLoginUri(uri: Uri?): Boolean {
        val resolvedUri = uri ?: return false
        if (resolvedUri.toString() == "about:blank") return true
        if (!resolvedUri.scheme.equals("https", ignoreCase = true)) return false
        return hostMatchesAnyDomain(resolvedUri.host, ALLOWED_LOGIN_DOMAINS)
    }

    private fun hostMatchesAnyDomain(host: String?, domains: Iterable<String>): Boolean {
        val normalizedHost = host?.lowercase()?.trim().orEmpty()
        if (normalizedHost.isBlank()) return false
        return domains.any { domain ->
            val normalizedDomain = domain.lowercase().trim()
            normalizedHost == normalizedDomain || normalizedHost.endsWith(".$normalizedDomain")
        }
    }

    private val Int.dp: Int
        get() = (this * resources.displayMetrics.density).toInt()
}

/**
 * 登录页加载完成后自动点完「顶部登录」→「扫码登录」两步。
 * SPA 的 tab 由前端 JS 挂载，onPageFinished 时未必已渲染，所以脚本内部轮询重试。
 */
private const val NETEASE_AUTO_CLICK_QR_TAB_JS = """
(function(){
  if (window.__jianyinQrInit) return;
  window.__jianyinQrInit = true;
  function textOf(n){ return (n.textContent || n.innerText || '').trim(); }
  function safeClick(el){ try { el.click(); } catch(e){} }
  function findScanTab(){
    var nodes = document.querySelectorAll('a,button,li,div,span,em,i,label');
    for (var i = 0; i < nodes.length; i++){
      var t = textOf(nodes[i]);
      if (t && t.length <= 12 && (t.indexOf('扫码登录') >= 0 || t.indexOf('二维码登录') >= 0)) return nodes[i];
    }
    return null;
  }
  function findTopLoginButton(){
    var nodes = document.querySelectorAll('a.link, a[class*=link]');
    for (var i = 0; i < nodes.length; i++){
      if (textOf(nodes[i]) === '登录') return nodes[i];
    }
    var heads = document.querySelectorAll('div.m-tophead, div[class*=tophead]');
    for (var j = 0; j < heads.length; j++){
      var inner = heads[j].querySelector('a');
      if (inner && textOf(inner) === '登录') return inner;
      if (textOf(heads[j]) === '登录') return heads[j];
    }
    return null;
  }
  var tries = 0;
  var timer = setInterval(function(){
    tries++;
    if (window.__jianyinQrClicked || tries > 30){
      clearInterval(timer);
      window.__jianyinQrInit = false;
      return;
    }
    var scan = findScanTab();
    if (scan){
      safeClick(scan);
      window.__jianyinQrClicked = true;
      clearInterval(timer);
      return;
    }
    var login = findTopLoginButton();
    if (login && !login.__jianyinTried){
      login.__jianyinTried = true;
      safeClick(login);
    }
  }, 400);
})();
"""
