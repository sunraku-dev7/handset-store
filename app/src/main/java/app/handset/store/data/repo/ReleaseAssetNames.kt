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

    val newerFirst: Comparator<List<Long>> = Comparator { a, b ->
        (0 until maxOf(a.size, b.size))
            .map { (b.getOrElse(it) { 0L }).compareTo(a.getOrElse(it) { 0L }) }
            .firstOrNull { it != 0 } ?: 0
    }
}
