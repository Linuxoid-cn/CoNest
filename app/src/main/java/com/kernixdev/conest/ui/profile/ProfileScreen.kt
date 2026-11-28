package com.kernixdev.conest.ui.profile

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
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
import com.kernixdev.conest.core.net.dto.MeDto
import com.kernixdev.conest.ui.theme.ErrorRed
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 我的页（P2）：字母/图片头像、昵称修改、相册换头像、退出登录。
 *
 * 头像来源：相册选图 → 复制到私有目录（本地预览）→ 申请直传票据 → `PATCH /me`。
 * P2 阶段 `avatarUrl` 记本地 `file://`；接真实 OpenList 后换成返回的 https 地址，
 * 届时这里再加网络图片加载（需要图片库，见 `HANDOFF.md`）。
 */
@Suppress("DEPRECATION")
@Composable
fun ProfileScreen(
    user: MeDto,
    onLogout: () -> Unit,
    onPickSchool: () -> Unit,
    viewModel: ProfileViewModel = viewModel(factory = ProfileViewModel.Factory),
) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val avatarPath = viewModel.localPathOf(user.avatarUrl)

    val pickImage = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) viewModel.onAvatarPicked(uri)
    }

    Scaffold(
        topBar = { SmallTopAppBar(title = stringResource(R.string.profile_title)) },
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
                Card {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AvatarBadge(
                                nickname = user.nickname,
                                avatarPath = avatarPath,
                                uploading = ui.uploadingAvatar,
                                onClick = {
                                    runCatching {
                                        pickImage.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                        )
                                    }
                                },
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(text = user.nickname)
                                Text(text = user.email)
                            }
                            TextButton(
                                text = stringResource(R.string.profile_change_avatar),
                                onClick = {
                                    runCatching {
                                        pickImage.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                        )
                                    }
                                },
                                enabled = !ui.uploadingAvatar,
                            )
                        }
                        Text(
                            text = if (ui.uploadingAvatar) {
                                stringResource(R.string.profile_avatar_uploading)
                            } else {
                                stringResource(R.string.profile_avatar_hint)
                            },
                        )
                    }
                }

                // ---------------------------------------------------- 资料项
                Card {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(stringResource(R.string.profile_nickname_label))
                                Text(text = user.nickname)
                            }
                            TextButton(
                                text = stringResource(R.string.profile_edit_action),
                                onClick = { viewModel.startEditNickname(user.nickname) },
                                enabled = !ui.savingNickname,
                            )
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(stringResource(R.string.profile_email_label))
                            Text(text = user.email)
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(stringResource(R.string.profile_school_label))
                                Text(
                                    text = user.school
                                        ?: stringResource(R.string.profile_school_empty),
                                )
                            }
                            TextButton(
                                text = stringResource(R.string.profile_school_pick),
                                onClick = onPickSchool,
                                enabled = !ui.savingSchool,
                            )
                        }
                    }
                }

                if (!ui.editingNickname) {
                    ui.error?.let { message -> Text(text = message, color = ErrorRed) }
                }
                ui.message?.let { message ->
                    Text(text = message, color = MiuixTheme.colorScheme.primary)
                }

                TextButton(
                    text = stringResource(R.string.profile_logout),
                    onClick = onLogout,
                    modifier = Modifier.fillMaxWidth(),
                )

                // 给悬浮的玻璃导航栏留出空间
                Spacer(modifier = Modifier.height(96.dp))
            }
        },
    )

    if (ui.editingNickname) {
        Dialog(onDismissRequest = viewModel::cancelEditNickname) {
            Card {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Text(stringResource(R.string.profile_edit_nickname_title))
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
}

/** 头像：有本地图片就显示图，否则用昵称首字母；[uploading] 时压一层半透明遮罩。 */
@Composable
private fun AvatarBadge(
    nickname: String,
    avatarPath: String?,
    uploading: Boolean,
    onClick: () -> Unit,
) {
    val bitmap: ImageBitmap? = remember(avatarPath) { avatarPath?.let(::decodeAvatar) }
    val letter = nickname.trim().take(1).uppercase().ifBlank { "?" }

    Box(
        modifier = Modifier
            .size(64.dp)
            .clip(CircleShape)
            .background(MiuixTheme.colorScheme.primary)
            .clickable(enabled = !uploading, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text(
                text = letter,
                style = TextStyle(
                    color = Color.White,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
            )
        }
        if (uploading) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0x66000000)),
                contentAlignment = Alignment.Center,
            ) {
                Text(text = "…", style = TextStyle(color = Color.White, fontSize = 20.sp))
            }
        }
    }
}

/** 头像都在 64dp 内显示，直接在主线程解码（本地小文件）足够。 */
private fun decodeAvatar(path: String): ImageBitmap? = runCatching {
    BitmapFactory.decodeFile(path)?.asImageBitmap()
}.getOrNull()
