package app.capymusic.android

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import java.io.IOException

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private val appHost = "capymusic.web.app"
    private val appUrl = "https://$appHost/"

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.decorView.setBackgroundColor(Color.parseColor("#120D0A"))
        webView = WebView(this).apply {
            setBackgroundColor(Color.parseColor("#120D0A"))
            setLayerType(View.LAYER_TYPE_HARDWARE, null)
            isVerticalScrollBarEnabled = false
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        setContentView(webView)

        val settings = webView.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.databaseEnabled = true
        settings.mediaPlaybackRequiresUserGesture = false
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        settings.allowFileAccess = true
        settings.allowContentAccess = true
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = true
        settings.cacheMode = if (isOnline()) WebSettings.LOAD_DEFAULT else WebSettings.LOAD_CACHE_ELSE_NETWORK
        settings.userAgentString = "${settings.userAgentString} CapyMusicAndroid/1.0"

        webView.webChromeClient = WebChromeClient()
        webView.webViewClient = object : WebViewClient() {

            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?
            ): WebResourceResponse? {
                val uri = request?.url ?: return null
                if (!uri.host.equals(appHost, ignoreCase = true)) return null
                if (!request.method.equals("GET", ignoreCase = true)) return null

                val path = (uri.path ?: "/").ifEmpty { "/" }
                // Serve static shell assets straight from APK for instant boot & 100% offline support
                val isShellStatic = path.startsWith("/icons/")
                    || path.startsWith("/vendor/")
                    || path.startsWith("/tw.css")
                    || path == "/manifest.json"
                    || path == "/firebase-config.js"

                val isNavigation = path == "/" || path == "/index.html"
                if (isShellStatic || (isNavigation && !isOnline())) {
                    val assetPath = if (isNavigation) "www/index.html" else "www$path"
                    return openBundledAsset(assetPath)
                }
                return super.shouldInterceptRequest(view, request)
            }

            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val uri = request?.url ?: return false
                val host = (uri.host ?: "").lowercase()
                val internal = uri.scheme == "blob"
                    || uri.scheme == "data"
                    || host == appHost
                    || host == "capymusic.firebaseapp.com"
                    || host == "capyfree-122526.web.app"
                    || host == "capyfree-122526.firebaseapp.com"
                    || host.endsWith(".workers.dev")
                    || host.endsWith(".google.com")
                    || host.endsWith(".youtube.com")
                    || host == "youtube.com"
                if (internal) return false
                return try {
                    startActivity(Intent(Intent.ACTION_VIEW, uri))
                    true
                } catch (_: Exception) {
                    false
                }
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                super.onReceivedError(view, request, error)
                if (request?.isForMainFrame == true) {
                    val fallback = openBundledHtmlString()
                    if (fallback != null) {
                        view?.loadDataWithBaseURL(appUrl, fallback, "text/html", "UTF-8", appUrl)
                    }
                }
            }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (webView.canGoBack()) {
                    webView.goBack()
                } else {
                    moveTaskToBack(true)
                }
            }
        })

        startKeepAliveService()
        if (isOnline()) {
            webView.loadUrl(appUrl)
        } else {
            val html = openBundledHtmlString()
            if (html != null) {
                webView.loadDataWithBaseURL(appUrl, html, "text/html", "UTF-8", appUrl)
            } else {
                webView.loadUrl(appUrl)
            }
        }
    }

    private fun startKeepAliveService() {
        try {
            val svc = Intent(this, AudioKeepAliveService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(svc)
            } else {
                startService(svc)
            }
        } catch (_: Exception) {
        }
    }

    private fun isOnline(): Boolean {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun openBundledHtmlString(): String? {
        return try {
            assets.open("www/index.html").bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (_: IOException) {
            null
        }
    }

    private fun openBundledAsset(assetPath: String): WebResourceResponse? {
        return try {
            val stream = assets.open(assetPath)
            val mime = when {
                assetPath.endsWith(".html") -> "text/html"
                assetPath.endsWith(".css") -> "text/css"
                assetPath.endsWith(".js") -> "application/javascript"
                assetPath.endsWith(".json") -> "application/json"
                assetPath.endsWith(".png") -> "image/png"
                assetPath.endsWith(".webp") -> "image/webp"
                assetPath.endsWith(".svg") -> "image/svg+xml"
                else -> "application/octet-stream"
            }
            val headers = mapOf(
                "Cache-Control" to "no-cache",
                "Access-Control-Allow-Origin" to "*"
            )
            WebResourceResponse(mime, "UTF-8", 200, "OK", headers, stream)
        } catch (_: IOException) {
            null
        }
    }

    override fun onResume() {
        super.onResume()
        webView.onResume()
        webView.resumeTimers()
    }

    override fun onDestroy() {
        try {
            stopService(Intent(this, AudioKeepAliveService::class.java))
        } catch (_: Exception) {
        }
        webView.destroy()
        super.onDestroy()
    }
}
