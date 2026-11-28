package com.kernixdev.conest.ui.common

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 右侧字母索引条：**按下即跳转**，按住上下滑动按手指竖直位置换字母，松手复位。
 *
 * 只做「选中字母」这一件事，滚动由调用方负责（`LazyListState.scrollToItem`）。
 * 用 [awaitEachGesture] 而不是 `detectVerticalDragGestures`：后者要等到手指移动才回调，
 * 单击索引条不会触发（列表 2.5 万条时，点一下比滑动更常用）。
 */
@Composable
fun AlphabetIndexBar(
    letters: List<String>,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var activeLetter by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = modifier
            .pointerInput(letters) {
                fun pick(y: Float) {
                    if (letters.isEmpty() || size.height <= 0) return
                    val ratio = (y / size.height).coerceIn(0f, 0.9999f)
                    val index = (ratio * letters.size).toInt().coerceIn(0, letters.lastIndex)
                    val letter = letters[index]
                    if (letter != activeLetter) {
                        activeLetter = letter
                        onSelect(letter)
                    }
                }

                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    pick(down.position.y)
                    down.consume()
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull() ?: break
                        if (!change.pressed) break
                        pick(change.position.y)
                        change.consume()
                    }
                    activeLetter = null
                }
            }
            .padding(horizontal = 4.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        letters.forEach { letter ->
            val active = letter == activeLetter
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = letter,
                    fontSize = if (active) 13.sp else 10.sp,
                    color = if (active) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onBackground,
                )
            }
        }
    }
}
