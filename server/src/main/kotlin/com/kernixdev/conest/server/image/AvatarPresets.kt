package com.kernixdev.conest.server.image

import java.util.concurrent.ConcurrentHashMap
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * 服务端内置头像（`GET /api/v1/avatars/presets` + `GET /api/v1/avatars/preset/{n}.png`）。
 *
 * 8 张 256×256 的抽象渐变头像，纯代码生成、随进程缓存，不占仓库体积：
 * - 斜向双色渐变（每张一个色系）
 * - 一个柔和的圆形高光 + 一个大色盘
 * - 一圈细环 + 暗角，保证缩到头像大小时也不糊
 *
 * 生成一次约 1–2 ms，之后直接返回缓存的 PNG 字节。
 */
object AvatarPresets {

    /** 一张内置头像的元信息。 */
    data class Preset(val index: Int, val id: String, val name: String)

    const val SIZE = 256

    val all: List<Preset> = listOf(
        Preset(1, "preset_01", "海盐蓝"),
        Preset(2, "preset_02", "蜜桃粉"),
        Preset(3, "preset_03", "抹茶绿"),
        Preset(4, "preset_04", "星夜紫"),
        Preset(5, "preset_05", "日出橙"),
        Preset(6, "preset_06", "薄荷青"),
        Preset(7, "preset_07", "葡萄紫"),
        Preset(8, "preset_08", "沙丘黄"),
    )

    /** 每张头像的两个渐变端色 + 色盘色（ARGB）。 */
    private val palettes: Map<Int, Triple<Int, Int, Int>> = mapOf(
        1 to Triple(0xFF4C6FFF.toInt(), 0xFF7FD6FF.toInt(), 0xFFFFFFFF.toInt()),
        2 to Triple(0xFFFF8FA3.toInt(), 0xFFFFC2A8.toInt(), 0xFFFFF1F4.toInt()),
        3 to Triple(0xFF2FA36B.toInt(), 0xFFB7E28A.toInt(), 0xFFF2FFE9.toInt()),
        4 to Triple(0xFF2B2350.toInt(), 0xFF6C5CE7.toInt(), 0xFFCFC7FF.toInt()),
        5 to Triple(0xFFFF7A45.toInt(), 0xFFFFD36E.toInt(), 0xFFFFF6E0.toInt()),
        6 to Triple(0xFF19B5B0.toInt(), 0xFF8FE3D9.toInt(), 0xFFEFFFFC.toInt()),
        7 to Triple(0xFF8C4BFF.toInt(), 0xFFE0A7FF.toInt(), 0xFFFBF0FF.toInt()),
        8 to Triple(0xFFC08A3E.toInt(), 0xFFF2D79B.toInt(), 0xFFFFFBEF.toInt()),
    )

    private val cache = ConcurrentHashMap<Int, ByteArray>()

    fun byId(id: String): Preset? = all.firstOrNull { it.id == id }

    fun byFileName(file: String): Preset? {
        val index = file.substringBefore('.').toIntOrNull() ?: return null
        return all.firstOrNull { it.index == index }
    }

    /** 取（并缓存）第 [index] 张头像的 PNG 字节。 */
    fun pngOf(index: Int): ByteArray = cache.getOrPut(index) { PngEncoder.encode(SIZE, SIZE, pixelsOf(index)) }

    // ------------------------------------------------------------------ 绘制

    private fun pixelsOf(index: Int): IntArray {
        val (start, end, dish) = palettes[index] ?: palettes.getValue(1)
        val size = SIZE
        val pixels = IntArray(size * size)
        for (y in 0 until size) {
            for (x in 0 until size) {
                val u = x.toFloat() / (size - 1)
                val v = y.toFloat() / (size - 1)

                // 1) 斜向渐变底
                var r = lerpChannel(start, end, ((u + v) / 2f))
                var color = 0xFF000000.toInt() or r

                // 2) 左上柔光（径向，靠近中心更亮）
                val glow = radial(u, v, 0.30f, 0.24f, 0.62f)
                color = blend(color, 0xFFFFFFFF.toInt(), glow * 0.22f)

                // 3) 右下大色盘（半透明，形成层次）
                val circle = radial(u, v, 0.72f, 0.74f, 0.42f)
                if (circle > 0f) color = blend(color, dish, circle * 0.30f)

                // 4) 细环：半径 0.34 附近一圈，越细越利落
                val dist = hypot(u - 0.5f, v - 0.5f)
                val ring = 1f - min(1f, kotlin.math.abs(dist - 0.345f) / 0.012f)
                if (ring > 0f) color = blend(color, 0xFFFFFFFF.toInt(), ring * 0.28f)

                // 5) 暗角：越靠边越暗一点，避免大片纯色
                val vignette = radial(u, v, 0.5f, 0.5f, 0.78f)
                color = blend(color, 0xFF000000.toInt(), (1f - vignette) * 0.16f)

                pixels[y * size + x] = color
            }
        }
        return pixels
    }

    /** 以 ([cx],[cy]) 为心、半径 [radius] 的径向遮罩（0..1，边缘略作羽化）。 */
    private fun radial(u: Float, v: Float, cx: Float, cy: Float, radius: Float): Float {
        val d = hypot(u - cx, v - cy)
        if (d >= radius) return 0f
        val t = 1f - d / radius
        return t * t * (3f - 2f * t) // smoothstep，边缘更自然
    }

    /** 按 t 在两端色之间取一个通道值（只算一次 R，再补齐 G/B，避免重复解析）。 */
    private fun lerpChannel(from: Int, to: Int, t: Float): Int {
        val clamped = max(0f, min(1f, t))
        val a = ((from shr 16) and 0xFF) * (1 - clamped) + ((to shr 16) and 0xFF) * clamped
        val g = ((from shr 8) and 0xFF) * (1 - clamped) + ((to shr 8) and 0xFF) * clamped
        val b = (from and 0xFF) * (1 - clamped) + (to and 0xFF) * clamped
        return (0xFF shl 24) or
            ((a.toInt() and 0xFF) shl 16) or
            ((g.toInt() and 0xFF) shl 8) or
            (b.toInt() and 0xFF)
    }

    /** 半透明叠加：`dst = dst*(1-a) + src*a`（只作用于 RGB，alpha 保持不透明）。 */
    private fun blend(dst: Int, src: Int, alpha: Float): Int {
        val a = max(0f, min(1f, alpha))
        val r = (((dst shr 16) and 0xFF) * (1 - a) + ((src shr 16) and 0xFF) * a).toInt()
        val g = (((dst shr 8) and 0xFF) * (1 - a) + ((src shr 8) and 0xFF) * a).toInt()
        val b = ((dst and 0xFF) * (1 - a) + (src and 0xFF) * a).toInt()
        return (0xFF shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)
    }
}
