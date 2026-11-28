package com.kernixdev.conest.server

import com.kernixdev.conest.server.http.ApiException
import com.kernixdev.conest.server.http.AttachFileBody
import com.kernixdev.conest.server.http.CreateExpenseBody
import com.kernixdev.conest.server.http.SettleRejectBody
import com.kernixdev.conest.server.http.SettleRequestBody
import com.kernixdev.conest.server.service.ExpenseService
import com.kernixdev.conest.server.store.DormEventTypes
import com.kernixdev.conest.server.store.DormEventStore
import com.kernixdev.conest.server.store.DormStore
import com.kernixdev.conest.server.store.ExpenseStore
import com.kernixdev.conest.server.store.FileStore
import com.kernixdev.conest.server.store.IdempotencyStore
import com.kernixdev.conest.server.store.ProfileStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * 账单服务（P15/P16）：默认垫付人、还款状态机、凭据附件、谁欠谁、催收。
 *
 * 直接用内存 store + 临时目录，不起 HTTP；链校验走 `:shared` 的 `ExpenseChain`。
 */
class ExpenseServiceTest {

    private lateinit var dir: File
    private lateinit var profiles: ProfileStore
    private lateinit var dorms: DormStore
    private lateinit var expenses: ExpenseStore
    private lateinit var events: DormEventStore
    private lateinit var files: FileStore
    private lateinit var service: ExpenseService

    private val leader = "leader@example.com"
    private val roommate = "mate@example.com"

    @Before
    fun setUp() {
        dir = Files.createTempDirectory("conest-expense-test").toFile()
        profiles = ProfileStore(dir)
        dorms = DormStore(dir)
        expenses = ExpenseStore(dir)
        events = DormEventStore(dir)
        files = FileStore(dir, ByteArray(32) { 7 })
        val idempotency = IdempotencyStore(dir)
        service = ExpenseService(dorms, expenses, profiles, idempotency, files, events)

        profiles.create(leader, "Leader", "Passw0rd123")
        profiles.create(roommate, "Mate", "Passw0rd123")
        val dorm = dorms.create(leader, "Test Dorm")
        dorms.join(roommate, dorm.id)
    }

    private fun newExpense(payerId: String = ""): String = service.create(
        viewerEmail = leader,
        idempotencyKey = null,
        body = CreateExpenseBody(amountMinor = 12_345, currency = "CNY", note = "测试", payerId = payerId),
    ).id

    @Test
    fun `empty payerId defaults to the dorm leader`() {
        val dorm = dorms.currentDormOf(leader)!!
        val dto = service.create(
            viewerEmail = leader,
            idempotencyKey = null,
            body = CreateExpenseBody(amountMinor = 100, currency = "CNY", note = "", payerId = ""),
        )
        // 付款人 = 宿舍长（转成 id）
        assertEquals(com.kernixdev.conest.server.store.UserIds.of(dorm.leaderEmail), dto.payerId)
        assertEquals("unsettled", dto.settlement.status)
    }

    @Test
    fun `settle request then confirm then reject flow`() {
        val id = newExpense()

        val pending = service.requestSettle(roommate, id, SettleRequestBody(note = "转了"))
        assertEquals("pending", pending.settlement.status)
        assertEquals("Mate", pending.settlement.requestedByName)

        val settled = service.confirmSettle(leader, id)
        assertEquals("settled", settled.settlement.status)
        assertTrue(settled.settlement.settledAt != null)

        // 已还清不能再发起 / 确认
        val again = runCatching { service.requestSettle(roommate, id, SettleRequestBody()) }.exceptionOrNull()
        assertTrue(again is ApiException)

        // 另一笔：pending → 驳回
        val id2 = newExpense()
        service.requestSettle(roommate, id2, SettleRequestBody())
        val rejected = service.rejectSettle(leader, id2, SettleRejectBody(reason = "没收到"))
        assertEquals("unsettled", rejected.settlement.status)
        assertEquals("没收到", rejected.settlement.rejectReason)
    }

    @Test
    fun `only payer or leader can confirm and reject`() {
        val id = newExpense()
        service.requestSettle(roommate, id, SettleRequestBody())
        val error = runCatching { service.confirmSettle("stranger@example.com", id) }.exceptionOrNull()
        assertTrue(error is ApiException) // 不是本宿舍成员 → 2003 / 3001
    }

    // ------------------------------------------------ 用户口径：成员提交 → **垫付人**审核

    private inline fun assertApiError(message: String = "应该被拒绝", block: () -> Unit) {
        val error = runCatching { block() }.exceptionOrNull()
        assertTrue("$message（实际：$error）", error is ApiException)
    }

    @Test
    fun `payer cannot submit and the dorm leader cannot approve on the payer's behalf`() {
        // 这笔是室友垫付的：宿舍长不是付款人
        val id = newExpense(payerId = com.kernixdev.conest.server.store.UserIds.of(roommate))

        // 垫付人不能给自己提交还款申请
        assertApiError { service.requestSettle(roommate, id, SettleRequestBody()) }

        // 欠款的宿舍长可以提交
        val pending = service.requestSettle(leader, id, SettleRequestBody(note = "已转"))
        assertEquals("pending", pending.settlement.status)

        // 但他（宿舍长）不能自己审核 —— 只有垫付人能
        assertApiError { service.confirmSettle(leader, id) }
        assertApiError { service.rejectSettle(leader, id, SettleRejectBody(reason = "不行")) }

        // 垫付人审核通过
        val settled = service.confirmSettle(roommate, id)
        assertEquals("settled", settled.settlement.status)
    }

    @Test
    fun `confirm without a pending request is refused`() {
        val id = newExpense()
        assertApiError { service.confirmSettle(leader, id) }
    }

    @Test
    fun `a member outside the split cannot submit a request`() {
        val dorm = dorms.currentDormOf(leader)!!
        val third = "third@example.com"
        profiles.create(third, "Third", "Passw0rd123")
        dorms.join(third, dorm.id)

        // 显式分摊：只有宿舍长（垫付人）和室友
        val id = service.create(
            viewerEmail = leader,
            idempotencyKey = null,
            body = CreateExpenseBody(
                amountMinor = 20_000,
                currency = "CNY",
                note = "只分给两个人",
                payerId = com.kernixdev.conest.server.store.UserIds.of(leader),
                splitMemberIds = dorm.memberEmails
                    .filter { it != third }
                    .map { com.kernixdev.conest.server.store.UserIds.of(it) },
            ),
        ).id

        assertApiError { service.requestSettle(third, id, SettleRequestBody()) }
        // 真被分摊到的人可以
        assertEquals("pending", service.requestSettle(roommate, id, SettleRequestBody()).settlement.status)
    }

    @Test
    fun `repayment overview groups to pay review and waiting with my share`() {
        val dorm = dorms.currentDormOf(leader)!!
        val memberIds = dorm.memberEmails.map { com.kernixdev.conest.server.store.UserIds.of(it) }
        // 200 元、两人分摊：室友欠 100
        val billId = service.create(
            viewerEmail = leader,
            idempotencyKey = null,
            body = CreateExpenseBody(
                amountMinor = 20_000,
                currency = "CNY",
                note = "水电",
                payerId = com.kernixdev.conest.server.store.UserIds.of(leader),
                splitMemberIds = memberIds,
            ),
        ).id

        val mate = service.repayments(roommate)
        assertEquals(1, mate.toPayCount)
        assertEquals(0, mate.toReviewCount)
        assertEquals(10_000L, mate.toPay[0].myShareMinor)
        assertEquals(10_000L, mate.owesTotals.single().totalMinor)
        assertEquals("pay", mate.toPay[0].direction)
        assertEquals("Leader", mate.toPay[0].payerName)

        // 垫付人自己：没有要还的
        assertEquals(0, service.repayments(leader).toPayCount)
        assertTrue(service.repayments(leader).toPay.isEmpty())

        // 提交后：垫付人「等我审核」，提交人「我提交的」
        service.requestSettle(roommate, billId, SettleRequestBody(note = "转了 100"))
        val leaderView = service.repayments(leader)
        assertEquals(1, leaderView.toReviewCount)
        assertEquals("Mate", leaderView.toReview.single().requestedByName)
        assertEquals("转了 100", leaderView.toReview.single().requestNote)

        val mateView = service.repayments(roommate)
        assertEquals(1, mateView.waitingCount)
        assertEquals(0, mateView.toPayCount)
        assertEquals("Leader", mateView.waiting.single().payerName)

        // 审核通过后两边都不再有待办
        service.confirmSettle(leader, billId)
        assertTrue(service.repayments(leader).items.isEmpty())
        assertTrue(service.repayments(roommate).items.isEmpty())
    }

    @Test
    fun `attachments require an uploaded owned file`() {
        val id = newExpense()
        val ticket = files.issueTicket(leader, "r.png", "image/png", 4, "expense_attachment")
        // 还没 PUT 就挂 → 拒绝
        val notUploaded = runCatching {
            service.attach(leader, id, AttachFileBody(fileId = ticket.id, name = "r.png"))
        }.exceptionOrNull()
        assertTrue(notUploaded is ApiException)

        files.putBytes(ticket.id, leader, ByteArray(4) { 1 })
        val attached = service.attach(leader, id, AttachFileBody(fileId = ticket.id, name = "r.png"))
        assertEquals(1, attached.attachments.size)
        assertTrue(attached.attachments[0].isImage)
        assertTrue(attached.attachments[0].url.contains("sig="))

        // 别人删不掉，宿舍长可以
        val denied = runCatching {
            service.detach(roommate, id, attached.attachments[0].id)
        }.exceptionOrNull()
        assertTrue(denied is ApiException)
        val detached = service.detach(leader, id, attached.attachments[0].id)
        assertEquals(0, detached.attachments.size)
    }

    @Test
    fun `debts split unpaid bills between members`() {
        // 只由宿舍长垫付的一笔 200 元、两人分摊：室友欠 100
        val dorm = dorms.currentDormOf(leader)!!
        val memberIds = dorm.memberEmails.map { com.kernixdev.conest.server.store.UserIds.of(it) }
        service.create(
            viewerEmail = leader,
            idempotencyKey = null,
            body = CreateExpenseBody(
                amountMinor = 20_000,
                currency = "CNY",
                note = "水电",
                payerId = com.kernixdev.conest.server.store.UserIds.of(leader),
                splitMemberIds = memberIds,
            ),
        )
        val debts = service.debts(leader)
        assertEquals(1, debts.items.size)
        val debt = debts.items[0]
        assertEquals("Mate", debt.fromName)
        assertEquals("Leader", debt.toName)
        assertEquals(10_000L, debt.amountMinor)

        // 已还清后不再计入
        val billId = service.list(leader, 20, null, "Asia/Shanghai").items.first().id
        service.requestSettle(roommate, billId, SettleRequestBody())
        service.confirmSettle(leader, billId)
        assertEquals(0, service.debts(leader).items.size)
    }

    @Test
    fun `remind refuses self-payment and writes an audit event`() {
        val id = newExpense() // 宿舍长垫付
        val error = runCatching { service.remind(leader, id) }.exceptionOrNull()
        assertTrue(error is ApiException)

        service.remind(roommate, id)
        val page = events.pageAll(DormEventTypes.EXPENSE_REMINDED, null, 10, null)
        assertEquals(1, page.first.size)
    }

    @Test
    fun `revoked expenses do not count in debts and cannot be settled`() {
        val id = newExpense()
        service.revoke(leader, id, 1)
        assertEquals(0, service.debts(leader).items.size)
        val error = runCatching { service.requestSettle(roommate, id, SettleRequestBody()) }.exceptionOrNull()
        assertTrue(error is ApiException)
        // 链仍然自洽
        assertTrue(service.verify(leader, id).valid)
    }
}
