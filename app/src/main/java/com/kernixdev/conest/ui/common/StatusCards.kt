package com.kernixdev.conest.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.kernixdev.conest.R
import com.kernixdev.conest.ui.theme.ErrorRed
import com.kernixdev.conest.ui.common.AppCard
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton

/**
 * 加载 / 空 / 错误三态的统一卡片（P7）。
 *
 * 之前每个页面各写一套（账单、详情、学校…），文案与留白都不一致；
 * 这里收成三个组件：页面只负责给出「说什么、要不要按钮」。
 */

/** 加载中 / 中性提示：一句话，不占操作位。 */
@Composable
fun StatusHintCard(text: String) {
    AppCard {
        Text(
            text = text,
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
        )
    }
}

/** 错误态：红字 + 可选「重试」。 */
@Composable
fun StatusErrorCard(
    message: String,
    onRetry: (() -> Unit)? = null,
    retryText: String = stringResource(R.string.action_retry),
) {
    AppCard {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(text = message, color = ErrorRed)
            if (onRetry != null) {
                TextButton(
                    text = retryText,
                    onClick = onRetry,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

/** 空态：标题 + 说明 + 可选主操作（例如「记一笔」「去创建宿舍」）。 */
@Composable
fun StatusEmptyCard(
    title: String,
    body: String? = null,
    actionText: String? = null,
    onAction: (() -> Unit)? = null,
) {
    AppCard {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(title)
            body?.let { Text(it) }
            if (actionText != null && onAction != null) {
                Button(
                    onClick = onAction,
                    colors = ButtonDefaults.buttonColorsPrimary(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                ) {
                    Text(actionText)
                }
            }
        }
    }
}
