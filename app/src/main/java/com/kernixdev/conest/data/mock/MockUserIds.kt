package com.kernixdev.conest.data.mock

/**
 * Mock 的「用户 id」映射：邮箱 → `u_mock_<hash>`。
 *
 * 登录态（会话）、成员列表、账单付款人/作者三处必须用同一个映射，
 * 否则「付款人不是本宿舍成员（3004）」会误伤自己，版本链里的 authorId 也会对不上。
 */
internal object MockUserIds {

    fun of(email: String): String = "u_mock_${email.hashCode().toUInt().toString(16)}"
}
