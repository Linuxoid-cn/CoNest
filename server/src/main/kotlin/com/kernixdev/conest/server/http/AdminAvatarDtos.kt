package com.kernixdev.conest.server.http

import com.kernixdev.conest.server.store.AvatarLibraryStore
import com.kernixdev.conest.server.store.StoredAvatarItem

/** 后台「默认头像」→ 出参（带可显示的相对路径）。 */
fun StoredAvatarItem.toAdminAvatarDto(store: AvatarLibraryStore): AdminAvatarDto = AdminAvatarDto(
    id = id,
    name = name,
    url = store.publicPath(this),
    mime = mime,
    sizeBytes = sizeBytes,
    enabled = enabled,
    order = order,
    createdAt = createdAt,
)
