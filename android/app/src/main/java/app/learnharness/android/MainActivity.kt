package app.learnharness.android

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.content.Intent as ShareIntent
import android.net.Uri
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.widget.Button
import androidx.core.content.FileProvider
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat

/**
 * Spike shell: start NodeService, show real server state, load WebView
 * to the on-device server once it answers HTTP. No mock UI.
 */
class MainActivity : Activity() {

    private lateinit var webView: WebView
    private lateinit var statusView: TextView
    private lateinit var splashActions: LinearLayout
    private val handler = Handler(Looper.getMainLooper())
    private var loadedPort = 0

    private val poll = object : Runnable {
        override fun run() {
            val phase = ServerState.phase
            val port = ServerState.port
            when {
                phase == ServerState.Phase.READY && port > 0 && loadedPort != port -> {
                    loadedPort = port
                    // Splash stays on top until onPageFinished: READY now
                    // means the API answers, first page render may lag.
                    statusView.text = "LearnHarness\n\nLoading UI…"
                    webView.visibility = View.VISIBLE
                    webView.loadUrl(
                        "http://127.0.0.1:$port/",
                        mapOf("X-LH-Android-Token" to ServerState.token)
                    )
                }
                phase == ServerState.Phase.ERROR -> {
                    statusView.text = "LearnHarness server error\n\n${ServerState.message}\n\n" +
                        "Log: files/logs/node.log (app-private storage)"
                }
                loadedPort == 0 -> {
                    statusView.text = "LearnHarness\n\n${ServerState.message.ifEmpty { "Starting…" }}"
                }
            }
            handler.postDelayed(this, 500)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppLog.init(this)
        AppLog.mark("activity onCreate (tap)")
        AppLog.log("MainActivity onCreate")

        val root = FrameLayout(this)
        statusView = TextView(this).apply {
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.rgb(18, 18, 20))
            textSize = 16f
            setPadding(48, 48, 48, 48)
            text = "LearnHarness\n\nStarting…"
        }
        webView = WebView(this).apply {
            visibility = View.GONE
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.databaseEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            settings.cacheMode = WebSettings.LOAD_DEFAULT
            // Mobile scaling: honor the page viewport meta at device width,
            // no desktop overview zoom-out. Layout pass is in globals.css
            // under the <=768px breakpoint.
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = false
            settings.textZoom = 100
            settings.setSupportZoom(false)
            settings.builtInZoomControls = false
            webViewClient = object : WebViewClient() {
                override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                    AppLog.log("webview page started: $url")
                }
                override fun onPageFinished(view: WebView?, url: String?) {
                    AppLog.log("webview page finished: $url")
                    AppLog.mark("page load finished")
                    statusView.visibility = View.GONE
                    splashActions.visibility = View.GONE
                }
                override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
                    AppLog.log("webview error url=${request?.url} code=${error?.errorCode} desc=${error?.description}")
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onConsoleMessage(message: ConsoleMessage?): Boolean {
                    AppLog.log("webview console [${message?.messageLevel()}] ${message?.message()?.take(500)} (${message?.sourceId()}:${message?.lineNumber()})")
                    return true
                }
            }
        }
        root.addView(webView, FrameLayout.LayoutParams(-1, -1))
        root.addView(statusView, FrameLayout.LayoutParams(-1, -1))
        // Exit / Share logs live ONLY on the splash+error screen (hidden
        // once the UI loads — persistent overlays covered the composer).
        // While running they are notification actions: Open/Share logs/Exit.
        splashActions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            addView(Button(this@MainActivity).apply {
                text = "Share logs"; textSize = 13f
                setOnClickListener { shareLogs() }
            })
            addView(Button(this@MainActivity).apply {
                text = "Exit"; textSize = 13f
                setOnClickListener { exitApp("splash Exit button") }
            })
        }
        root.addView(splashActions, FrameLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.BOTTOM
            setMargins(24, 0, 24, 48)
        })
        setContentView(root)

        if (intent?.getBooleanExtra(EXTRA_EXIT, false) == true) {
            exitApp("notification Exit")
            return
        }
        if (intent?.getBooleanExtra(EXTRA_SHARE, false) == true) shareLogs()
        ContextCompat.startForegroundService(this, Intent(this, NodeService::class.java))
        handler.post(poll)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(EXTRA_EXIT, false)) exitApp("notification Exit (onNewIntent)")
        if (intent.getBooleanExtra(EXTRA_SHARE, false)) shareLogs()
    }

    /** Explicit exit: stop service (kills Bun, frees port), finish activity. */
    private fun exitApp(why: String) {
        AppLog.log("exitApp: $why")
        startService(
            Intent(this, NodeService::class.java).setAction(NodeService.ACTION_STOP)
        )
        finishAndRemoveTask()
    }

    private fun shareLogs() {
        val file = AppLog.file()
        AppLog.log("share logs requested file=${file?.absolutePath} size=${file?.length()}")
        if (file == null || !file.exists()) return
        val uri: Uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
        val intent = ShareIntent(ShareIntent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(ShareIntent.EXTRA_STREAM, uri)
            putExtra(ShareIntent.EXTRA_SUBJECT, "LearnHarness log")
            addFlags(ShareIntent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(ShareIntent.createChooser(intent, "Share LearnHarness log"))
    }

    override fun onDestroy() {
        handler.removeCallbacks(poll)
        super.onDestroy()
    }

    companion object {
        const val EXTRA_EXIT = "app.learnharness.android.EXIT"
        const val EXTRA_SHARE = "app.learnharness.android.SHARE_LOGS"
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (webView.visibility == View.VISIBLE && webView.canGoBack()) {
            webView.goBack()
        } else {
            @Suppress("DEPRECATION")
            super.onBackPressed()
        }
    }
}
