package com.aemusic.feature.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aemusic.core.diagnostics.DiagnosticEventStore
import com.aemusic.design.component.AeSurface
import com.aemusic.design.component.AeSurfaceRole
import com.aemusic.design.theme.AeSpacing

@Composable
fun DeveloperSettingsScreen(
    padding: PaddingValues,
    diagnostics: DiagnosticEventStore,
    cacheContent: @Composable () -> Unit = {},
    onBack: () -> Unit,
) {
    val events by diagnostics.events.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var message by remember { mutableStateOf<String?>(null) }
    val copiedMessage = localized("Diagnostic report copied.", "诊断报告已复制。")

    Column(modifier = Modifier.fillMaxSize()) {
        SettingsSubpageHeader(
            title = localized("Developer & Diagnostics", "开发与诊断"),
            onBack = onBack,
        )
        LazyColumn(
            contentPadding = PaddingValues(
                start = AeSpacing.md,
                top = AeSpacing.sm,
                end = AeSpacing.md,
                bottom = padding.calculateBottomPadding() + AeSpacing.xl,
            ),
            verticalArrangement = Arrangement.spacedBy(AeSpacing.md),
        ) {
            item(key = "dev-cache") { cacheContent() }

            item(key = "dev-log-header") {
                SettingsGroup(localized("Diagnostic Log", "系统诊断日志")) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(AeSpacing.md),
                        verticalArrangement = Arrangement.spacedBy(AeSpacing.sm),
                    ) {
                        Text(
                            localized(
                                "Diagnostics omit cookies, passwords, and signed stream URLs.",
                                "诊断日志自动脱敏，不包含 Cookie、密码或签名流媒体地址。",
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            localized("${events.size} of 100 recent events", "最近保留 ${events.size}/100 条事件"),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(AeSpacing.sm)) {
                            Button(
                                shape = CircleShape,
                                onClick = {
                                    copyText(context, diagnostics.report())
                                    message = copiedMessage
                                },
                            ) {
                                Text(localized("Copy report", "复制报告"))
                            }
                            OutlinedButton(
                                shape = CircleShape,
                                onClick = {
                                    diagnostics.clear()
                                    message = null
                                },
                            ) {
                                Text(localized("Clear", "清空"))
                            }
                        }
                        message?.let {
                            Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }

            items(events) { event ->
                AeSurface(
                    role = AeSurfaceRole.Raised,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(AeSpacing.md), verticalArrangement = Arrangement.spacedBy(AeSpacing.xxs)) {
                        Text(
                            "${event.category} · ${event.operation} · ${event.outcome}",
                            fontWeight = FontWeight.SemiBold,
                            style = MaterialTheme.typography.titleSmall,
                        )
                        val detail = listOfNotNull(event.sourceId, event.mediaId, event.detail).joinToString(" · ")
                        if (detail.isNotBlank()) {
                            Text(
                                detail,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun copyText(context: Context, text: String) {
    (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
        .setPrimaryClip(ClipData.newPlainText("AeMusic diagnostics", text))
}
