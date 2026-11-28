package com.kernixdev.conest.server.store

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * 本地 JSON 文件的读写工具。
 *
 * 写入一律「先写 .tmp，再原子替换」：进程被强杀时不会留下半截 JSON，
 * 最坏情况是保留上一次完整的快照。
 */
internal object StoreFiles {

    /** 读文本；文件不存在 / 读失败返回 null（调用方用空库兜底）。 */
    fun read(file: File): String? {
        if (!file.isFile) return null
        return runCatching { file.readText(Charsets.UTF_8) }.getOrNull()
    }

    fun writeAtomically(file: File, text: String) = writeBytesAtomically(file, text.toByteArray(Charsets.UTF_8))

    /** 二进制版本（头像 / 附件）：同样「先写 .tmp 再原子替换」。 */
    fun writeBytesAtomically(file: File, bytes: ByteArray) {
        val target = file.absoluteFile
        val dir = target.parentFile
        dir?.mkdirs()
        val temp = File(dir, target.name + ".tmp")
        temp.writeBytes(bytes)
        try {
            Files.move(
                temp.toPath(),
                target.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE,
            )
        } catch (e: Exception) {
            // 某些文件系统不支持 ATOMIC_MOVE，退化成普通替换
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }
}
