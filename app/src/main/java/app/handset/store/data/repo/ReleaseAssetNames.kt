package app.handset.store.data.repo

/** File-name rules shared with `catalog-pipeline/build_catalog.py`. Keep the two in step. */
object ReleaseAssetNames {
    private val liteToken = Regex("""(?:^|[-_.])lite(?:[-_.]|$)""")
    private val taggedVersion = Regex("""(?:^|[-_.])[vV](\d+(?:(?:\.|build)\d+)+)""")
    private val dottedNumber = Regex("""\d+(?:(?:\.|build)\d+)+""")
    private val versionSeparator = Regex("""\.|build""")

    fun isBlankKeyword(keyword: String): Boolean = keyword.trim().lowercase() in setOf("", "apk", ".apk")

    fun matches(assetName: String, keyword: String): Boolean {
        if (isBlankKeyword(keyword)) return true
        val name = assetName.lowercase()
        val wanted = keyword.trim().lowercase()
        if ("lite" !in wanted && liteToken.containsMatchIn(name)) return false
        if (name.startsWith(wanted)) return true
        val stem = wanted.trimEnd('-', '_')
        val plain = stem.filter { it in 'a'..'z' || it in '0'..'9' }
        if (plain.length >= 4) {
            val plainName = name.filter { it in 'a'..'z' || it in '0'..'9' }
            if ("lite" !in plain && "${plain}lite" in plainName) return false
            return wanted in name || plain in plainName
        }
        if (stem.isNotEmpty()) {
            return Regex("""(?:^|[-_.])${Regex.escape(stem)}(?:[-_.]|$)""").containsMatchIn(name)
        }
        return wanted in name
    }

    /** Version numbers found in an asset name, empty when there is none. */
    fun version(assetName: String): List<Long> {
        val stem = assetName.substringBeforeLast('.')
        val text = taggedVersion.find(stem)?.groupValues?.get(1) ?: dottedNumber.find(stem)?.value
        return text?.split(versionSeparator)?.map { it.toLongOrNull() ?: 0L }.orEmpty()
    }

    private val x64 = Regex("""x86[-_.]?64|x64(?![0-9])|amd64""")
    private val arm64 = Regex("""arm[-_]?64|aarch[-_]?64|v8a|(?<![a-z0-9])arm[-_]?v8(?![0-9])|64-?bit""")
    private val arm32 = Regex("""armeabi|v7a|armv7|arm7|arm32|32-?bit""")
    private val linuxPackage = Regex("""[-_](linux|openwrt)[-_]|musl\.""")
    private val plainArm = Regex("""(?<![a-z0-9])(mono)?arm(?![a-z0-9])""")
    private val x86 = Regex("""x86|(?<![a-z0-9])i[36]86""")

    /** Alpine and OpenWrt packages end in .apk too, and no phone can install them. */
    fun isLinuxPackage(assetName: String): Boolean = linuxPackage.containsMatchIn(assetName.lowercase())

    private val special = Regex("""(?<![a-z])wear|automotive|(?<![a-z])(android)?tv(?![a-z])|test-?key|google[-_]?play|play-?store""")

    /** Builds for watches, TVs and cars, with a test key, or signed by Google Play. A plain file beats them. */
    fun isSpecial(assetName: String): Boolean = special.containsMatchIn(assetName.lowercase())

    private val tv = Regex("""(?<![a-z])(android)?tv(?![a-z])""")

    fun isForTv(assetName: String): Boolean = tv.containsMatchIn(assetName.lowercase())

    /** The processors a file is named for, as Android calls them. Empty when the name says nothing. */
    fun cpus(assetName: String): Set<String> {
        val name = assetName.lowercase()
        return buildSet {
            if (arm64.containsMatchIn(name)) add("arm64-v8a")
            if (arm32.containsMatchIn(name) || (isEmpty() && plainArm.containsMatchIn(name))) add("armeabi-v7a")
            if (x64.containsMatchIn(name)) add("x86_64")
            if (x86.containsMatchIn(name.replace(x64, " "))) add("x86")
            if ("riscv" in name) add("riscv64")
        }
    }

    val newerFirst: Comparator<List<Long>> = Comparator { a, b ->
        (0 until maxOf(a.size, b.size))
            .map { (b.getOrElse(it) { 0L }).compareTo(a.getOrElse(it) { 0L }) }
            .firstOrNull { it != 0 } ?: 0
    }
}
