package com.cnc.cuttingcalc

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.webkit.WebViewAssetLoader
import java.io.ByteArrayInputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    companion object {
        private const val APP_URL = "https://appassets.androidplatform.net/assets/index.html"
        private const val CACHED_HTML_NAME = "cached_index.html"
        private const val MIN_VALID_HTML_BYTES = 10_000
        private const val UPDATE_THROTTLE_MS = 30_000L

        // GitHub 저장소의 최신 index.html 경로 (main 우선, 없으면 master 확인)
        private val REMOTE_HTML_URLS = listOf(
            "https://raw.githubusercontent.com/machinist-joe/CNC-TOOLS/main/app/src/main/assets/index.html",
            "https://raw.githubusercontent.com/machinist-joe/CNC-TOOLS/master/app/src/main/assets/index.html"
        )
    }

    private lateinit var webView: WebView
    private val updateExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private var lastBackPressedTime: Long = 0L
    private var lastUpdateCheckTime: Long = 0L

    @Volatile
    private var isDestroyedFlag: Boolean = false

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // 다크 테마 상태바/내비게이션바 색상 적용 (#0f172a)
        window.statusBarColor = Color.parseColor("#0f172a")
        window.navigationBarColor = Color.parseColor("#0f172a")
        WindowCompat.setDecorFitsSystemWindows(window, true)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }

        webView = WebView(this).apply {
            setBackgroundColor(Color.parseColor("#0f172a"))
        }
        setContentView(webView)

        // 시스템 바(상단 노치/하단 바/키보드) 영역 여백 보정
        ViewCompat.setOnApplyWindowInsetsListener(webView) { view, insets ->
            val sysBars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            view.setPadding(sysBars.left, sysBars.top, sysBars.right, sysBars.bottom)
            insets
        }

        // 로컬 assets를 HTTPS 보안 컨텍스트로 서빙 (localStorage·클립보드 복사 유지)
        val assetLoader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            useWideViewPort = true
            loadWithOverviewMode = true
            builtInZoomControls = false
            displayZoomControls = false
            cacheMode = WebSettings.LOAD_NO_CACHE
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        }

        webView.webChromeClient = WebChromeClient()
        webView.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView,
                request: WebResourceRequest
            ): WebResourceResponse? {
                val url = request.url
                if (url.host == "appassets.androidplatform.net" && url.path == "/assets/index.html") {
                    val cachedBytes = readValidCachedHtml()
                    if (cachedBytes != null) {
                        return WebResourceResponse(
                            "text/html",
                            "UTF-8",
                            200,
                            "OK",
                            mapOf("Cache-Control" to "no-store, no-cache, must-revalidate"),
                            ByteArrayInputStream(cachedBytes)
                        )
                    }
                }
                return assetLoader.shouldInterceptRequest(url)
            }

            override fun shouldOverrideUrlLoading(
                view: WebView,
                request: WebResourceRequest
            ): Boolean {
                val url = request.url
                // 내부 앱 페이지가 아닌 외부 링크(국내 공구사 공식 카탈로그 등)는 외부 브라우저로 열기
                if (url.host != "appassets.androidplatform.net") {
                    try {
                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url.toString())))
                    } catch (_: Exception) {
                        Toast.makeText(this@MainActivity, "외부 링크를 열 수 없습니다.", Toast.LENGTH_SHORT).show()
                    }
                    return true
                }
                return false
            }
        }

        // 뒤로가기 두 번 눌러 종료
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (webView.canGoBack()) {
                    webView.goBack()
                } else {
                    val now = System.currentTimeMillis()
                    if (now - lastBackPressedTime < 2000L) {
                        finish()
                    } else {
                        lastBackPressedTime = now
                        Toast.makeText(this@MainActivity, "한 번 더 누르면 앱이 종료됩니다.", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        })

        if (savedInstanceState == null) {
            webView.loadUrl(APP_URL)
        } else {
            webView.restoreState(savedInstanceState)
        }

        triggerAutoUpdateCheck(force = true)
    }

    override fun onResume() {
        super.onResume()
        triggerAutoUpdateCheck(force = false)
    }

    private fun triggerAutoUpdateCheck(force: Boolean) {
        val now = System.currentTimeMillis()
        if (!force && now - lastUpdateCheckTime < UPDATE_THROTTLE_MS) return
        lastUpdateCheckTime = now

        updateExecutor.execute {
            checkAndUpdateFromGitHub()
        }
    }

    private fun checkAndUpdateFromGitHub() {
        val remoteBytes = fetchLatestRemoteHtml() ?: return
        if (!isValidHtml(remoteBytes)) return

        val currentBytes = readValidCachedHtml() ?: readBundledAssetHtml()
        val remoteHash = sha256(remoteBytes)
        val currentHash = currentBytes?.let { sha256(it) }

        if (remoteHash != currentHash) {
            val saved = saveCachedHtmlAtomically(remoteBytes)
            if (saved && !isDestroyedFlag) {
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        Toast.makeText(
                            this@MainActivity,
                            "최신 버전으로 자동 업데이트되었습니다.",
                            Toast.LENGTH_SHORT
                        ).show()
                        webView.reload()
                    }
                }
            }
        }
    }

    private fun fetchLatestRemoteHtml(): ByteArray? {
        val cacheBuster = System.currentTimeMillis()
        for (baseUrl in REMOTE_HTML_URLS) {
            var conn: HttpURLConnection? = null
            try {
                val url = URL("$baseUrl?t=$cacheBuster")
                conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 5_000
                    readTimeout = 10_000
                    useCaches = false
                    setRequestProperty("Cache-Control", "no-cache")
                    setRequestProperty("Pragma", "no-cache")
                }
                if (conn.responseCode == HttpURLConnection.HTTP_OK) {
                    return conn.inputStream.use { it.readBytes() }
                }
            } catch (_: Exception) {
                // 오프라인이거나 네트워크 오류 시 조용히 무시하고 오프라인 캐시 유지
            } finally {
                conn?.disconnect()
            }
        }
        return null
    }

    private fun isValidHtml(bytes: ByteArray): Boolean {
        if (bytes.size < MIN_VALID_HTML_BYTES) return false
        val text = String(bytes, Charsets.UTF_8)
        return text.contains("<html", ignoreCase = true) && text.contains("</html>", ignoreCase = true)
    }

    private fun readValidCachedHtml(): ByteArray? {
        return try {
            val file = File(filesDir, CACHED_HTML_NAME)
            if (!file.exists()) return null
            val bytes = file.readBytes()
            if (isValidHtml(bytes)) bytes else null
        } catch (_: Exception) {
            null
        }
    }

    private fun readBundledAssetHtml(): ByteArray? {
        return try {
            assets.open("index.html").use { it.readBytes() }
        } catch (_: Exception) {
            null
        }
    }

    private fun saveCachedHtmlAtomically(bytes: ByteArray): Boolean {
        return try {
            val tmpFile = File(filesDir, "$CACHED_HTML_NAME.tmp")
            val targetFile = File(filesDir, CACHED_HTML_NAME)
            tmpFile.writeBytes(bytes)
            if (targetFile.exists()) {
                targetFile.delete()
            }
            tmpFile.renameTo(targetFile)
        } catch (_: Exception) {
            false
        }
    }

    private fun sha256(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        webView.saveState(outState)
    }

    override fun onDestroy() {
        isDestroyedFlag = true
        updateExecutor.shutdownNow()
        webView.destroy()
        super.onDestroy()
    }
}
