package com.kernixdev.conest.data.realtime

import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.JsonElement

/**
 * 实时通道事件（`WS /realtime` 的一帧）。
 *
 * `docs/api.md` §7：`{ "type": "member.joined", "seq": 1024, "ts": "...", "data": {} }`
 * 这里 `data` 保留原始 JSON —— 客户端只需要知道「什么变了」，具体数据按需再拉接口。
 */
data class RealtimeEvent(
    val type: String,
    val seq: Long = 0,
    val ts: String? = null,
    val data: JsonElement? = null,
)

/**
 * 实时通道抽象。
 *
 * - 真实后端：`OkHttpRealtimeClient`（WebSocket，带 Bearer，断线指数退避重连）。
 * - Mock 阶段：`MockRealtimeClient`（定时器模拟 `member.joined`，让「假推送触发刷新」可验证）。
 *
 * 连接由界面生命周期控制（`MainScreen` 的 `DisposableEffect`），登出即断开。
 */
interface RealtimeClient {

    val events: Flow<RealtimeEvent>

    fun connect()

    fun disconnect()
}

/** 事件类型常量，避免各处写错字符串。 */
object RealtimeEventType {
    const val MEMBER_JOINED = "member.joined"
    const val MEMBER_UPDATED = "member.updated"
    const val DORM_UPDATED = "dorm.updated"
    const val EXPENSE_CREATED = "expense.created"
    const val EXPENSE_EDITED = "expense.edited"
}
