package app.handset.store.engine

import android.os.ParcelFileDescriptor
import kotlin.system.exitProcess

/** Runs in a Shizuku user service process (shell or root uid). Only this app holds its binder. */
class PrivilegedShellService : IPrivilegedShell.Stub() {

    override fun destroy() {
        exitProcess(0)
    }

    override fun run(argv: Array<String>): String {
        val (code, output) = execute(argv.toList())
        return "$code\n$output"
    }

    override fun install(apks: Array<ParcelFileDescriptor>, sizes: LongArray): String =
        PmInstaller(::execute).install(sizes.toList()) { ParcelFileDescriptor.AutoCloseInputStream(apks[it]) }
}
