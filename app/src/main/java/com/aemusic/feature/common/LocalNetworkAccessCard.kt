package com.aemusic.feature.common

import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.core.net.toUri
import com.aemusic.design.theme.AeSpacing
import com.aemusic.feature.settings.SettingsGroup
import com.aemusic.feature.settings.localized

private const val LOCAL_NETWORK_PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"

/** Android 17 requires an explicit grant for direct LAN connections at target SDK 37. */
@Composable
fun LocalNetworkAccessCard() {
    if (Build.VERSION.SDK_INT < 37) return
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var granted by remember(context) {
        mutableStateOf(context.checkSelfPermission(LOCAL_NETWORK_PERMISSION) == PackageManager.PERMISSION_GRANTED)
    }
    var denied by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        granted = allowed
        denied = !allowed
    }
    DisposableEffect(owner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                granted = context.checkSelfPermission(LOCAL_NETWORK_PERMISSION) == PackageManager.PERMISSION_GRANTED
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    if (granted) return

    SettingsGroup(localized("Local network access", "局域网访问")) {
        Column(Modifier.padding(AeSpacing.md), verticalArrangement = Arrangement.spacedBy(AeSpacing.sm)) {
            Text(localized(
                "Allow local network access to connect to WebDAV, Navidrome or a source server on your LAN. Cloud services can be used without this grant.",
                "连接局域网中的 WebDAV、Navidrome 或自建来源时，需要允许局域网访问。仅使用云端服务时可跳过。",
            ), style = MaterialTheme.typography.bodySmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(AeSpacing.xs)) {
                Button(onClick = { launcher.launch(LOCAL_NETWORK_PERMISSION) }) {
                    Text(localized("Allow local network", "允许访问局域网"))
                }
                if (denied) TextButton(onClick = {
                    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        "package:${context.packageName}".toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }) {
                    Text(localized("App permissions", "应用权限设置"))
                }
            }
            if (denied) Text(localized(
                "Local access is not allowed yet. You can grant it in app permissions, then return and retry the connection.",
                "尚未允许局域网访问，可在应用权限设置中授权，返回后重新连接。",
            ), style = MaterialTheme.typography.bodySmall)
        }
    }
}
