package app.learnharness.android

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.util.Log
import java.io.File
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.URL
import java.util.UUID
import java.util.zip.ZipInputStream
import kotlin.concurrent.thread

/**
 * Foreground service that owns the embedded Node process (PRD A3).
 * Extracts the server bundle from assets, spawns nativeLibraryDir/libnode.so
 * running the Next standalone server.js, health-checks until HTTP responds.
 */
class NodeService : Service() {

    private var nodeProcess: Process? = null
    @Volatile private var stopping = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        AppLog.init(this)
        AppLog.mark("service onCreate")
        AppLog.log("NodeService onCreate")
        startForeground(NOTIF_ID, buildNotification("Starting LearnHarness server…"))
        thread(name = "lh-node-supervisor") { supervise() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopping = true
            nodeProcess?.destroy()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onDestroy() {
        stopping = true
        nodeProcess?.destroy()
        super.onDestroy()
    }

    private fun supervise() {
        var restarts = 0
        while (!stopping) {
            try {
                runServerOnce()
                if (stopping) break
                restarts++
                if (restarts > MAX_RESTARTS) {
                    fail("Node server exited repeatedly; see logs/node.log")
                    break
                }
                setPhase(ServerState.Phase.STARTING, "Server exited, restarting ($restarts)…")
                Thread.sleep(2000L * restarts)
            } catch (e: Exception) {
                Log.e(TAG, "supervisor error", e)
                fail("Server failed: ${e.message}")
                break
            }
        }
    }

    private fun runServerOnce() {
        val serverDir = ensureBundleExtracted()
        val dataDir = File(filesDir, "data").apply { mkdirs() }
        val authFile = File(filesDir, "auth.json")

        val port = freePort()
        val token = installToken()
        ServerState.port = port
        ServerState.token = token

        val nodeBin = File(applicationInfo.nativeLibraryDir, "libnode.so")
        check(nodeBin.exists()) { "libnode.so missing in ${applicationInfo.nativeLibraryDir}" }
        val serverJs = File(serverDir, "server.js")
        check(serverJs.exists()) { "server.js missing in $serverDir" }

        setPhase(ServerState.Phase.STARTING, "Starting Node server on 127.0.0.1:$port…")
        val pb = ProcessBuilder(nodeBin.absolutePath, serverJs.absolutePath)
        pb.directory(serverDir)
        pb.redirectErrorStream(true)
        // stdout+stderr streamed into AppLog (capped by AppLog rotation);
        // also mirrored to filesDir/logs/node.log via AppLog file on external storage.
        val env = pb.environment()
        env["LH_DATA_DIR"] = dataDir.absolutePath
        env["LH_AUTH_FILE"] = authFile.absolutePath
        env["HOSTNAME"] = "127.0.0.1"
        env["PORT"] = port.toString()
        env["NODE_ENV"] = "production"
        env["LH_ANDROID"] = "1"
        // Loopback token guard is M1 (PRD A4); token is generated/passed now so
        // the shell contract exists. Server does not enforce it yet in spike.
        env["LH_ANDROID_TOKEN"] = token
        env["HOME"] = filesDir.absolutePath
        env["TMPDIR"] = cacheDir.absolutePath
        env["SHELL"] = "/system/bin/sh"
        // Termux Node/OpenSSL have compiled-in prefix paths for CA roots that
        // don't exist in our sandbox; point them at the shipped bundle.
        val caFile = ensureCaBundle()
        if (caFile != null) {
            env["SSL_CERT_FILE"] = caFile.absolutePath
            env["NODE_EXTRA_CA_CERTS"] = caFile.absolutePath
        }
        // So child processes (session-query, STT) can re-exec node if needed.
        env["PATH"] = applicationInfo.nativeLibraryDir + ":/system/bin"

        AppLog.log("spawn: ${nodeBin.absolutePath} ${serverJs.absolutePath} cwd=$serverDir " +
            "env LH_DATA_DIR=$dataDir LH_AUTH_FILE=$authFile HOSTNAME=127.0.0.1 PORT=$port token=<redacted>")
        nodeProcess = pb.start()
        AppLog.log("node spawned port=$port bin=${nodeBin.absolutePath} serverJs=${serverJs.absolutePath}")
        AppLog.mark("node spawned")
        streamNodeOutput(nodeProcess)

        // Health check until HTTP responds or process dies.
        val deadline = System.currentTimeMillis() + BOOT_TIMEOUT_MS
        var attempt = 0
        while (!stopping && System.currentTimeMillis() < deadline) {
            if (nodeProcess?.isAlive != true) {
                AppLog.log("node process died during health check after $attempt attempts")
                break
            }
            attempt++
            val code = httpStatus(port)
            if (attempt == 1 || attempt % 10 == 0 || code in 200..499) {
                AppLog.log("health attempt $attempt -> HTTP $code")
            }
            if (code in 200..499) {
                AppLog.mark("first HTTP $code")
                setPhase(ServerState.Phase.READY, "Ready on 127.0.0.1:$port")
                updateNotification("LearnHarness server running")
                break
            }
            Thread.sleep(500)
        }
        if (ServerState.phase != ServerState.Phase.READY && nodeProcess?.isAlive == true) {
            Log.w(TAG, "boot timeout; leaving process running, UI keeps polling")
        }
        nodeProcess?.waitFor()
        if (!stopping) setPhase(ServerState.Phase.STARTING, "Server process exited")
    }

    private fun ensureBundleExtracted(): File {
        val version = packageManager.getPackageInfo(packageName, 0).versionName ?: "dev"
        val target = File(filesDir, "server/$version")
        val marker = File(target, ".extracted-ok")
        if (marker.exists() && File(target, "server.js").exists()) {
            AppLog.log("bundle already extracted at $target")
            return target
        }

        setPhase(ServerState.Phase.EXTRACTING, "Extracting server bundle…")
        val extractStart = System.currentTimeMillis()
        AppLog.mark("bundle extraction start")
        val tmp = File(filesDir, "server/.tmp-$version")
        tmp.deleteRecursively()
        tmp.mkdirs()
        assets.open("server-bundle.zip").use { input ->
            ZipInputStream(input).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    val out = File(tmp, entry.name)
                    // Zip-slip guard.
                    check(out.canonicalPath.startsWith(tmp.canonicalPath)) {
                        "zip entry escapes target: ${entry.name}"
                    }
                    if (entry.isDirectory) {
                        out.mkdirs()
                    } else {
                        out.parentFile?.mkdirs()
                        out.outputStream().use { zip.copyTo(it) }
                    }
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
            }
        }
        check(File(tmp, "server.js").exists()) { "bundle has no server.js at root" }
        File(tmp, ".extracted-ok").writeText(version)
        target.deleteRecursively()
        check(tmp.renameTo(target)) { "failed to move extracted bundle into place" }
        // Clean older server versions (data dir is separate, never touched).
        File(filesDir, "server").listFiles()?.forEach {
            if (it != target) it.deleteRecursively()
        }
        AppLog.log("bundle extracted to $target in ${System.currentTimeMillis() - extractStart}ms")
        AppLog.mark("bundle extraction end")
        return target
    }

    private fun ensureCaBundle(): File? {
        val target = File(filesDir, "cert.pem")
        if (target.exists() && target.length() > 0) return target
        return try {
            assets.open("cert.pem").use { input ->
                target.outputStream().use { input.copyTo(it) }
            }
            target
        } catch (e: Exception) {
            Log.w(TAG, "no cert.pem asset", e)
            null
        }
    }

    private fun installToken(): String {
        val prefs = getSharedPreferences("lh-shell", Context.MODE_PRIVATE)
        var token = prefs.getString("install-token", null)
        if (token.isNullOrEmpty()) {
            token = UUID.randomUUID().toString()
            prefs.edit().putString("install-token", token).apply()
        }
        return token
    }

    private fun freePort(): Int = ServerSocket(0).use { it.localPort }

    private fun httpStatus(port: Int): Int = try {
        val conn = URL("http://127.0.0.1:$port/").openConnection() as HttpURLConnection
        conn.connectTimeout = 1000
        conn.readTimeout = 2000
        conn.requestMethod = "GET"
        val code = conn.responseCode
        conn.disconnect()
        code
    } catch (e: Exception) {
        -1
    }

    private fun streamNodeOutput(process: Process?) {
        if (process == null) return
        thread(name = "lh-node-output", isDaemon = true) {
            try {
                process.inputStream.bufferedReader().forEachLine { line ->
                    AppLog.log("node: ${line.take(500)}")
                }
            } catch (e: Exception) {
                AppLog.log("node output stream ended: ${e.message}")
            }
            AppLog.log("node process output closed (exit=${try { process.exitValue() } catch (_: Exception) { "?" }})")
        }
    }

    private fun setPhase(phase: ServerState.Phase, message: String) {
        ServerState.phase = phase
        ServerState.message = message
        AppLog.log("phase=$phase $message")
    }

    private fun fail(message: String) {
        setPhase(ServerState.Phase.ERROR, message)
        updateNotification("LearnHarness server error")
    }

    private fun buildNotification(text: String): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "LearnHarness server", NotificationManager.IMPORTANCE_LOW)
        )
        val openIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("LearnHarness")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .build()
    }

    private fun updateNotification(text: String) {
        getSystemService(NotificationManager::class.java).notify(NOTIF_ID, buildNotification(text))
    }

    companion object {
        private const val TAG = "LHNodeService"
        private const val CHANNEL_ID = "lh-server"
        private const val NOTIF_ID = 1001
        private const val MAX_RESTARTS = 5
        private const val BOOT_TIMEOUT_MS = 120_000L
        const val ACTION_STOP = "app.learnharness.android.STOP_SERVER"
    }
}
