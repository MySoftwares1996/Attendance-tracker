package com.attendance.tracker.update

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import java.io.File
import java.security.MessageDigest

/**
 * Before installing a downloaded update, make sure it is signed by the same key as the installed app.
 * Android would refuse it anyway, but only after the install attempt and with a vague message; this says why.
 */
object SignerCheck {
    /** True/false when both sides are known; null when either is unknown (then we let Android decide). */
    fun matches(installed: Set<String>, update: Set<String>): Boolean? =
        if (installed.isEmpty() || update.isEmpty()) null else installed.intersect(update).isNotEmpty()

    private fun digests(pi: PackageInfo?): Set<String> {
        pi ?: return emptySet()
        @Suppress("DEPRECATION")
        val sigs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) pi.signingInfo?.apkContentsSigners else pi.signatures
        return sigs.orEmpty().map { s -> MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) } }.toSet()
    }

    /** Null when the file may be installed (or can't be judged); otherwise the reason it must not be. */
    fun problem(ctx: Context, apk: File): String? = runCatching {
        val pm = ctx.packageManager
        val flag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) PackageManager.GET_SIGNING_CERTIFICATES else @Suppress("DEPRECATION") PackageManager.GET_SIGNATURES
        val installed = digests(pm.getPackageInfo(ctx.packageName, flag))
        val update = digests(pm.getPackageArchiveInfo(apk.absolutePath, flag))
        if (matches(installed, update) == false)
            "This update is signed with a different key than the app on your phone, so it was not installed. Install the release build once (uninstall first), then updates will work."
        else null
    }.getOrNull()
}
