package app.handset.store.engine

import app.handset.store.BuildConfig
import java.io.File

/** Installs through `su` on rooted phones, for people who do not use Shizuku. */
object RootShell {
    private val places = listOf("/system/bin/su", "/system/xbin/su", "/sbin/su", "/data/adb/ksu/bin/su", "/data/adb/ap/bin/su", "/debug_ramdisk/su")

    /** Starts the root manager's own question, so only call it when the person asked for root. */
    fun askForAccess(): Boolean = run("id").let { (code, output) -> code == 0 && "uid=0" in output }

    fun install(parts: List<File>): Result<Unit> = runCatching {
        val failure = PmInstaller { argv, input -> run(argv.joinToString(" ") { quoted(it) }, input) }
            .install(parts.map { it.length() }) { parts[it].inputStream() }
        check(failure.isEmpty()) { failure }
    }

    fun run(argv: List<String>): Pair<Int, String> = run(argv.joinToString(" ") { quoted(it) })

    private fun quoted(word: String) = "'" + word.replace("'", "'\\''") + "'"

    private fun run(command: String, input: java.io.InputStream? = null): Pair<Int, String> {
        val su = places.firstOrNull { File(it).exists() } ?: "su"
        return execute(listOf(su, "-c", command), input)
    }
}

/** One command, with [input] piped in. Never throws: a command that cannot start gives -1. */
internal fun execute(argv: List<String>, input: java.io.InputStream? = null): Pair<Int, String> = runCatching {
    val process = ProcessBuilder(argv).redirectErrorStream(true).start()
    process.outputStream.use { sink -> input?.use { it.copyTo(sink) } }
    val output = process.inputStream.bufferedReader().use { it.readText() }.trim()
    process.waitFor() to output
}.getOrElse { -1 to (it.message ?: "Command failed") }

/** Android's `pm` install session, the same for Shizuku and root. */
internal class PmInstaller(private val exec: (List<String>, java.io.InputStream?) -> Pair<Int, String>) {
    /** Empty when it worked, or what `pm` said. */
    fun install(sizes: List<Long>, open: (Int) -> java.io.InputStream): String {
        // Named as the installer, so Android knows later that updates come from here.
        val create = mutableListOf("pm", "install-create", "-r", "-i", BuildConfig.APPLICATION_ID, "-S", sizes.sum().toString())
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) create += listOf("--user", "current")
        val (createCode, createOut) = exec(create, null)
        val session = Regex("""\[(\d+)]""").find(createOut)?.groupValues?.get(1)
            ?: return createOut.ifBlank { "Could not open an install session ($createCode)" }

        var committed = false
        try {
            sizes.forEachIndexed { index, size ->
                val write = listOf("pm", "install-write", "-S", size.toString(), session, "part$index.apk", "-")
                val (code, output) = exec(write, open(index))
                if (code != 0) return output.ifBlank { "Could not stream part $index ($code)" }
            }
            val (code, output) = exec(listOf("pm", "install-commit", session), null)
            committed = code == 0 && "Success" in output
            return if (committed) "" else output.ifBlank { "Install was rejected ($code)" }
        } finally {
            if (!committed) exec(listOf("pm", "install-abandon", session), null)
        }
    }
}
