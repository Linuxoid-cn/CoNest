package com.kernixdev.conest.ui.bills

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
 * 账单页（P0 占位）。
 *
 * P5 接入：新增账单（金额两位小数 + 币种 + 说明 + 付款人）、列表倒序；
 * P6 接入：详情 + 编辑历史（每次编辑生成一个 commit，服务端哈希链固化，见 `docs/expense-versions.md`）。
 */
@Composable
fun BillsScreen() {
    Scaffold(
        topBar = { SmallTopAppBar(title = stringResource(R.string.bills_title)) },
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
                        Text(stringResource(R.string.bills_summary))
                        Text(
                            text = stringResource(R.string.bills_summary_value),
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                }
                Card {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Text(stringResource(R.string.bills_placeholder_title))
                        Text(
                            text = stringResource(R.string.bills_placeholder_body),
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                }
                // 给悬浮的玻璃导航栏留出空间
                Spacer(modifier = Modifier.height(96.dp))
            }
        },
    )
}
