package app.learnharness.android

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Persistent on-device log for spike debugging (user will share this file).
 * Path: getExternalFilesDir(null)/logs/learnharness.log
 *   = /storage/emulated/0/Android/data/app.learnharness.android/files/logs/learnharness.log
 * Rotates at 2 MB (keeps one .1 backup). NEVER log secrets: no token, no keys.
 */
object AppLog {
    private const val TAG = "LHAppLog"
    private const val MAX_BYTES = 2L * 1024 * 1024
    private val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)

    @Volatile private var logFile: File? = null
    @Volatile private var appStartMs: Long = System.currentTimeMillis()

    @Synchronized
    fun init(context: Context) {
        if (logFile != null) return
        appStartMs = System.currentTimeMillis()
        val base = context.getExternalFilesDir(null) ?: context.filesDir
        val dir = File(base, "logs").apply { mkdirs() }
        logFile = File(dir, "learnharness.log")
        installCrashHandler()
        writeHeader(context)
    }

    fun file(): File? = logFile

    private fun writeHeader(context: Context) {
        val am = context.getSystemService(ActivityManager::class.java)
        val mem = ActivityManager.MemoryInfo().also { am?.getMemoryInfo(it) }
        val pkg = try {
            context.packageManager.getPackageInfo(context.packageName, 0)
        } catch (e: Exception) { null }
        log("=== LearnHarness Android spike log ===")
        log("device: ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE})")
        log("android: ${Build.VERSION.RELEASE} API ${Build.VERSION.SDK_INT}")
        log("abis: ${Build.SUPPORTED_ABIS.joinToString(",")}")
        log("totalRamMB: ${mem.totalMem / (1024 * 1024)} availRamMB: ${mem.availMem / (1024 * 1024)}")
        log("app: ${context.packageName} version=${pkg?.versionName} code=${pkg?.longVersionCode}")
        log("nativeLibraryDir: ${context.applicationInfo.nativeLibraryDir}")
        log("filesDir: ${context.filesDir}")
        log("logFile: ${logFile?.absolutePath}")
    }

    @Synchronized
    fun log(message: String) {
        val line = "${fmt.format(Date())} [+${System.currentTimeMillis() - appStartMs}ms] $message"
        Log.i(TAG, message)
        try {
            val f = logFile ?: return
            if (f.exists() && f.length() > MAX_BYTES) {
                val backup = File(f.parentFile, "learnharness.log.1")
                backup.delete()
                f.renameTo(backup)
            }
            f.appendText(line + "\n")
        } catch (e: Exception) {
            Log.w(TAG, "log write failed", e)
        }
    }

    /** Timing mark relative to app start, for cold-start breakdown. */
    fun mark(label: String) = log("TIMING $label at +${System.currentTimeMillis() - appStartMs}ms")

    private fun installCrashHandler() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                log("CRASH thread=${thread.name}: ${error.stackTraceToString().take(4000)}")
            } catch (_: Exception) { }
            previous?.uncaughtException(thread, error)
        }
    }
}
