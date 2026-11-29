package io.github.igarashitm.shadowcast.playback

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import java.security.MessageDigest

/**
 * Reads apps' signing certificates for [ControllerPolicy] (#67), as hex SHA-256 digests of each
 * encoded certificate, the form Google's UAMP sample lists them in.
 *
 * A rotated key's whole lineage counts (`signingCertificateHistory`), so Android Auto keeps
 * connecting across Google's key rotation. A package the connecting uid doesn't own reads as
 * unsigned, so a caller can't borrow another app's name.
 */
object ControllerSignatures {
    fun caller(context: Context, packageName: String, uid: Int, trusted: Boolean): ControllerPolicy.Caller {
        val pm = context.packageManager
        return ControllerPolicy.Caller(packageName, trusted) { name ->
            val owned = name != packageName || pm.getPackagesForUid(uid).orEmpty().contains(name)
            if (owned) of(pm, name) else emptySet()
        }
    }

    fun host(context: Context): ControllerPolicy.Host = ControllerPolicy.Host(
        context.packageName,
        (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0,
    )

    private fun of(pm: PackageManager, packageName: String): Set<String> {
        val signing = try {
            pm.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo
        } catch (_: PackageManager.NameNotFoundException) {
            null
        } ?: return emptySet()
        val certificates = if (signing.hasMultipleSigners()) {
            signing.apkContentsSigners
        } else {
            signing.signingCertificateHistory
        }
        return certificates.orEmpty().map { sha256(it.toByteArray()) }.toSet()
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
