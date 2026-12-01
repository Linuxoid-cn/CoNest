package com.kernixdev.conest.ui.common

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.kernixdev.conest.R
import com.kernixdev.conest.core.i18n.AppLanguage
import com.kernixdev.conest.core.i18n.AppPrefs
import com.kernixdev.conest.core.i18n.findActivity
import top.yukonga.miuix.kmp.basic.Surface
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 语言切换的共用件（P18.1）。
 *
 * 登录前的页面也需要能换语言，所以 [LanguageSwitcherButton] + [LanguagePickerDialog]
 * 放在 `ui/common` 里：登录页右上角一个胶囊、设置页「语言」行、以后任何地方都能复用。
 */
@Composable
fun LanguageSwitcherButton(
    language: AppLanguage,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MiuixTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(50),
        color = scheme.surfaceContainerHigh,
        contentColor = scheme.primary,
        shadowElevation = 0.dp,
        modifier = modifier.clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 小地球：用两个圆点 + 十字画，避免依赖图标库里不存在的名字
            Box(
                modifier = Modifier
                    .size(14.dp)
                    .clip(CircleShape)
                    .background(scheme.primary.copy(alpha = 0.22f)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "文",
                    style = TextStyle(fontSize = 8.sp, fontWeight = FontWeight.SemiBold),
                    color = scheme.primary,
                )
            }
            Text(
                text = language.nativeName,
                style = MiuixTheme.textStyles.footnote1,
            )
        }
    }
}

/** 语言单选弹窗（登录页与设置页共用）。 */
@Composable
fun LanguagePickerDialog(
    language: AppLanguage,
    onPick: (AppLanguage) -> Unit,
    onDismiss: () -> Unit,
) {
    OptionPickerDialog(
        title = stringResource(R.string.settings_language_title),
        hint = stringResource(R.string.settings_language_hint),
        options = AppLanguage.entries.map { it.nativeName to (it == language) },
        onPick = { index -> onPick(AppLanguage.entries[index]) },
        onDismiss = onDismiss,
    )
}

/**
 * 通用单选弹窗（语言 / 更新通道 / 以后的选择器都用它）。
 *
 * 不用 Miuix 的 RadioButton：它的签名在几个 rc 版本之间变过，这里自己画圆点，
 * 视觉与设置行一致，也不会因为库升级编译失败。
 */
@Composable
fun OptionPickerDialog(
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
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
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

/**
 * 落盘 + 立刻生效：写偏好 → 重建 Activity（新的 `attachBaseContext` 用新语言包 Configuration）。
 *
 * 放在 common 里，登录页和设置页都调这一个，避免两处各写一遍。
 */
fun switchLanguage(context: Context, language: AppLanguage) {
    if (AppPrefs.language(context) == language) return
    AppPrefs.setLanguage(context, language)
    context.findActivity()?.recreate()
}
