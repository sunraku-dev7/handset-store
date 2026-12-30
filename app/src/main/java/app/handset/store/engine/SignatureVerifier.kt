package app.handset.store.engine

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import java.io.File
import java.security.MessageDigest

object SignatureVerifier {

    data class VerificationResult(
        val actualSha256: String,
        val matchesExpected: Boolean,
        val hasExpectedPin: Boolean,
    )

    fun extractApkSha256(context: Context, apkFile: File): String? {
        return runCatching {
            val pm = context.packageManager
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                PackageManager.GET_SIGNING_CERTIFICATES
            } else {
                @Suppress("DEPRECATION")
                PackageManager.GET_SIGNATURES
            }
            val pkgInfo: PackageInfo? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageArchiveInfo(apkFile.absolutePath, PackageManager.PackageInfoFlags.of(flags.toLong()))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageArchiveInfo(apkFile.absolutePath, flags)
            }
            val certBytes: ByteArray? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                pkgInfo?.signingInfo?.apkContentsSigners?.firstOrNull()?.toByteArray()
            } else {
                @Suppress("DEPRECATION")
                pkgInfo?.signatures?.firstOrNull()?.toByteArray()
            }
            if (certBytes == null) return@runCatching null
            val digest = MessageDigest.getInstance("SHA-256").digest(certBytes)
            digest.joinToString(":") { "%02X".format(it) }
        }.getOrNull()
    }

    /** True only when both signers could be read and have no certificate in common. Android refuses such an update. */
    fun signedByOthers(context: Context, apks: List<File>, packageName: String): Boolean {
        if (packageName.isBlank() || Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return false
        val pm = context.packageManager
        val flags = PackageManager.GET_SIGNING_CERTIFICATES
        val onPhone = runCatching { signers(pm.getPackageInfo(packageName, flags)) }.getOrNull() ?: return false
        val inFile = apks.firstNotNullOfOrNull { apk ->
            runCatching { pm.getPackageArchiveInfo(apk.absolutePath, flags)?.let(::signers) }.getOrNull()?.takeIf { it.isNotEmpty() }
        } ?: return false
        return onPhone.isNotEmpty() && onPhone.intersect(inFile).isEmpty()
    }

    // A project may move to a new key and prove it with the old one, so earlier certificates count too.
    @androidx.annotation.RequiresApi(Build.VERSION_CODES.P)
    private fun signers(info: PackageInfo): Set<String> {
        val signing = info.signingInfo ?: return emptySet()
        val certificates = signing.apkContentsSigners.orEmpty().toList() + signing.signingCertificateHistory.orEmpty().toList()
        return certificates
            .mapTo(HashSet()) { cert -> MessageDigest.getInstance("SHA-256").digest(cert.toByteArray()).joinToString("") { "%02x".format(it) } }
    }

    /** Every key the installed copy of a package was signed with. */
    fun onPhone(context: Context, packageName: String): Set<String> = runCatching {
        val pm = context.packageManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) return signers(pm.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES))
        @Suppress("DEPRECATION")
        pm.getPackageInfo(packageName, PackageManager.GET_SIGNATURES).signatures.orEmpty()
            .mapTo(HashSet()) { MessageDigest.getInstance("SHA-256").digest(it.toByteArray()).joinToString("") { byte -> "%02x".format(byte) } }
    }.getOrDefault(emptySet())

    /** The whole SHA-256 has to be equal, colons and case aside. */
    fun matches(actual: String, expected: String): Boolean =
        actual.replace(":", "").equals(expected.trim().replace(":", ""), ignoreCase = true)

    fun verify(context: Context, apkFile: File, expectedFingerprint: String): VerificationResult {
        val actual = extractApkSha256(context, apkFile) ?: "UNREADABLE"
        val cleanExpected = expectedFingerprint.trim().uppercase()
        if (cleanExpected.isBlank()) {
            return VerificationResult(actualSha256 = actual, matchesExpected = true, hasExpectedPin = false)
        }
        val matches = matches(actual, cleanExpected)
        return VerificationResult(actualSha256 = actual, matchesExpected = matches, hasExpectedPin = true)
    }
}
