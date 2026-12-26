package app.handset.store.engine

import android.os.Build
import android.os.ParcelFileDescriptor
import kotlin.system.exitProcess

/** Runs in a Shizuku user service process (shell or root uid). Only this app holds its binder. */
class PrivilegedShellService : IPrivilegedShell.Stub() {

    override fun destroy() {
        exitProcess(0)
    }

    override fun run(argv: Array<String>): String {
        val (code, output) = exec(argv.toList())
        return "$code\n$output"
    }

    override fun install(apks: Array<ParcelFileDescriptor>, sizes: LongArray): String {
        val create = mutableListOf("pm", "install-create", "-r", "-S", sizes.sum().toString())
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) create += listOf("--user", "current")
        val (createCode, createOut) = exec(create)
        val session = Regex("""\[(\d+)]""").find(createOut)?.groupValues?.get(1)
            ?: return createOut.ifBlank { "Could not open an install session ($createCode)" }

        var committed = false
        try {
            apks.forEachIndexed { index, apk ->
                val write = listOf("pm", "install-write", "-S", sizes[index].toString(), session, "part$index.apk", "-")
                val (code, output) = exec(write, apk)
                if (code != 0) return output.ifBlank { "Could not stream part $index ($code)" }
            }
            val (code, output) = exec(listOf("pm", "install-commit", session))
            committed = code == 0 && "Success" in output
            return if (committed) "" else output.ifBlank { "Install was rejected ($code)" }
        } finally {
            if (!committed) exec(listOf("pm", "install-abandon", session))
        }
    }

    private fun exec(argv: List<String>, input: ParcelFileDescriptor? = null): Pair<Int, String> =
        runCatching {
            val process = ProcessBuilder(argv).redirectErrorStream(true).start()
            process.outputStream.use { sink ->
                if (input != null) ParcelFileDescriptor.AutoCloseInputStream(input).use { it.copyTo(sink) }
            }
            val output = process.inputStream.bufferedReader().use { it.readText() }.trim()
            process.waitFor() to output
        }.getOrElse { -1 to (it.message ?: "Command failed") }
}
