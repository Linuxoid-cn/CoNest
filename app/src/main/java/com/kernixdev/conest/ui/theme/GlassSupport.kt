package com.kernixdev.conest.ui.theme

import android.graphics.RuntimeShader
import android.os.Build

/**
 * 液态玻璃能力探测（必须保留，不可删）。
 *
 * miuix-glass 的折射 / 模糊是用 RuntimeShader（Android 13+）实现的，着色器里用了
 * `const float2 kVogel[25] = float2[25](...)` 这种数组初始化写法。部分 GPU 驱动
 * （模拟器的 GL 翻译层 / 某些厂商驱动）不接受这种写法，SkSL 编译会在绘制时抛
 * IllegalArgumentException 直接崩进程。
 *
 * 这里用一个"同款写法"的最小着色器探测一次并缓存结果：
 * 能编译就走真玻璃，不能编译就降级成不透明表面 + 纯色导航栏。
 */
object GlassSupport {

    val isAvailable: Boolean by lazy {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            false
        } else {
            runCatching {
                RuntimeShader(
                    """
                    uniform shader content;
                    half4 main(float2 coord) {
                        const float2 kVogel[3] = float2[3](float2(0.0), float2(1.0), float2(2.0));
                        return content.eval(coord + kVogel[0]);
                    }
                    """.trimIndent(),
                )
            }.isSuccess
        }
    }
}
