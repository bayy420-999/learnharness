package app.learnharness.android

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import androidx.activity.compose.setContent
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat

/**
 * Native Compose shell (Muse-app anatomy, owner order 2026-12-29).
 * NO WEBVIEW (owner hard rule): every screen native Compose.
 */
class MainActivity : ComponentActivity() {

    // SAF data export/import (M1): zip of filesDir/data + auth.json.
    private val exportLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri == null) return@registerForActivityResult
        Thread {
            runCatching {
                contentResolver.openOutputStream(uri)?.use { out ->
                    ZipOutputStream(out).use { zip ->
                        listOf(File(filesDir, "data"), File(filesDir, "auth.json"))
                            .forEach { root -> zipAdd(zip, root, filesDir) }
                    }
                }
                AppLog.log("data export done")
            }.onFailure { AppLog.log("data export fail: ${it.message}") }
        }.start()
    }
    private val importLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@registerForActivityResult
        Thread {
            runCatching {
                contentResolver.openInputStream(uri)?.use { input ->
                    ZipInputStream(input).use { zip ->
                        var e = zip.nextEntry
                        while (e != null) {
                            val target = File(filesDir, e.name).canonicalFile
                            // Zip-slip guard: only data/ + auth.json inside filesDir.
                            if (target.path.startsWith(filesDir.canonicalPath) &&
                                (e.name.startsWith("data/") || e.name == "auth.json")) {
                                if (e.isDirectory) target.mkdirs() else {
                                    target.parentFile?.mkdirs()
                                    target.outputStream().use { zip.copyTo(it) }
                                }
                            }
                            e = zip.nextEntry
                        }
                    }
                }
                AppLog.log("data import done; restart server to apply")
                ContextCompat.startForegroundService(
                    this, Intent(this, NodeService::class.java))
            }.onFailure { AppLog.log("data import fail: ${it.message}") }
        }.start()
    }

    private fun zipAdd(zip: ZipOutputStream, file: File, base: File) {
        if (!file.exists()) return
        if (file.isDirectory) { file.listFiles()?.forEach { zipAdd(zip, it, base) }; return }
        zip.putNextEntry(ZipEntry(file.relativeTo(base).path))
        file.inputStream().use { it.copyTo(zip) }
        zip.closeEntry()
    }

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
                    onExportData = { exportLauncher.launch("learnharness-data.zip") },
                    onImportData = { importLauncher.launch(arrayOf("application/zip")) },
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
