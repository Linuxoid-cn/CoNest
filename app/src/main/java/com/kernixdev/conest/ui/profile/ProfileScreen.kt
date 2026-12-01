package com.kernixdev.conest.ui.profile

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.kernixdev.conest.R
import com.kernixdev.conest.core.config.AppConfig
import com.kernixdev.conest.core.i18n.AppPrefs
import com.kernixdev.conest.core.net.dto.MeDto
import com.kernixdev.conest.ui.common.AvatarBadge
import com.kernixdev.conest.ui.common.Pill
import com.kernixdev.conest.ui.common.RemoteImage
import com.kernixdev.conest.ui.common.SectionLabel
import com.kernixdev.conest.ui.common.SettingsRow
import com.kernixdev.conest.ui.theme.ErrorRed
import coil3.compose.AsyncImage
import com.kernixdev.conest.ui.common.AppCard
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 我的页（P2，P8 视觉重整）：头像、昵称、学校、退出登录。
 *
 * 头像来源：相册选图 → 复制到私有目录（本地预览）→ 申请直传票据 → `PATCH /me`。
 * P2 阶段 `avatarUrl` 记本地 `file://`；接真实 OpenList 后换成返回的 https 地址，
 * 届时这里再加网络图片加载（需要图片库）。
 */
@Suppress("DEPRECATION")
@Composable
fun ProfileScreen(
    user: MeDto,
    onLogout: () -> Unit,
    onPickSchool: () -> Unit,
    onOpenSettings: () -> Unit = {},
    viewModel: ProfileViewModel = viewModel(factory = ProfileViewModel.Factory),
) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    var showPresets by rememberSaveable { mutableStateOf(false) }
    /** P15：收款码弹窗。 */
    var showPayQr by rememberSaveable { mutableStateOf(false) }
    /** P18：设置入口右侧显示当前语言。 */
    val context = LocalContext.current

    val pickImage = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) viewModel.onAvatarPicked(uri)
    }

    // 收款码走同一套相册选择器（图片 → 直传 → 挂到资料上）
    val pickPayQr = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) viewModel.uploadPayQr(uri)
    }

    val launchPicker = {
        runCatching {
            pickImage.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
            )
        }
        Unit
    }

    Scaffold(containerColor = Color.Transparent,
        topBar = { SmallTopAppBar(color = Color.Transparent, title = stringResource(R.string.profile_title)) },
        content = { paddingValues ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(
                        top = paddingValues.calculateTopPadding(),
                        bottom = paddingValues.calculateBottomPadding(),
                    )
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // ---------------------------------------------------- 账号头部
                AppCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AvatarBadge(
                                nickname = user.nickname,
                                avatarUrl = user.avatarUrl,
                                size = 72.dp,
                                uploading = ui.uploadingAvatar,
                                onClick = launchPicker,
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = user.nickname,
                                    style = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.SemiBold),
                                )
                                Text(
                                    text = user.email,
                                    style = MiuixTheme.textStyles.footnote1,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Pill(
                                text = user.school
                                    ?: stringResource(R.string.profile_school_empty),
                            )
                            Spacer(modifier = Modifier.weight(1f))
                            TextButton(
                                text = if (ui.uploadingAvatar) {
                                    stringResource(R.string.profile_avatar_uploading)
                                } else {
                                    stringResource(R.string.profile_change_avatar)
                                },
                                onClick = launchPicker,
                                enabled = !ui.uploadingAvatar,
                            )
                        }
                    }
                }

                // ---------------------------------------------------- 资料项
                SectionLabel(
                    text = stringResource(R.string.profile_account_section),
                    modifier = Modifier.padding(top = 2.dp),
                )
                AppCard {
                    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp)) {
                        SettingsRow(
                            label = stringResource(R.string.profile_nickname_label),
                            value = user.nickname,
                            actionText = stringResource(R.string.profile_edit_action),
                            onAction = { viewModel.startEditNickname(user.nickname) },
                        )
                        HorizontalDivider()
                        SettingsRow(
                            label = stringResource(R.string.profile_email_label),
                            value = user.email,
                        )
                        HorizontalDivider()
                        SettingsRow(
                            label = stringResource(R.string.profile_school_label),
                            value = user.school ?: stringResource(R.string.profile_school_empty),
                            actionText = stringResource(R.string.profile_school_pick),
                            onAction = onPickSchool,
                        )
                        HorizontalDivider()
                        // 预留接口 `GET /avatars/presets` 的入口：不选相册图时直接挑内置头像
                        SettingsRow(
                            label = stringResource(R.string.profile_avatar_presets),
                            value = if (ui.pickingPreset) {
                                stringResource(R.string.profile_saving)
                            } else {
                                stringResource(R.string.profile_avatar_presets_hint)
                            },
                            actionText = stringResource(R.string.profile_school_pick),
                            onAction = {
                                viewModel.loadPresets()
                                showPresets = true
                            },
                        )
                        HorizontalDivider()
                        // P15：我的收款码（别人还钱时扫码给你）
                        SettingsRow(
                            label = stringResource(R.string.profile_pay_qr),
                            value = when {
                                ui.uploadingPayQr -> stringResource(R.string.profile_pay_qr_uploading)
                                !user.payQrUrl.isNullOrBlank() -> stringResource(R.string.profile_pay_qr_set)
                                else -> stringResource(R.string.profile_pay_qr_empty)
                            },
                            actionText = stringResource(R.string.profile_school_pick),
                            onAction = { showPayQr = true },
                        )
                    }
                }

                // ---------------------------------------------------- 设置入口（P18）
                AppCard {
                    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp)) {
                        SettingsRow(
                            label = stringResource(R.string.profile_settings),
                            value = AppPrefs.language(context).nativeName,
                            onClick = onOpenSettings,
                        )
                    }
                }

                if (!ui.editingNickname) {
                    ui.error?.let { message ->                        Text(
                            text = message,
                            modifier = Modifier.padding(horizontal = 4.dp),
                            style = MiuixTheme.textStyles.body2,
                            color = ErrorRed,
                        )
                    }
                }
                ui.message?.let { message ->
                    Text(
                        text = message,
                        modifier = Modifier.padding(horizontal = 4.dp),
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.primary,
                    )
                }

                TextButton(
                    text = stringResource(R.string.profile_logout),
                    onClick = onLogout,
                    colors = ButtonDefaults.textButtonColors(
                        color = MiuixTheme.colorScheme.surfaceContainer,
                        textColor = ErrorRed,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )

                // 给悬浮的玻璃导航栏留出空间
                Spacer(modifier = Modifier.height(96.dp))
            }
        },
    )

    if (ui.editingNickname) {
        Dialog(onDismissRequest = viewModel::cancelEditNickname) {            Card {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Text(
                        text = stringResource(R.string.profile_edit_nickname_title),
                        style = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.SemiBold),
                    )
                    TextField(
                        value = ui.nicknameDraft,
                        onValueChange = viewModel::onNicknameDraftChange,
                        label = stringResource(R.string.profile_nickname_label),
                        useLabelAsPlaceholder = true,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    )
                    ui.error?.let { message -> Text(text = message, color = ErrorRed) }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton(
                            text = stringResource(R.string.profile_cancel),
                            onClick = viewModel::cancelEditNickname,
                        )
                        Button(
                            onClick = viewModel::saveNickname,
                            enabled = !ui.savingNickname,
                            colors = ButtonDefaults.buttonColorsPrimary(),
                        ) {
                            Text(
                                text = if (ui.savingNickname) {
                                    stringResource(R.string.profile_saving)
                                } else {
                                    stringResource(R.string.profile_save)
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    // 预设头像：`GET /avatars/presets`（网络图，Coil 加载；点一个就 PATCH /me）
    if (showPresets) {
        Dialog(onDismissRequest = { showPresets = false }) {
            AppCard {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = stringResource(R.string.profile_presets_title),
                        style = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.SemiBold),
                    )
                    Text(
                        text = stringResource(R.string.profile_presets_hint),
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                    when {
                        ui.presetsLoading -> Text(
                            text = stringResource(R.string.profile_presets_loading),
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )

                        ui.presets.isEmpty() -> Text(
                            text = ui.error ?: stringResource(R.string.profile_presets_empty),
                            style = MiuixTheme.textStyles.body2,
                            color = if (ui.error != null) ErrorRed else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )

                        else -> ui.presets.chunked(4).forEach { row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                row.forEach { preset ->
                                    AsyncImage(
                                        model = AppConfig.absoluteUrl(preset.url),
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(56.dp)
                                            .clip(CircleShape)
                                            .clickable(enabled = !ui.pickingPreset) {
                                                showPresets = false
                                                viewModel.choosePreset(preset.url)
                                            },
                                    )
                                }
                            }
                        }
                    }
                    TextButton(
                        text = stringResource(R.string.profile_cancel),
                        onClick = { showPresets = false },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }

    // P15：我的收款码 —— 看一眼、换一张、清掉
    if (showPayQr) {
        Dialog(onDismissRequest = { showPayQr = false }) {
            AppCard {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = stringResource(R.string.profile_pay_qr_title),
                        style = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.SemiBold),
                    )
                    Text(
                        text = stringResource(R.string.profile_pay_qr_hint),
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                    RemoteImage(
                        url = user.payQrUrl,
                        size = 200.dp,
                        corner = 16.dp,
                    )
                    if (ui.uploadingPayQr) {
                        Text(
                            text = stringResource(R.string.profile_pay_qr_uploading),
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = {
                                runCatching {
                                    pickPayQr.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                    )
                                }
                            },
                            enabled = !ui.uploadingPayQr,
                            colors = ButtonDefaults.buttonColorsPrimary(),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(
                                text = if (user.payQrUrl.isNullOrBlank()) {
                                    stringResource(R.string.profile_pay_qr_upload)
                                } else {
                                    stringResource(R.string.profile_pay_qr_change)
                                },
                            )
                        }
                        if (!user.payQrUrl.isNullOrBlank()) {
                            TextButton(
                                text = stringResource(R.string.profile_pay_qr_clear),
                                onClick = viewModel::clearPayQr,
                                enabled = !ui.uploadingPayQr,
                            )
                        }
                    }
                    TextButton(
                        text = stringResource(R.string.profile_cancel),
                        onClick = { showPayQr = false },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}
