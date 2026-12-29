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
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.spec.GCMParameterSpec
import java.util.zip.ZipInputStream
import kotlin.concurrent.thread

/**
 * Foreground service that owns the embedded Bun process (PRD A3; runtime
 * switched Node -> Bun 1.5.0 in v1 at owner request).
 * Extracts the server bundle from assets, spawns nativeLibraryDir/libbun.so
 * running the Next standalone server.js, health-checks until HTTP responds.
 * Class name kept from the spike to avoid manifest churn.
 */
class NodeService : Service() {

    private var nodeProcess: Process? = null
    @Volatile private var currentPort = 0
    @Volatile private var stopping = false
    @Volatile private var supervisorRunning = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        AppLog.init(this)
        AppLog.mark("service onCreate")
        AppLog.log("NodeService onCreate")
        startForeground(NOTIF_ID, buildNotification("Starting LearnHarness server…"))
        startSupervisor()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        AppLog.log("service onStartCommand action=${intent?.action} flags=$flags startId=$startId " +
            "phase=${ServerState.phase} port=${ServerState.port} processAlive=${nodeProcess?.isAlive}")
        if (intent?.action == ACTION_STOP) {
            // Explicit Exit (Termux-style): kill runtime, verify the port
            // is actually freed, then stop the service for real.
            stopping = true
            AppLog.log("explicit exit requested; killing Bun and releasing port $currentPort")
            killProcess("ACTION_STOP")
            verifyPortReleased(currentPort)
            ServerState.phase = ServerState.Phase.STARTING
            ServerState.message = "Stopped"
            ServerState.port = 0
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        // Reopening reuses the live server; Retry after ERROR restarts
        // the supervisor (it exits after MAX_RESTARTS / fatal failure).
        if (!supervisorRunning && nodeProcess?.isAlive != true) {
            stopping = false
            AppLog.log("supervisor not running; restarting on start command")
            startSupervisor()
        }
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Logged so the owner's log shows whether MIUI swiped/killed us
        // between opens. START_STICKY + foreground: keep running.
        AppLog.log("service onTaskRemoved (app task swiped away; server keeps running)")
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        AppLog.log("service onDestroy (system or stopSelf; killing Bun process)")
        stopping = true
        killProcess("onDestroy")
        super.onDestroy()
    }

    private fun killProcess(why: String) {
        val proc = nodeProcess ?: run {
            AppLog.log("killProcess($why): no process")
            return
        }
        if (!proc.isAlive) {
            AppLog.log("killProcess($why): already exited code=${runCatching { proc.exitValue() }.getOrNull()}")
            return
        }
        proc.destroy()
        val exited = runCatching {
            proc.waitFor(KILL_TIMEOUT_MS, java.util.concurrent.TimeUnit.MILLISECONDS)
        }.getOrDefault(false)
        if (!exited && proc.isAlive) {
            AppLog.log("killProcess($why): destroy timed out after ${KILL_TIMEOUT_MS}ms, destroyForcibly")
            proc.destroyForcibly()
            runCatching { proc.waitFor(KILL_TIMEOUT_MS, java.util.concurrent.TimeUnit.MILLISECONDS) }
        }
        AppLog.log("killProcess($why): exit code=${runCatching { proc.exitValue() }.getOrNull()}")
    }

    private fun startSupervisor() {
        if (supervisorRunning) return
        supervisorRunning = true
        thread(name = "lh-node-supervisor") {
            try { supervise() } finally { supervisorRunning = false }
        }
    }

    private fun supervise() {
        var restarts = 0
        while (!stopping) {
            try {
                runServerOnce()
                if (stopping) break
                restarts++
                if (restarts > MAX_RESTARTS) {
                    fail("Bun server exited repeatedly; see log")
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

        val port = stablePort()
        currentPort = port
        val token = installToken()
        // Loopback guard (M1): reuse OG desktop capability gate
        // (src/server/desktop-access.ts) — API requires
        // x-learnharness-desktop == LH_DESKTOP_API_SECRET (>=64 chars).
        // Other apps on loopback without the secret get 403.
        val secret = MessageDigest.getInstance("SHA-256")
            .digest(token.toByteArray()).joinToString("") { "%02x".format(it) }
        ServerState.port = port
        ServerState.token = secret

        val nodeBin = File(applicationInfo.nativeLibraryDir, "libbun.so")
        check(nodeBin.exists()) { "libbun.so missing in ${applicationInfo.nativeLibraryDir}" }
        val serverJs = File(serverDir, "server.js")
        check(serverJs.exists()) { "server.js missing in $serverDir" }

        setPhase(ServerState.Phase.STARTING, "Starting Bun server on 127.0.0.1:$port…")
        val pb = ProcessBuilder(nodeBin.absolutePath, "run", serverJs.absolutePath)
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
        env["LH_ANDROID_TOKEN"] = secret
        env["LH_DESKTOP_SERVER"] = "1"
        env["LH_DESKTOP_API_SECRET"] = secret
        // x86_64 emulator + arm64 ndk_translation: Bun/JSC JIT emits
        // instructions the translator SIGILLs on (~0.2s after listen,
        // Revyl Pixel 7 verified 2026-12-29). Interpreter-only there;
        // real arm64 hardware keeps JIT.
        val abis = android.os.Build.SUPPORTED_ABIS.joinToString(",")
        AppLog.log("supported ABIs: $abis")
        if (android.os.Build.SUPPORTED_ABIS.firstOrNull()?.startsWith("x86") == true) {
            env["JSC_useJIT"] = "0"
            env["BUN_JSC_useJIT"] = "0"
            env["JSC_useDFGJIT"] = "0"
            env["JSC_useFTLJIT"] = "0"
            AppLog.log("x86 primary ABI: JSC JIT disabled for Bun")
        }
        env["HOME"] = filesDir.absolutePath
        env["TMPDIR"] = cacheDir.absolutePath
        env["SHELL"] = "/system/bin/sh"
        // Termux builds have compiled-in prefix paths for CA roots that
        // don't exist in our sandbox; point them at the shipped bundle.
        val caFile = ensureCaBundle()
        if (caFile != null) {
            env["SSL_CERT_FILE"] = caFile.absolutePath
            env["NODE_EXTRA_CA_CERTS"] = caFile.absolutePath
            env["BUN_CONFIG_CAFILE"] = caFile.absolutePath
        }
        // So child processes can re-exec the runtime if needed.
        env["PATH"] = applicationInfo.nativeLibraryDir + ":/system/bin"

        AppLog.log("spawn: ${nodeBin.absolutePath} run ${serverJs.absolutePath} cwd=$serverDir " +
            "env LH_DATA_DIR=$dataDir LH_AUTH_FILE=$authFile HOSTNAME=127.0.0.1 PORT=$port token=<redacted>")
        nodeProcess = pb.start()
        AppLog.log("bun spawned port=$port bin=${nodeBin.absolutePath} serverJs=${serverJs.absolutePath}")
        AppLog.mark("bun spawned")
        streamNodeOutput(nodeProcess)

        // Health check until HTTP responds or process dies.
        val deadline = System.currentTimeMillis() + BOOT_TIMEOUT_MS
        var attempt = 0
        var consecutiveOk = 0
        while (!stopping && System.currentTimeMillis() < deadline) {
            if (nodeProcess?.isAlive != true) {
                AppLog.log("bun process died during health check after $attempt attempts")
                break
            }
            attempt++
            val code = httpStatus(port)
            if (attempt <= 20 || attempt % 10 == 0 || code in 200..499) {
                AppLog.log("health attempt $attempt -> HTTP $code")
            }
            // Sustained health only: Bun under arm64 translation listened
            // briefly then SIGILLed; a single 200 flipped UI to READY on a
            // dead server. Require 3 consecutive OK + process alive.
            consecutiveOk = if (code == 200) consecutiveOk + 1 else 0
            if (consecutiveOk >= 3 && nodeProcess?.isAlive == true) {
                AppLog.mark("first HTTP $code")
                setPhase(ServerState.Phase.READY, "Ready on 127.0.0.1:$port")
                logRss("at READY")
                startRssSampler()
                updateNotification("LearnHarness server running on 127.0.0.1:$port")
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

    /** Sample Bun RSS from /proc so the owner's log carries real on-device
     *  RAM (vs the Node M0 baseline). Process.pid() is Java 9+; Android's
     *  Process has no public pid accessor pre-API 31 via reflection-free API,
     *  so find our child by scanning /proc for the libbun.so cmdline. */
    @Volatile private var rssSamplerStarted = false
    private fun startRssSampler() {
        if (rssSamplerStarted) return
        rssSamplerStarted = true
        thread(name = "lh-rss-sampler", isDaemon = true) {
            while (!stopping) {
                Thread.sleep(60_000)
                if (!stopping && nodeProcess?.isAlive == true) logRss("periodic 60s")
            }
        }
    }

    private fun bunPid(): Int? {
        val procDir = File("/proc")
        val entries = procDir.listFiles() ?: return null
        for (entry in entries) {
            val pid = entry.name.toIntOrNull() ?: continue
            try {
                val cmdline = File(entry, "cmdline").readBytes()
                    .toString(Charsets.UTF_8).replace('\u0000', ' ')
                if (cmdline.contains("libbun.so")) return pid
            } catch (_: Exception) { }
        }
        return null
    }

    private fun logRss(when_: String) {
        val pid = bunPid()
        if (pid == null) {
            AppLog.log("RSS $when_: bun pid not found in /proc")
            return
        }
        try {
            val status = File("/proc/$pid/status").readLines()
            val rss = status.firstOrNull { it.startsWith("VmRSS:") }?.trim()
            val hwm = status.firstOrNull { it.startsWith("VmHWM:") }?.trim()
            AppLog.log("RSS $when_: pid=$pid $rss $hwm")
        } catch (e: Exception) {
            AppLog.log("RSS $when_: read failed ${e.message}")
        }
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

    /** Install token encrypted at rest with an AndroidKeyStore AES-GCM key
     *  (M1). Legacy plaintext token migrates on first read. */
    private fun installToken(): String {
        val prefs = getSharedPreferences("lh-shell", Context.MODE_PRIVATE)
        prefs.getString("install-token-enc", null)?.let { enc ->
            runCatching { return keystoreDecrypt(enc) }
                .onFailure { AppLog.log("token decrypt fail, regenerating: ${it.message}") }
        }
        var token = prefs.getString("install-token", null)
        if (token.isNullOrEmpty()) token = UUID.randomUUID().toString() + UUID.randomUUID()
        runCatching {
            prefs.edit().putString("install-token-enc", keystoreEncrypt(token))
                .remove("install-token").apply()
        }.onFailure {
            AppLog.log("keystore encrypt fail, plaintext fallback: ${it.message}")
            prefs.edit().putString("install-token", token).apply()
        }
        return token
    }

    private fun keystoreKey(): javax.crypto.SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry("lh-shell-key", null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(KeyGenParameterSpec.Builder("lh-shell-key",
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256).build())
        return gen.generateKey()
    }

    private fun keystoreEncrypt(plain: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, keystoreKey())
        val ct = cipher.doFinal(plain.toByteArray())
        return Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + ":" +
            Base64.encodeToString(ct, Base64.NO_WRAP)
    }

    private fun keystoreDecrypt(enc: String): String {
        val (ivB64, ctB64) = enc.split(":", limit = 2)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, keystoreKey(),
            GCMParameterSpec(128, Base64.decode(ivB64, Base64.NO_WRAP)))
        return String(cipher.doFinal(Base64.decode(ctB64, Base64.NO_WRAP)))
    }

    /**
     * Stable fixed port (Termux-style lifecycle, owner spec): the WebView
     * origin 127.0.0.1:PORT — and therefore localStorage/cookies/UI state —
     * must survive restarts. Random port per start (spike) reset origin
     * state every cold start. Prefer 43117; if taken by something else,
     * walk up a few ports, then random; log why. Reopening while this
     * service is alive never reaches here (supervise runs once), so a taken
     * port at spawn time is never our own live server.
     */
    private fun stablePort(): Int {
        for (candidate in DEFAULT_PORT..DEFAULT_PORT + 10) {
            try {
                ServerSocket(candidate).use { }
                if (candidate != DEFAULT_PORT) {
                    AppLog.log("stable port $DEFAULT_PORT taken; using $candidate")
                } else {
                    AppLog.log("stable port $candidate")
                }
                return candidate
            } catch (e: Exception) {
                AppLog.log("port $candidate unavailable: ${e.message}")
            }
        }
        val fallback = ServerSocket(0).use { it.localPort }
        AppLog.log("stable port range exhausted; random fallback $fallback (origin state will reset)")
        return fallback
    }

    private fun verifyPortReleased(port: Int) {
        if (port <= 0) return
        repeat(10) { i ->
            try {
                ServerSocket(port).use { }
                AppLog.log("port $port released (verified bindable after exit, try ${i + 1})")
                return
            } catch (e: Exception) {
                Thread.sleep(300)
            }
        }
        AppLog.log("WARNING port $port still bound 3s after exit kill")
    }
    // Cheap API route, not "/": first homepage render compiles the route
    // (35.8s on owner's Helio G85 in M0) and must not gate READY. The
    // WebView splash stays until the page itself finishes loading.
    private fun httpStatus(port: Int): Int = try {
        val conn = URL("http://127.0.0.1:$port/api/settings").openConnection(java.net.Proxy.NO_PROXY) as HttpURLConnection
        conn.setRequestProperty("X-LH-Android-Token", ServerState.token)
        conn.setRequestProperty("x-learnharness-desktop", ServerState.token)
        conn.setRequestProperty("Origin", "http://127.0.0.1:$port")
        conn.connectTimeout = 500
        conn.readTimeout = 1000
        conn.requestMethod = "GET"
        val code = conn.responseCode
        if (code !in 200..299) AppLog.log("health body: " +
            conn.errorStream?.bufferedReader()?.readText()?.take(200))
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
                    AppLog.log("bun: ${line.take(500)}")
                }
            } catch (e: Exception) {
                AppLog.log("bun output stream ended: ${e.message}")
            }
            AppLog.log("bun process output closed (exit=${try { process.exitValue() } catch (_: Exception) { "?" }})")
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
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val exitIntent = PendingIntent.getActivity(
            this, 1,
            Intent(this, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_EXIT, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val shareIntent = PendingIntent.getActivity(
            this, 2,
            Intent(this, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_SHARE, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("LearnHarness")
            .setContentText(text)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Open", openIntent).build())
            .addAction(Notification.Action.Builder(null, "Share logs", shareIntent).build())
            .addAction(Notification.Action.Builder(null, "Exit", exitIntent).build())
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
        private const val DEFAULT_PORT = 43117
        private const val KILL_TIMEOUT_MS = 3000L
    }
}
