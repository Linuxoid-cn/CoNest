package com.kernixdev.conest.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.kernixdev.conest.R
import com.kernixdev.conest.core.config.AppConfig
import com.kernixdev.conest.core.net.dto.DormDto
import com.kernixdev.conest.core.net.dto.MeDto
import com.kernixdev.conest.ui.dorm.DormUiState
import com.kernixdev.conest.ui.theme.AppTheme
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 主页（P0）：标题栏 + 接口层自检卡片 + 宿舍占位卡片。
 *
 * 背景是一层柔和的渐变光晕，单独用 [layerBackdrop] 记录，
 * 底部玻璃导航栏从这层采样，玻璃才有真实的模糊与折射。
 */
@Composable
fun HomeScreen(
    state: HomeUiState,
    dormState: DormUiState,
    onRetry: () -> Unit,
    onOpenDorm: () -> Unit,
    onRefreshDorm: () -> Unit,
) {
    val backdrop = rememberLayerBackdrop()
    val scheme = MiuixTheme.colorScheme
    val isDark = scheme.background.luminance() < 0.5f
    val base = scheme.background
    val glowA = lerp(base, Color(0xFF6EA8FF), if (isDark) 0.26f else 0.18f)
    val glowB = lerp(base, Color(0xFFB08CFF), if (isDark) 0.20f else 0.13f)

    Scaffold(
        topBar = { SmallTopAppBar(title = stringResource(R.string.app_name)) },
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
                    DiagnosticsCard(state = state, onRetry = onRetry)
                    DormCard(
                        state = dormState,
                        onOpen = onOpenDorm,
                        onRefresh = onRefreshDorm,
                    )

                    // 给悬浮的玻璃导航栏留出空间
                    Spacer(modifier = Modifier.height(96.dp))
                }
            }
        },
    )
}

/** 接口层自检：环境 / 基地址 / 一次真实接口调用的状态。 */
@Composable
private fun DiagnosticsCard(state: HomeUiState, onRetry: () -> Unit) {
    Card {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(stringResource(R.string.home_diagnostics_title))
            Text(stringResource(R.string.home_env, AppConfig.environmentLabel))
            Text(stringResource(R.string.home_base_url, AppConfig.apiBaseUrl))

            when (state) {
                HomeUiState.Loading -> Text(stringResource(R.string.home_state_loading))

                is HomeUiState.Ready -> Text(
                    stringResource(
                        R.string.home_state_ready,
                        state.me.nickname,
                        state.me.email,
                    ),
                )

                is HomeUiState.Failed -> {
                    Text(stringResource(R.string.home_state_failed, state.message))
                    Text(
                        text = stringResource(R.string.action_retry),
                        modifier = Modifier
                            .clickable { onRetry() }
                            .padding(vertical = 4.dp),
                    )
                }
            }
        }
    }
}

/** 宿舍卡（P3）：未加入时给入口，已加入时显示宿舍名 / 邀请码 / 成员数。 */
@Composable
private fun DormCard(
    state: DormUiState,
    onOpen: () -> Unit,
    onRefresh: () -> Unit,
) {
    val dorm = state.dorm
    Card {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(stringResource(R.string.dorm_title))
            when {
                state.loading -> Text(stringResource(R.string.dorm_loading))

                state.loadError != null -> {
                    Text(stringResource(R.string.dorm_load_failed, state.loadError))
                    TextButton(
                        text = stringResource(R.string.action_retry),
                        onClick = onRefresh,
                    )
                }

                dorm != null -> {
                    Text(text = dorm.name)
                    Text(text = stringResource(R.string.dorm_invite_short, dorm.inviteCode))
                    Text(text = stringResource(R.string.dorm_member_count, dorm.memberCount))
                    Button(
                        onClick = onOpen,
                        colors = ButtonDefaults.buttonColorsPrimary(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                    ) {
                        Text(stringResource(R.string.dorm_action_detail))
                    }
                }

                else -> {
                    Text(stringResource(R.string.dorm_empty_hint))
                    Button(
                        onClick = onOpen,
                        colors = ButtonDefaults.buttonColorsPrimary(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                    ) {
                        Text(stringResource(R.string.dorm_action_manage))
                    }
                }
            }
        }
    }
}

@Preview
@Composable
private fun HomeScreenPreview() {
    AppTheme {
        HomeScreen(
            state = HomeUiState.Ready(
                MeDto(id = "u_mock_001", email = "kernix@conest.local", nickname = "Kernix"),
            ),
            dormState = DormUiState(
                loading = false,
                dorm = DormDto(
                    id = "dorm_1",
                    name = "3 号楼 512",
                    inviteCode = "K7M2QP",
                    memberCount = 4,
                ),
            ),
            onRetry = {},
            onOpenDorm = {},
            onRefreshDorm = {},
        )
    }
}
