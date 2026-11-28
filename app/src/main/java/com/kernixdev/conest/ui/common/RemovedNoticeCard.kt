package com.kernixdev.conest.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kernixdev.conest.R
import com.kernixdev.conest.core.net.dto.RemovedDormDto
import com.kernixdev.conest.ui.theme.ErrorRed
import top.yukonga.miuix.kmp.basic.Button
import com.kernixdev.conest.ui.theme.AppShapes
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 「你已被移出 X」提示卡（P10）：宿舍空态里的红色提示。
 *
 * 数据来自 `GET /me/removed`：被移出后 `GET /dorms/current` 返回 2003，
 * 界面用这张卡解释「为什么突然没有宿舍了」，并直接给「重新创建 / 加入宿舍」两个出口。
 *
 * 放在宿舍空态**卡上方**（HomeScreen / DormSetupScreen 各一处），账单页不重复堆。
 */
@Composable
fun RemovedNoticeCard(
    removed: RemovedDormDto,
    onRecreate: () -> Unit,
    onJoin: () -> Unit,
) {
    Card(
        cornerRadius = AppShapes.CARD_RADIUS_DP.dp,
        colors = CardDefaults.defaultColors(
            color = ErrorRed.copy(alpha = 0.12f),
            contentColor = MiuixTheme.colorScheme.onSurface,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.dorm_removed_title),
                style = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold),
                color = ErrorRed,
            )
            Text(
                text = stringResource(
                    R.string.dorm_removed_body,
                    removed.dormName.ifBlank { stringResource(R.string.dorm_removed_unknown_dorm) },
                    removed.removedAt.take(16).replace('T', ' '),
                    removed.removedBy.ifBlank { stringResource(R.string.dorm_audit_unknown_actor) },
                ),
                style = MiuixTheme.textStyles.body2,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = onRecreate,
                    colors = ButtonDefaults.buttonColorsPrimary(),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(R.string.dorm_removed_recreate))
                }
                TextButton(
                    text = stringResource(R.string.dorm_removed_join),
                    onClick = onJoin,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}
