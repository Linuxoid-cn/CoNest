package com.kernixdev.conest.data.realtime

import com.kernixdev.conest.data.mock.MockDormStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Mock 的实时通道：定时器每 [PUSH_INTERVAL_MS] 给当前宿舍「加一个室友」并发 `member.joined`。
 *
 * 为什么不只是发个空事件：验收要求「假推送能触发刷新」，
 * 如果名单本身不变，刷新看不出效果。所以 Mock 会真的往 `MockDormStore` 里加成员（上限 [MAX_MEMBERS]），
 * 界面收到事件 → 重新拉成员列表 → 列表真的多出一行。
 */
class MockRealtimeClient(
    private val dormStore: MockDormStore,
    private val emailProvider: () -> String?,
    private val scope: CoroutineScope,
) : RealtimeClient {

    private val _events = MutableSharedFlow<RealtimeEvent>(extraBufferCapacity = 16)
    override val events: Flow<RealtimeEvent> = _events.asSharedFlow()

    private var job: Job? = null
    private var seq = 0L

    override fun connect() {
        if (job != null) return
        job = scope.launch {
            while (isActive) {
                delay(PUSH_INTERVAL_MS)
                val email = emailProvider() ?: continue
                val dorm = dormStore.currentDormOf(email) ?: continue
                if (dorm.memberEmails.size >= MAX_MEMBERS) continue

                seq += 1
                val guestEmail = "roommate$seq@conest.local"
                if (guestEmail in dorm.memberEmails) continue
                val updated = dormStore.join(guestEmail, dorm.id) ?: continue
                _events.emit(
                    RealtimeEvent(
                        type = RealtimeEventType.MEMBER_JOINED,
                        seq = seq,
                        ts = updated.joinedAt[guestEmail],
                    ),
                )
            }
        }
    }

    override fun disconnect() {
        job?.cancel()
        job = null
    }

    private companion object {
        const val PUSH_INTERVAL_MS = 15_000L
        const val MAX_MEMBERS = 4
    }
}
