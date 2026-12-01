package com.kernixdev.conest.ui.update

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.kernixdev.conest.R
import com.kernixdev.conest.data.repository.AppUpdateInfo
import com.kernixdev.conest.ui.common.AppCard
import com.kernixdev.conest.ui.common.Pill
import com.kernixdev.conest.ui.common.SectionLabel
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 更新弹窗（P18）：一屏说清「为什么值得装」。
 *
 * 结构：渐变头（版本 + 体积 + 通道）→ 版本对比一行 → 可滚动的更新说明 → 两个按钮。
 * 强制更新时只有一个按钮，且不能点外部/返回键关掉 —— 服务端说必须更新，就是必须更新。
 */
@Composable
fun UpdateDialog(
    info: AppUpdateInfo,
    forced: Boolean,
    currentVersionName: String,
    onDownload: () -> Unit,
    onLater: (() -> Unit)?,
    /** 下载页打不开（没有浏览器 / 链接非法）时给一行提示。 */
    linkError: Boolean = false,
) {
    val scheme = MiuixTheme.colorScheme

    Dialog(
        onDismissRequest = { if (!forced) onLater?.invoke() },
        properties = DialogProperties(
            dismissOnBackPress = !forced,
            dismissOnClickOutside = !forced,
        ),
    ) {
        AppCard {
            Column(modifier = Modifier.fillMaxWidth()) {
                // ---------------------------------------------------- 渐变头
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(topStart = HERO_RADIUS.dp, topEnd = HERO_RADIUS.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(
                                    scheme.primary.copy(alpha = 0.22f),
                                    scheme.tertiaryContainer.copy(alpha = 0.85f),
                                    Color.Transparent,
                                ),
                            ),
                        )
                        .padding(horizontal = 20.dp, vertical = 18.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        // 圆角方块里的上升箭头：不引额外依赖，直接用文字符号
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(scheme.primary.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = if (forced) "!" else "↑",
                                style = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.SemiBold),
                                color = scheme.primary,
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = stringResource(
                                    if (forced) R.string.update_title_force else R.string.update_title,
                                ),
                                style = TextStyle(fontSize = 19.sp, fontWeight = FontWeight.SemiBold),
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Pill(
                                    text = info.latestVersionName.ifBlank { "—" },
                                    containerColor = scheme.primary,
                                    contentColor = scheme.onPrimary,
                                )
                                if (info.sizeBytes > 0) Pill(text = formatSize(info.sizeBytes))
                                Pill(
                                    text = stringResource(
                                        if (info.channel == "beta") R.string.settings_channel_beta
                                        else R.string.settings_channel_stable,
                                    ),
                                )
                            }
                        }
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .padding(bottom = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = stringResource(
                            R.string.update_versions,
                            currentVersionName,
                            info.latestVersionName.ifBlank { "—" },
                        ),
                        style = MiuixTheme.textStyles.footnote1,
                        color = scheme.onSurfaceVariantSummary,
                    )

                    if (forced) {
                        Text(
                            text = stringResource(R.string.update_force_hint),
                            style = MiuixTheme.textStyles.footnote2,
                            color = scheme.error,
                        )
                    }

                    SectionLabel(stringResource(R.string.update_notes))
                    // 说明可长可短：超过一屏就自己滚，不把按钮挤出屏幕
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 220.dp)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        Text(
                            text = info.notes.ifBlank { stringResource(R.string.update_no_notes) },
                            style = MiuixTheme.textStyles.body2,
                        )
                    }

                    if (info.publishedAt.isNotBlank()) {
                        Text(
                            text = info.publishedAt.take(10),
                            style = MiuixTheme.textStyles.footnote2,
                            color = scheme.onSurfaceVariantSummary,
                        )
                    }

                    if (linkError) {
                        Text(
                            text = stringResource(R.string.update_open_failed, info.downloadUrl),
                            style = MiuixTheme.textStyles.footnote2,
                            color = scheme.error,
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (!forced && onLater != null) {
                            TextButton(
                                text = stringResource(R.string.update_later),
                                onClick = onLater,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Button(
                            onClick = onDownload,
                            colors = ButtonDefaults.buttonColorsPrimary(),
                            modifier = Modifier.weight(if (forced) 1f else 1.4f),
                        ) {
                            Text(stringResource(R.string.update_download))
                        }
                    }
                }
            }
        }
    }
}

/** 卡片圆角（与 `AppShapes.CARD_RADIUS_DP` 一致，渐变头要跟卡片贴合）。 */
private const val HERO_RADIUS = 22

/** 字节 → 12.3 MB（用户只关心量级）。 */
internal fun formatSize(bytes: Long): String {
    if (bytes <= 0) return "—"
    val kb = bytes / 1024.0
    if (kb < 1024) return "%.0f KB".format(kb)
    val mb = kb / 1024.0
    return if (mb < 1024) "%.1f MB".format(mb) else "%.2f GB".format(mb / 1024.0)
}
