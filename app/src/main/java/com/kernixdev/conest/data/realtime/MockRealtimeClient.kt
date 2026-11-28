package com.kernixdev.conest.data.realtime

import com.kernixdev.conest.data.mock.MockDormRecord
import com.kernixdev.conest.data.mock.MockDormStore
import com.kernixdev.conest.data.mock.MockExpenseStore
import com.kernixdev.conest.data.mock.MockUserIds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Mock 的实时通道：定时器模拟真实推送，验证「假推送能触发刷新 / 通知」。
 *
 * 两类事件：
 * - 每 [MEMBER_INTERVAL_MS]：给当前宿舍「加一个室友」并发 `member.joined`（上限 [MAX_MEMBERS]）；
 * - 每 [EXPENSE_INTERVAL_MS]：让一位室友「记一笔账」并发 `expense.created`
 *   （带 `actorId` = 记账人，客户端据此区分「别人记的账」才弹通知）。
 *
 * 为什么真的改数据：如果只发空事件，界面刷新看不出效果。所以这里真的往
 * `MockDormStore` / `MockExpenseStore` 里写，界面收到事件后重拉就能看到新成员 / 新账单。
 */
class MockRealtimeClient(
    private val dormStore: MockDormStore,
    private val expenseStore: MockExpenseStore,
    private val emailProvider: () -> String?,
    private val displayNameOf: (String) -> String,
    private val scope: CoroutineScope,
) : RealtimeClient {

    private val _events = MutableSharedFlow<RealtimeEvent>(extraBufferCapacity = 16)
    override val events: Flow<RealtimeEvent> = _events.asSharedFlow()

    private var job: Job? = null
    private var seq = 0L

    /** 本次连接里已经「造」出的示例账单数（上限 [MAX_SAMPLE_EXPENSES]，防止刷爆 Mock 数据）。 */
    private var generatedExpenses = 0

    override fun connect() {
        if (job != null) return
        job = scope.launch {
            var tick = 0
            while (isActive) {
                delay(MEMBER_INTERVAL_MS)
                tick += 1
                val email = emailProvider() ?: continue
                val dorm = dormStore.currentDormOf(email) ?: continue
                if (tick % EXPENSE_EVERY_TICKS == 0) emitExpense(dorm.id, dorm.memberEmails, email)
                joinRoommate(dorm)
            }
        }
    }

    /** 加一个室友并发 `member.joined`（`data.member` 带 id / 昵称，客户端用来显示通知文案）。 */
    private suspend fun joinRoommate(dorm: MockDormRecord) {
        if (dorm.memberEmails.size >= MAX_MEMBERS) return
        seq += 1
        val guestEmail = "roommate$seq@conest.local"
        if (dorm.memberEmails.any { it.equals(guestEmail, ignoreCase = true) }) return
        val updated = dormStore.join(guestEmail, dorm.id) ?: return
        val nickname = displayNameOf(guestEmail)
        _events.emit(
            RealtimeEvent(
                type = RealtimeEventType.MEMBER_JOINED,
                seq = seq,
                ts = updated.joinedAt[guestEmail],
                data = buildJsonObject {
                    put(
                        "member",
                        buildJsonObject {
                            put("id", MockUserIds.of(guestEmail))
                            put("nickname", nickname)
                        },
                    )
                },
            ),
        )
    }

    /** 让一位「不是自己」的室友记一笔账并发 `expense.created`（带 `actorId`）。 */
    private suspend fun emitExpense(
        dormId: String,
        memberEmails: List<String>,
        selfEmail: String,
    ) {
        // 只造前几笔，避免 Mock 挂一晚上把账单刷爆（演示通知够用）
        if (generatedExpenses >= MAX_SAMPLE_EXPENSES) return
        val payer = memberEmails.firstOrNull { !it.equals(selfEmail, ignoreCase = true) } ?: return
        val sample = SAMPLE_EXPENSES[generatedExpenses % SAMPLE_EXPENSES.size]
        val record = expenseStore.addGenerated(
            dormId = dormId,
            payerEmail = payer,
            authorEmail = payer,
            amountMinor = sample.amountMinor,
            note = sample.note,
            category = sample.category,
            splitEmails = memberEmails,
        )
        generatedExpenses += 1
        seq += 1
        _events.emit(
            RealtimeEvent(
                type = RealtimeEventType.EXPENSE_CREATED,
                seq = seq,
                ts = record.createdAt,
                data = buildJsonObject {
                    put(
                        "expense",
                        buildJsonObject {
                            put("id", record.id)
                            put("amountMinor", record.amountMinor)
                            put("currency", record.currency)
                            put("note", record.note)
                            put("payerId", MockUserIds.of(payer))
                            put("payerName", displayNameOf(payer))
                            // Mock 的「操作者」就是记账人（真实后端由服务端填当前登录者）
                            put("actorId", MockUserIds.of(payer))
                            put("occurredAt", record.occurredAt)
                        },
                    )
                },
            ),
        )
    }

    override fun disconnect() {
        job?.cancel()
        job = null
    }

    /** Mock 造的示例账单（金额是整数「分」）。 */
    private data class SampleExpense(val amountMinor: Long, val note: String, val category: String)

    private companion object {
        /** 每 15s 加一个室友（最多到 [MAX_MEMBERS]）。 */
        const val MEMBER_INTERVAL_MS = 15_000L
        const val MAX_MEMBERS = 4

        /** 每 2 个 tick（30s）让室友记一笔账，最多 [MAX_SAMPLE_EXPENSES] 笔。 */
        const val EXPENSE_EVERY_TICKS = 2
        const val MAX_SAMPLE_EXPENSES = 3

        val SAMPLE_EXPENSES = listOf(
            SampleExpense(2_380L, "外卖", "meal"),
            SampleExpense(5_600L, "宿舍日用品", "daily"),
            SampleExpense(12_000L, "水电费", "water_electricity"),
            SampleExpense(3_500L, "奶茶", "meal"),
        )
    }
}
