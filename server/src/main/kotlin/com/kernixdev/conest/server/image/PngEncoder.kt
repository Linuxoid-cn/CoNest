package com.kernixdev.conest.server.image

import java.io.ByteArrayOutputStream
import java.util.zip.CRC32
import java.util.zip.Deflater

/**
 * 极简 PNG 编码器（零依赖）：把 ARGB 像素写成 8-bit RGBA PNG。
 *
 * 为什么自己写：服务端是「纯 Kotlin/JVM + JDK HttpServer，零第三方依赖」，
 * 而内置头像必须是一张**真实图片**——Coil 只认位图，SVG 需要额外解码器；
 * `BufferedImage` 依赖 java.desktop 与字体，精简 JRE / 容器里不一定有。
 * 这里只做 `IHDR + IDAT(zlib) + IEND` 三个块，够用且到处能跑。
 */
object PngEncoder {

    /** @param argb 行优先的 ARGB 像素（`width * height` 个）。 */
    fun encode(width: Int, height: Int, argb: IntArray): ByteArray {
        require(width > 0 && height > 0) { "尺寸必须为正" }
        require(argb.size >= width * height) { "像素数量不足" }

        // 每行：1 字节过滤类型（0 = None）+ width * 4 字节 RGBA
        val stride = width * 4 + 1
        val raw = ByteArray(stride * height)
        var offset = 0
        for (y in 0 until height) {
            raw[offset++] = 0
            for (x in 0 until width) {
                val pixel = argb[y * width + x]
                raw[offset++] = ((pixel shr 16) and 0xFF).toByte() // R
                raw[offset++] = ((pixel shr 8) and 0xFF).toByte()  // G
                raw[offset++] = (pixel and 0xFF).toByte()          // B
                raw[offset++] = ((pixel ushr 24) and 0xFF).toByte() // A
            }
        }

        val out = ByteArrayOutputStream(1 shl 16)
        out.write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)) // PNG 签名

        val ihdr = ByteArrayOutputStream()
        writeInt(ihdr, width)
        writeInt(ihdr, height)
        ihdr.write(8)     // bit depth
        ihdr.write(6)     // color type: RGBA
        ihdr.write(0)     // compression
        ihdr.write(0)     // filter
        ihdr.write(0)     // interlace
        writeChunk(out, "IHDR", ihdr.toByteArray())

        writeChunk(out, "IDAT", deflate(raw))
        writeChunk(out, "IEND", ByteArray(0))
        return out.toByteArray()
    }

    private fun deflate(raw: ByteArray): ByteArray {
        val deflater = Deflater(Deflater.BEST_COMPRESSION)
        try {
            deflater.setInput(raw)
            deflater.finish()
            val buffer = ByteArray(1 shl 16)
            val out = ByteArrayOutputStream(raw.size / 2)
            while (!deflater.finished()) {
                val n = deflater.deflate(buffer)
                if (n <= 0) break
                out.write(buffer, 0, n)
            }
            return out.toByteArray()
        } finally {
            deflater.end()
        }
    }

    private fun writeChunk(out: ByteArrayOutputStream, type: String, data: ByteArray) {
        writeInt(out, data.size)
        val typeBytes = type.toByteArray(Charsets.US_ASCII)
        out.write(typeBytes)
        out.write(data)
        val crc = CRC32().apply {
            update(typeBytes)
            update(data)
        }
        writeInt(out, crc.value.toInt())
    }

    private fun writeInt(out: ByteArrayOutputStream, value: Int) {
        out.write((value ushr 24) and 0xFF)
        out.write((value ushr 16) and 0xFF)
        out.write((value ushr 8) and 0xFF)
        out.write(value and 0xFF)
    }
}
