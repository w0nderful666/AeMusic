package com.aemusic.feature.shell

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import com.aemusic.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

internal data class ApkIdentity(val packageName: String, val versionCode: Long, val certificates: Set<String>)

internal fun validateApkIdentity(current: ApkIdentity, downloaded: ApkIdentity) {
    require(downloaded.packageName == current.packageName) { "Package name differs from this installation" }
    require(downloaded.versionCode > current.versionCode) { "Update version must be newer" }
    require(downloaded.certificates.isNotEmpty() && downloaded.certificates == current.certificates) { "Update signing certificate differs" }
}

@Suppress("DEPRECATION")
private fun PackageInfo.apkIdentity(): ApkIdentity {
    val signatures = if (Build.VERSION.SDK_INT >= 28) signingInfo?.apkContentsSigners.orEmpty() else signatures.orEmpty()
    return ApkIdentity(
        packageName,
        if (Build.VERSION.SDK_INT >= 28) longVersionCode else versionCode.toLong(),
        signatures.map { signature ->
            MessageDigest.getInstance("SHA-256").digest(signature.toByteArray())
                .joinToString("") { "%02x".format(it.toInt() and 0xff) }
        }.toSet(),
    )
}

@Suppress("DEPRECATION")
internal suspend fun apkInstallIntent(context: Context, file: File): Intent = withContext(Dispatchers.IO) {
    val updates = File(context.cacheDir, "updates").canonicalFile
    require(file.canonicalFile.parentFile == updates && file.isFile) { "Invalid update file" }
    val manager = context.packageManager
    val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
    val candidate = manager.getPackageArchiveInfo(file.absolutePath, flags) ?: error("Invalid APK")
    val installed = manager.getPackageInfo(context.packageName, flags)
    validateApkIdentity(installed.apkIdentity(), candidate.apkIdentity())
    if (!manager.canRequestPackageInstalls()) {
        return@withContext Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${context.packageName}".toUri())
    }
    Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(FileProvider.getUriForFile(context, "${BuildConfig.APPLICATION_ID}.updates", file), "application/vnd.android.package-archive")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
