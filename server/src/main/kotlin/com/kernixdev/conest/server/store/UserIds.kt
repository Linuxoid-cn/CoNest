package com.kernixdev.conest.server.store

import com.kernixdev.conest.core.validation.ExpenseChain

/**
 * 邮箱 → 用户 id 的唯一映射：`u_` + `sha256(小写邮箱)` 的前 16 位 hex。
 *
 * 服务端没有独立的自增主键，id 由邮箱确定性地算出来，好处是：
 * 令牌、成员列表、账单付款人/作者三处天然一致，重启/清库后同一个邮箱还是同一个 id，
 * 「付款人不是本宿舍成员（3004）」不会因为映射漂移误伤自己。
 *
 * 注意：这里复用 [ExpenseChain.sha256Hex]，版本链哈希只走 `ExpenseChain`，不另写一套。
 */
object UserIds {

    fun of(email: String): String =
        "u_" + ExpenseChain.sha256Hex(email.trim().lowercase()).take(16)
}
