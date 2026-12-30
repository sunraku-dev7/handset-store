package app.handset.store.engine

import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.ParcelFileDescriptor
import app.handset.store.BuildConfig
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import rikka.shizuku.Shizuku
import java.io.File

/** Privileged install and shell access through a Shizuku user service. */
object ShizukuBridge {
    private const val PERMISSION_REQUEST = 7311
    private const val BIND_TIMEOUT_MS = 10_000L
    private const val HANDOVER_MS = 2_000L

    // One call at a time.
    private val gate = Mutex()

    data class ShellResult(val exitCode: Int, val output: String) {
        val ok: Boolean get() = exitCode == 0
    }

    fun isAvailable(): Boolean = runCatching { Shizuku.pingBinder() }.getOrDefault(false)

    fun hasPermission(): Boolean = runCatching {
        isAvailable() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    suspend fun requestPermission(): Boolean {
        if (hasPermission()) return true
        if (!isAvailable()) return false
        val answer = CompletableDeferred<Boolean>()
        val listener = Shizuku.OnRequestPermissionResultListener { code, result ->
            if (code == PERMISSION_REQUEST) answer.complete(result == PackageManager.PERMISSION_GRANTED)
        }
        return try {
            Shizuku.addRequestPermissionResultListener(listener)
            Shizuku.requestPermission(PERMISSION_REQUEST)
            answer.await()
        } catch (e: IllegalStateException) {
            false
        } finally {
            Shizuku.removeRequestPermissionResultListener(listener)
        }
    }

    suspend fun install(context: Context, parts: List<File>): Result<Unit> = runCatching {
        require(parts.isNotEmpty()) { "No APK files to install" }
        withService(context) { service ->
            val handles = parts.map { ParcelFileDescriptor.open(it, ParcelFileDescriptor.MODE_READ_ONLY) }
            try {
                val failure = service.install(handles.toTypedArray(), parts.map { it.length() }.toLongArray())
                check(failure.isEmpty()) { failure }
            } finally {
                handles.forEach { runCatching { it.close() } }
            }
        }
    }

    suspend fun run(context: Context, vararg argv: String): Result<ShellResult> = runCatching {
        withService(context) { service ->
            val reply = service.run(arrayOf(*argv))
            ShellResult(
                exitCode = reply.substringBefore('\n').toIntOrNull() ?: -1,
                output = reply.substringAfter('\n', ""),
            )
        }
    }

    /** Like [hasPermission], but gives Shizuku a moment: it hands itself over shortly after the app starts. */
    suspend fun ready(): Boolean {
        withTimeoutOrNull(HANDOVER_MS) { while (!isAvailable()) delay(100) }
        return hasPermission()
    }

    // Kept between calls. Closing it after each one made the next install wait on a service that was just
    // shutting down, and that install then fell back to Android's own question.
    @Volatile
    private var service: IPrivilegedShell? = null

    private suspend fun <T> withService(context: Context, block: (IPrivilegedShell) -> T): T =
        withContext(Dispatchers.IO) {
            check(ready()) { "Shizuku permission not granted" }
            gate.withLock {
                val open = service?.takeIf { it.asBinder().pingBinder() }
                    // Once more, for when Shizuku itself was restarted and the first try reached the old one.
                    ?: runCatching { connect(context) }.getOrElse { if (it is CancellationException && it !is TimeoutCancellationException) throw it else connect(context) }
                service = open
                block(open)
            }
        }

    /** Shizuku stops the service when this app's process ends. */
    private suspend fun connect(context: Context): IPrivilegedShell {
        val connected = CompletableDeferred<IPrivilegedShell>()
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                connected.complete(IPrivilegedShell.Stub.asInterface(binder))
            }

            override fun onServiceDisconnected(name: ComponentName) {
                service = null
                connected.completeExceptionally(IllegalStateException("Shizuku service stopped"))
            }
        }
        val args = Shizuku.UserServiceArgs(ComponentName(context.packageName, PrivilegedShellService::class.java.name))
            .daemon(false)
            .processNameSuffix("shell")
            .debuggable(BuildConfig.DEBUG)
            .version(BuildConfig.VERSION_CODE)
        return try {
            Shizuku.bindUserService(args, connection)
            withTimeout(BIND_TIMEOUT_MS) { connected.await() }
        } catch (failed: Exception) {
            // Forgets this connection, so the next try starts with a new one.
            runCatching { Shizuku.unbindUserService(args, connection, false) }
            throw failed
        }
    }
}
