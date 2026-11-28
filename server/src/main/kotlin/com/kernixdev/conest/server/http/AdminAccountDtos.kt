package com.kernixdev.conest.server.http

import com.kernixdev.conest.server.store.StoredAdminAccount

/**
 * 后台账号表 → 接口出参：**永远不带密码哈希 / 盐**。
 *
 * 只有「新建时没填密码、由服务端生成」的那一次会把明文放进 `initialPassword`，
 * 之后任何接口都不会再返回它。
 */
fun StoredAdminAccount.toAdminAccountDto(): AdminAccountDto = AdminAccountDto(
    id = id,
    username = username,
    displayName = displayName,
    role = role,
    isSuper = isSuper,
    disabled = disabled,
    createdAt = createdAt,
    updatedAt = updatedAt,
    lastLoginAt = lastLoginAt,
    mustChangePassword = mustChangePassword,
)
