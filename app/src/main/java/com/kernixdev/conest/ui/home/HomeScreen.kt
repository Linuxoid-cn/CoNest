package com.kernixdev.conest.ui.home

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kernixdev.conest.R
import com.kernixdev.conest.core.config.AppConfig
import com.kernixdev.conest.core.net.dto.DormDto
import com.kernixdev.conest.core.net.dto.MeDto
import com.kernixdev.conest.ui.common.AvatarBadge
import com.kernixdev.conest.ui.common.Pill
import com.kernixdev.conest.ui.common.RemovedNoticeCard
import com.kernixdev.conest.ui.common.SectionLabel
import com.kernixdev.conest.ui.common.SettingsRow
import com.kernixdev.conest.ui.common.openInBrowser
import com.kernixdev.conest.ui.dorm.DormUiState
import com.kernixdev.conest.ui.repayment.RepaymentUiState
import com.kernixdev.conest.ui.repayment.repaymentHint
import com.kernixdev.conest.ui.settings.DEVELOPER_NAME
import com.kernixdev.conest.ui.settings.PROJECT_URL
import com.kernixdev.conest.ui.theme.AppTheme
import com.kernixdev.conest.ui.update.UpdateUiState
import com.kernixdev.conest.ui.common.AppCard
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 主页（P0/P3，P8 视觉重整）：问候 + 宿舍卡 + 运行环境卡。
 *
 * 背景是一层柔和的渐变光晕，单独用 [layerBackdrop] 记录，
 * 底部玻璃导航栏从这层采样，玻璃才有真实的模糊与折射。
 */
@Composable
fun HomeScreen(
    state: HomeUiState,
    dormState: DormUiState,
    repayment: RepaymentUiState,
    update: UpdateUiState = UpdateUiState(),
    currentVersionCode: Int = 0,
    currentVersionName: String = "",
    onCheckUpdate: () -> Unit = {},
    onRetry: () -> Unit,
    onOpenDorm: () -> Unit,
    onRefreshDorm: () -> Unit,
    onOpenRepayment: () -> Unit = {},
    onViewOrders: () -> Unit = {},
) {
    val backdrop = rememberLayerBackdrop()
    val scheme = MiuixTheme.colorScheme
    val isDark = scheme.background.luminance() < 0.5f
    val base = scheme.background
    val glowA = lerp(base, Color(0xFF6EA8FF), if (isDark) 0.26f else 0.18f)
    val glowB = lerp(base, Color(0xFFB08CFF), if (isDark) 0.20f else 0.13f)

    val me = (state as? HomeUiState.Ready)?.me

    Scaffold(containerColor = Color.Transparent,
        topBar = { SmallTopAppBar(color = Color.Transparent, title = stringResource(R.string.app_name)) },
        content = { paddingValues ->
            Box(modifier = Modifier.fillMaxSize()) {
                // 背景光晕：玻璃导航栏的采样源
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .layerBackdrop(backdrop)
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(base, glowA, glowB, base),
                            ),
                        ),
                )

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(top = paddingValues.calculateTopPadding())
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    GreetingHeader(me = me)

                    // 被移出宿舍：宿舍空态上方给红色提示卡（HomeScreen 与 DormSetupScreen 各一处，账单页不重复堆）
                    if (dormState.showRemovedNotice) {
                        RemovedNoticeCard(
                            removed = dormState.removed.first(),
                            onRecreate = onOpenDorm,
                            onJoin = onOpenDorm,
                        )
                    }

                    DormCard(
                        state = dormState,
                        onOpen = onOpenDorm,
                        onRefresh = onRefreshDorm,
                    )

                    // 还款：待还合计 + 「还款 / 查看订单」两个入口（成员提交 → 垫付人审核）
                    RepaymentCard(
                        state = repayment,
                        onOpenRepayment = onOpenRepayment,
                        onViewOrders = onViewOrders,
                    )

                    EnvironmentCard(state = state, onRetry = onRetry)

                    // P18：关于（项目地址 + 开发者 + 版本 + 检查更新）
                    AboutCard(
                        update = update,
                        currentVersionCode = currentVersionCode,
                        currentVersionName = currentVersionName,
                        onCheckUpdate = onCheckUpdate,
                    )

                    // 给悬浮的玻璃导航栏留出空间
                    Spacer(modifier = Modifier.height(96.dp))
                }
            }
        },
    )
}

/** 问候行：加载完才有昵称，没加载完就只显示应用名，不闪空头像。 */
@Composable
private fun GreetingHeader(me: MeDto?) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AvatarBadge(
            nickname = me?.nickname ?: stringResource(R.string.app_name),
            avatarUrl = me?.avatarUrl,
            size = 44.dp,
        )
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = if (me != null) {
                    stringResource(R.string.home_greeting, me.nickname)
                } else {
                    stringResource(R.string.app_name)
                },
                style = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold),
            )
            Text(
                text = stringResource(R.string.home_greeting_sub),
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
    }
}

/** 宿舍卡（P3）：未加入时给入口，已加入时突出宿舍名 + 邀请码 / 成员数。 */
@Composable
private fun DormCard(
    state: DormUiState,
    onOpen: () -> Unit,
    onRefresh: () -> Unit,
) {
    val dorm = state.dorm
    AppCard {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SectionLabel(stringResource(R.string.dorm_title))

            when {
                state.loading -> Text(
                    text = stringResource(R.string.dorm_loading),
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )

                state.loadError != null -> {
                    Text(
                        text = stringResource(R.string.dorm_load_failed, state.loadError),
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.error,
                    )
                    TextButton(text = stringResource(R.string.action_retry), onClick = onRefresh)
                }

                dorm != null -> {
                    Text(
                        text = dorm.name,
                        style = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.SemiBold),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Pill(stringResource(R.string.dorm_invite_short, dorm.inviteCode))
                        Pill(stringResource(R.string.dorm_member_count, dorm.memberCount))
                    }
                    Button(
                        onClick = onOpen,
                        colors = ButtonDefaults.buttonColorsPrimary(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 2.dp),
                    ) {
                        Text(stringResource(R.string.dorm_action_detail))
                    }
                }

                else -> {
                    Text(
                        text = stringResource(R.string.dorm_empty_hint),
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                    Button(
                        onClick = onOpen,
                        colors = ButtonDefaults.buttonColorsPrimary(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 2.dp),
                    ) {
                        Text(stringResource(R.string.dorm_action_manage))
                    }
                }
            }
        }
    }
}

/**
 * 主页的还款卡：**我还欠多少** + 「还款」「查看订单」两个按钮。
 *
 * 数据与服务端 `GET /settlements/mine` 同一份（我还欠的合计、待我审核的笔数）；
 * 「还款」进还款页（提交申请 / 审核都在那里），「查看订单」直接切到账单 tab。
 */
@Composable
private fun RepaymentCard(
    state: RepaymentUiState,
    onOpenRepayment: () -> Unit,
    onViewOrders: () -> Unit,
) {
    val overview = state.overview
    val owes = overview.owesText
    val scheme = MiuixTheme.colorScheme

    AppCard {
        Box {
            // 一层柔光渐变：用主题色压出来，深浅色都不刺眼
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        Brush.linearGradient(
                            listOf(
                                scheme.primary.copy(alpha = 0.16f),
                                scheme.tertiaryContainer.copy(alpha = 0.5f),
                                Color.Transparent,
                            ),
                        ),
                    ),
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SectionLabel(stringResource(R.string.settle_title))
                    Spacer(modifier = Modifier.weight(1f))
                    if (overview.toReviewCount > 0) {
                        Pill(
                            text = stringResource(R.string.repayment_home_review, overview.toReviewCount),
                            containerColor = Color(0xFFB25E00).copy(alpha = 0.16f),
                            contentColor = Color(0xFFB25E00),
                        )
                    }
                }

                Text(
                    text = when {
                        state.loading && overview.items.isEmpty() -> stringResource(R.string.repayment_loading)
                        owes.isNotBlank() -> owes
                        else -> stringResource(R.string.repayment_all_clear)
                    },
                    style = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.SemiBold),
                    color = if (owes.isNotBlank()) scheme.onSurface else Color(0xFF1F9D55),
                )
                Text(
                    text = repaymentHint(overview),
                    style = MiuixTheme.textStyles.footnote2,
                    color = scheme.onSurfaceVariantSummary,
                )
                state.error?.let { message ->
                    Text(
                        text = message,
                        style = MiuixTheme.textStyles.footnote2,
                        color = scheme.error,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Button(
                        onClick = onOpenRepayment,
                        colors = ButtonDefaults.buttonColorsPrimary(),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.repayment_action_pay))
                    }
                    Button(
                        onClick = onViewOrders,
                        colors = ButtonDefaults.buttonColors(
                            color = scheme.surfaceContainerHigh,
                            contentColor = scheme.primary,
                        ),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.repayment_action_orders))
                    }
                }
            }
        }
    }
}

/** 运行环境卡：Mock/真实、接口地址、一次 `/me` 的结果。 */
@Composable
private fun EnvironmentCard(state: HomeUiState, onRetry: () -> Unit) {
    AppCard {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SectionLabel(
                    text = stringResource(R.string.home_diagnostics_title),
                    modifier = Modifier.weight(1f),
                )
                Pill(
                    text = if (AppConfig.useMockApi) {
                        stringResource(R.string.home_env_mock)
                    } else {
                        stringResource(R.string.home_env_real)
                    },
                    containerColor = MiuixTheme.colorScheme.secondaryContainer,
                    contentColor = MiuixTheme.colorScheme.onSecondaryContainer,
                )
            }
            Text(
                text = AppConfig.apiBaseUrl,
                style = MiuixTheme.textStyles.footnote2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 2,
            )

            when (state) {
                HomeUiState.Loading -> Text(
                    text = stringResource(R.string.home_state_loading),
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )

                is HomeUiState.Ready -> Text(
                    text = stringResource(
                        R.string.home_state_ready,
                        state.me.nickname,
                        state.me.email,
                    ),
                    style = MiuixTheme.textStyles.body2,
                )

                is HomeUiState.Failed -> {
                    Text(
                        text = stringResource(R.string.home_state_failed, state.message),
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.error,
                    )
                    Text(
                        text = stringResource(R.string.action_retry),
                        modifier = Modifier
                            .clickable { onRetry() }
                            .padding(vertical = 2.dp),
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}

/**
 * 关于卡（P18）：项目地址 + 开发者 + 版本 + 检查更新。
 *
 * 用户要求「主页写上项目地址和开发者 Kernix」—— 就放在这里；
 * 点项目地址用系统浏览器打开，没有浏览器时给一行提示而不是静默失败。
 */
@Composable
private fun AboutCard(
    update: UpdateUiState,
    currentVersionCode: Int,
    currentVersionName: String,
    onCheckUpdate: () -> Unit,
) {
    val context = LocalContext.current
    var linkError by remember { mutableStateOf(false) }
    val scheme = MiuixTheme.colorScheme
    val hasUpdate = update.hasUpdate(currentVersionCode)

    AppCard {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SectionLabel(
                    text = stringResource(R.string.home_about_title),
                    modifier = Modifier.weight(1f),
                )
                if (hasUpdate) {
                    Pill(
                        text = stringResource(
                            R.string.home_update_available,
                            update.info?.latestVersionName.orEmpty(),
                        ),
                        containerColor = scheme.primary.copy(alpha = 0.14f),
                        contentColor = scheme.primary,
                    )
                }
            }
            Text(
                text = stringResource(R.string.home_about_hint),
                modifier = Modifier.padding(horizontal = 4.dp),
                style = MiuixTheme.textStyles.footnote2,
                color = scheme.onSurfaceVariantSummary,
            )
            SettingsRow(
                label = stringResource(R.string.home_project_url),
                value = PROJECT_URL,
                onClick = { if (!openInBrowser(context, PROJECT_URL)) linkError = true },
            )
            HorizontalDivider()
            SettingsRow(
                label = stringResource(R.string.home_developer),
                value = DEVELOPER_NAME,
            )
            HorizontalDivider()
            SettingsRow(
                label = stringResource(R.string.settings_version_label),
                value = stringResource(R.string.settings_version, currentVersionName, currentVersionCode),
                actionText = stringResource(R.string.home_check_update),
                onAction = onCheckUpdate,
            )
            if (linkError) {
                Text(
                    text = stringResource(R.string.settings_open_link_failed),
                    style = MiuixTheme.textStyles.footnote2,
                    color = scheme.error,
                )
            }
        }
    }
}

@Preview
@Composable
private fun HomeScreenPreview() {    AppTheme {
        HomeScreen(
            state = HomeUiState.Ready(
                MeDto(id = "u_mock_001", email = "preview@example.com", nickname = "同学"),
            ),
            dormState = DormUiState(
                loading = false,
                dorm = DormDto(
                    id = "dorm_1",
                    name = "示例宿舍",
                    inviteCode = "ABCDEF",
                    memberCount = 4,
                ),
            ),
            repayment = RepaymentUiState(),
            onRetry = {},
            onOpenDorm = {},
            onRefreshDorm = {},
        )
    }
}
