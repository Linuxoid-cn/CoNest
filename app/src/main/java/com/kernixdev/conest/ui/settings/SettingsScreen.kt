package com.kernixdev.conest.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.kernixdev.conest.R
import com.kernixdev.conest.core.config.AppConfig
import com.kernixdev.conest.core.i18n.AppLanguage
import com.kernixdev.conest.core.i18n.AppPrefs
import com.kernixdev.conest.core.i18n.UpdateChannel
import com.kernixdev.conest.core.i18n.findActivity
import com.kernixdev.conest.ui.common.AppCard
import com.kernixdev.conest.ui.common.SectionLabel
import com.kernixdev.conest.ui.common.SettingsRow
import com.kernixdev.conest.ui.common.openInBrowser
import com.kernixdev.conest.ui.update.UpdateUiState
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Back
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 项目主页（主页「关于」卡片与设置页共用一处，改地址只改这里）。 */
const val PROJECT_URL: String = "https://github.com/Linuxoid-cn/CoNest"

/** 开发者署名（用户要求写在主页与设置页的「关于」里）。 */
const val DEVELOPER_NAME: String = "Kernix"

/**
 * 设置页（P18）。
 *
 * - **基本设置**：语言（简体 / 繁體 / English，切换立即生效）、更新通道（稳定 / 测试）、
 *   启动时检查更新、手动「检查更新」；
 * - **关于**：版本、项目地址、开发者、当前接口地址。
 *
 * 语言切换靠 `Activity.recreate()`：偏好写盘 → 新的 `attachBaseContext` 用新语言包一层
 * `Configuration` → Compose 重新解析 `stringResource()`。不重启进程，也不丢 Tab 状态。
 */
@Composable
fun SettingsScreen(
    update: UpdateUiState,
    currentVersionName: String,
    currentVersionCode: Int,
    onBack: () -> Unit,
    onCheckUpdate: () -> Unit,
) {
    val context = LocalContext.current
    val scheme = MiuixTheme.colorScheme

    var language by remember { mutableStateOf(AppPrefs.language(context)) }
    var channel by remember { mutableStateOf(AppPrefs.updateChannel(context)) }
    var autoCheck by remember { mutableStateOf(AppPrefs.autoCheckUpdate(context)) }
    var showLanguagePicker by remember { mutableStateOf(false) }
    var showChannelPicker by remember { mutableStateOf(false) }
    /** 链接打不开时给一行提示（没有浏览器 / 链接非法）。 */
    var linkError by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            SmallTopAppBar(
                color = Color.Transparent,
                title = stringResource(R.string.settings_title),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = MiuixIcons.Back,
                            contentDescription = stringResource(R.string.action_back),
                            tint = scheme.onSurface,
                        )
                    }
                },
            )
        },
        content = { paddingValues ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = paddingValues.calculateTopPadding())
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // ------------------------------------------------ 基本设置
                SectionLabel(stringResource(R.string.settings_basic_section))
                AppCard {
                    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp)) {
                        SettingsRow(
                            label = stringResource(R.string.settings_language),
                            value = language.nativeName,
                            onClick = { showLanguagePicker = true },
                        )
                        HorizontalDivider()
                        SettingsRow(
                            label = stringResource(R.string.settings_update_channel),
                            value = stringResource(
                                if (channel == UpdateChannel.BETA) R.string.settings_channel_beta
                                else R.string.settings_channel_stable,
                            ),
                            onClick = { showChannelPicker = true },
                        )
                        HorizontalDivider()
                        SettingsRow(
                            label = stringResource(R.string.settings_auto_check),
                            value = stringResource(
                                if (autoCheck) R.string.settings_switch_on else R.string.settings_switch_off,
                            ),
                            onClick = {
                                autoCheck = !autoCheck
                                AppPrefs.setAutoCheckUpdate(context, autoCheck)
                            },
                        )
                        HorizontalDivider()
                        SettingsRow(
                            label = stringResource(R.string.settings_check_update),
                            value = updateSummary(update, currentVersionName, currentVersionCode),
                            // 整行可点即触发检查：右侧不再放一个同名的文字按钮（又挤又重复）
                            onClick = onCheckUpdate,
                        )
                    }
                }

                // ------------------------------------------------ 关于
                SectionLabel(stringResource(R.string.settings_about_section))
                AppCard {
                    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp)) {
                        AboutHeader()
                        HorizontalDivider()
                        SettingsRow(
                            label = stringResource(R.string.settings_version_label),
                            value = stringResource(
                                R.string.settings_version,
                                currentVersionName,
                                currentVersionCode,
                            ),
                        )
                        HorizontalDivider()
                        SettingsRow(
                            label = stringResource(R.string.settings_project_url),
                            value = PROJECT_URL,
                            onClick = { if (!openInBrowser(context, PROJECT_URL)) linkError = true },
                        )
                        HorizontalDivider()
                        SettingsRow(
                            label = stringResource(R.string.settings_developer),
                            value = DEVELOPER_NAME,
                        )
                        HorizontalDivider()
                        SettingsRow(
                            label = stringResource(R.string.settings_server),
                            value = AppConfig.apiBaseUrl,
                        )
                    }
                }

                if (linkError) {
                    Text(
                        text = stringResource(R.string.settings_open_link_failed),
                        modifier = Modifier.padding(horizontal = 4.dp),
                        style = MiuixTheme.textStyles.footnote2,
                        color = scheme.error,
                    )
                }

                Text(
                    text = "© 2026 $DEVELOPER_NAME · CoNest",
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 6.dp),
                    style = MiuixTheme.textStyles.footnote2,
                    color = scheme.onSurfaceVariantSummary,
                )

                Spacer(modifier = Modifier.height(96.dp))
            }
        },
    )

    if (showLanguagePicker) {
        PickerDialog(
            title = stringResource(R.string.settings_language_title),
            hint = stringResource(R.string.settings_language_hint),
            options = AppLanguage.entries.map { it.nativeName to (it == language) },
            onPick = { index ->
                val picked = AppLanguage.entries[index]
                showLanguagePicker = false
                if (picked != language) {
                    language = picked
                    AppPrefs.setLanguage(context, picked)
                    // 重新创建 Activity：新的 Configuration 在 attachBaseContext 里生效
                    context.findActivity()?.recreate()
                }
            },
            onDismiss = { showLanguagePicker = false },
        )
    }

    if (showChannelPicker) {
        PickerDialog(
            title = stringResource(R.string.settings_channel_title),
            hint = stringResource(R.string.settings_channel_hint),
            options = listOf(
                stringResource(R.string.settings_channel_stable) to (channel == UpdateChannel.STABLE),
                stringResource(R.string.settings_channel_beta) to (channel == UpdateChannel.BETA),
            ),
            onPick = { index ->
                val picked = if (index == 1) UpdateChannel.BETA else UpdateChannel.STABLE
                showChannelPicker = false
                if (picked != channel) {
                    channel = picked
                    AppPrefs.setUpdateChannel(context, picked)
                    // 换通道后立刻按新通道查一次，省得用户再点一下
                    onCheckUpdate()
                }
            },
            onDismiss = { showChannelPicker = false },
        )
    }
}

/** 「检查更新」这一行的右侧说明：检查中 / 有新版本 / 上次结果 / 当前版本。 */
@Composable
private fun updateSummary(update: UpdateUiState, versionName: String, versionCode: Int): String = when {
    update.checking -> stringResource(R.string.settings_checking_update)
    update.hasUpdate(versionCode) ->
        stringResource(R.string.home_update_available, update.info?.latestVersionName.orEmpty())
    else -> {
        val notice = update.noticeRes
        when {
            notice == null -> stringResource(R.string.settings_version, versionName, versionCode)
            update.noticeArg != null -> stringResource(notice, update.noticeArg)
            else -> stringResource(notice)
        }
    }
}

/** 关于区头部：小圆标 + 应用名 + 一句话简介。 */
@Composable
private fun AboutHeader() {
    val scheme = MiuixTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(Brush.linearGradient(listOf(scheme.primary, scheme.primaryVariant))),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "C",
                style = TextStyle(fontSize = 24.sp, fontWeight = FontWeight.SemiBold),
                color = Color.White,
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = stringResource(R.string.app_name),
                style = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.SemiBold),
            )
            Text(
                text = stringResource(R.string.home_about_hint),
                style = MiuixTheme.textStyles.footnote2,
                color = scheme.onSurfaceVariantSummary,
            )
        }
    }
}

/**
 * 通用单选弹窗（语言 / 更新通道共用）：一行一个选项，选中的左侧是实心圆点。
 *
 * 不用 Miuix 的 RadioButton：它的签名在几个 rc 版本之间变过，这里自己画圆点，
 * 视觉与设置行一致，也不会因为库升级编译失败。
 */
@Composable
private fun PickerDialog(
    title: String,
    hint: String,
    options: List<Pair<String, Boolean>>,
    onPick: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val scheme = MiuixTheme.colorScheme
    Dialog(onDismissRequest = onDismiss) {
        AppCard {
            Column(
                modifier = Modifier.fillMaxWidth().padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = title,
                    style = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.SemiBold),
                )
                Text(
                    text = hint,
                    style = MiuixTheme.textStyles.footnote2,
                    color = scheme.onSurfaceVariantSummary,
                )
                options.forEachIndexed { index, (label, selected) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { onPick(index) }
                            .padding(horizontal = 10.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(18.dp)
                                .clip(CircleShape)
                                .background(if (selected) scheme.primary else scheme.surfaceContainerHigh),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (selected) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(Color.White),
                                )
                            }
                        }
                        Text(
                            text = label,
                            style = MiuixTheme.textStyles.body1,
                            color = if (selected) scheme.primary else scheme.onSurface,
                        )
                    }
                }
                TextButton(
                    text = stringResource(R.string.action_cancel),
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}
