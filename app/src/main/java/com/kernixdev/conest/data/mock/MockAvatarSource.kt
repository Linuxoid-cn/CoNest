package com.kernixdev.conest.data.mock

/**
 * Mock 阶段的「网络头像」来源（P11）。
 *
 * 真实后端在用户上传头像后下发 `https://cdn.../avatar.jpg`；Mock 没有对象存储，
 * 这里用 DiceBear 的公开接口按用户邮箱生成一张**稳定**的卡通头像，
 * 用来验证 `AvatarBadge` → Coil 的网络加载链路（断网时自动回退首字母）。
 *
 * 只在 `conest.mockApi=true` 时生效，真实后端下 [urlFor] 根本不会被调用。
 */
internal object MockAvatarSource {

    private const val BASE_URL = "https://api.dicebear.com/9.x/avataaars/png"

    /** 邮箱 → 头像地址（同一个邮箱永远同一张图）。 */
    fun urlFor(email: String): String {
        val seed = email.substringBefore('@')
            .filter { it.isLetterOrDigit() }
            .ifBlank { "conest" }
        return "$BASE_URL?seed=$seed"
    }
}
