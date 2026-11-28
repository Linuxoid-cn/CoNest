package com.kernixdev.conest.ui.profile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.kernixdev.conest.R
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Text

/**
 * 我的页（P0 占位）。P2 接入：昵称修改、字母头像、相册选图。
 */
@Composable
fun ProfileScreen() {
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
                Card {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Text(stringResource(R.string.profile_name))
                        Text(
                            text = stringResource(R.string.profile_subtitle),
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                }
                Card {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Text(stringResource(R.string.profile_item_settings))
                        Text(
                            text = stringResource(R.string.profile_item_about),
                            modifier = Modifier.padding(top = 12.dp),
                        )
                    }
                }
                // 给悬浮的玻璃导航栏留出空间
                Spacer(modifier = Modifier.height(96.dp))
            }
        },
    )
}
