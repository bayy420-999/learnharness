package app.learnharness.android

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat

/**
 * Native Compose shell (Muse-app anatomy, owner order 2026-12-29).
 * NO WEBVIEW (owner hard rule): every screen native Compose.
 */
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppLog.init(this)
        AppLog.mark("activity onCreate (tap)")
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (intent?.getBooleanExtra(EXTRA_EXIT, false) == true) {
            exitApp("notification Exit"); return
        }
        if (intent?.getBooleanExtra(EXTRA_SHARE, false) == true) shareLogs()
        ContextCompat.startForegroundService(this, Intent(this, NodeService::class.java))
        setContent {
            LhTheme {
                NativeApp(
                    onRetryServer = {
                        AppLog.log("retry server requested from UI")
                        ContextCompat.startForegroundService(
                            this, Intent(this, NodeService::class.java))
                    },
                    onShareLogs = { shareLogs() },
                    onExit = { exitApp("native overflow Exit") },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(EXTRA_EXIT, false)) exitApp("notification Exit (onNewIntent)")
        if (intent.getBooleanExtra(EXTRA_SHARE, false)) shareLogs()
    }

    private fun exitApp(why: String) {
        AppLog.log("exitApp: $why")
        startService(Intent(this, NodeService::class.java).setAction(NodeService.ACTION_STOP))
        finishAndRemoveTask()
    }

    private fun shareLogs() {
        val file = AppLog.file()
        AppLog.log("share logs requested file=${file?.absolutePath} size=${file?.length()}")
        if (file == null || !file.exists()) return
        val uri: Uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "LearnHarness log")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(intent, "Share LearnHarness log"))
    }

    companion object {
        const val EXTRA_EXIT = "app.learnharness.android.EXIT"
        const val EXTRA_SHARE = "app.learnharness.android.SHARE_LOGS"
    }
}
