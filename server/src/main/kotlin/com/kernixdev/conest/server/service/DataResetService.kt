package com.kernixdev.conest.server.service

import com.kernixdev.conest.server.http.ApiCodes
import com.kernixdev.conest.server.http.ApiException
import com.kernixdev.conest.server.store.AdminAuditStore
import com.kernixdev.conest.server.store.AppReleaseStore
import com.kernixdev.conest.server.store.AvatarLibraryStore
import com.kernixdev.conest.server.store.DormEventStore
import com.kernixdev.conest.server.store.DormStore
import com.kernixdev.conest.server.store.ExpenseStore
import com.kernixdev.conest.server.store.FileStore
import com.kernixdev.conest.server.store.IdempotencyStore
import com.kernixdev.conest.server.store.MailStore
import com.kernixdev.conest.server.store.ProfileStore

/** 清空操作的入参（后台只有超管能调，且必须手打确认词）。 */
data class ResetRequest(
    val confirm: String = "",
    /** 连客户端更新的版本与 APK 一起清（默认 false：清完还能继续发版）。 */
    val includeAppReleases: Boolean = false,
    /** 连运营审计一起清（默认 true：这是「重置成一个干净的服务器」的常规预期）。 */
    val includeAdminAudit: Boolean = true,
)

/** 规模 / 结果（后台确认框显示「将要删掉多少」，清完再显示实际删了多少）。 */
data class ResetResult(
    val ok: Boolean = true,
    val users: Int = 0,
    val dorms: Int = 0,
    val expenses: Int = 0,
    val dormEvents: Int = 0,
    val adminAudits: Int = 0,
    val mailEntries: Int = 0,
    val files: Int = 0,
    val avatars: Int = 0,
    val appReleases: Int = 0,
    val message: String = "",
)

/**
 * 「清空所有数据」= 把服务端恢复成刚部署的样子（P18.1）。
 *
 * 清哪些：
 * - 用户 / 宿舍 / 账单与版本链 / 幂等键 / 宿舍审计 / 上传文件 / 后台上传的默认头像 / 邮箱验证码与日志；
 * - 运营审计默认一起清（它记录的就是刚被清掉的那些操作）；
 * - **客户端更新的版本与 APK 默认保留**（清完还能立刻发新包），需要时勾选一起清；
 * - **后台管理员账号、SMTP 配置与邮件模板、`secret.key` 一律保留** —— 不然下次就登不进来了。
 *
 * 每个 store 都有 `@Synchronized reset()`：内存与落盘文件一起清，**不需要重启服务端**。
 */
class DataResetService(
    private val profiles: ProfileStore,
    private val dorms: DormStore,
    private val expenses: ExpenseStore,
    private val idempotency: IdempotencyStore,
    private val dormEvents: DormEventStore,
    private val adminAudit: AdminAuditStore,
    private val mail: MailStore,
    private val files: FileStore,
    private val avatars: AvatarLibraryStore,
    private val appReleases: AppReleaseStore,
) {

    /** 清空前的规模（只读，不改任何数据）。 */
    fun preview(): ResetResult = ResetResult(
        users = profiles.count(),
        dorms = dorms.count(),
        expenses = expenses.count(),
        dormEvents = dormEvents.count(),
        adminAudits = adminAudit.count(),
        mailEntries = mail.logCount() + mail.countCodes(activeOnly = false),
        files = files.count(),
        avatars = avatars.all().size,
        appReleases = appReleases.all().size,
        message = "预览：不会改动任何数据",
    )

    @Synchronized
    fun reset(request: ResetRequest, actor: String, clientIp: String): ResetResult {
        if (!request.confirm.trim().equals(CONFIRM_WORD, ignoreCase = true)) {
            throw ApiException(
                ApiCodes.BAD_PARAM,
                "确认词不对：请在输入框里手打 $CONFIRM_WORD 再点确认",
            )
        }

        val before = preview()

        // 先留一条「谁清的、清了什么」—— 否则清完之后再也没有痕迹
        runCatching {
            adminAudit.append(
                action = "system.reset",
                targetType = "system",
                targetId = "all",
                targetName = "全站数据",
                summary = "$actor 清空所有业务数据（用户 ${before.users} / 宿舍 ${before.dorms} / " +
                    "账单 ${before.expenses} / 文件 ${before.files}）" +
                    if (request.includeAppReleases) "，含客户端更新版本" else "",
                before = "users=${before.users}, dorms=${before.dorms}, expenses=${before.expenses}",
                after = "empty",
                ip = clientIp,
            )
        }

        profiles.reset()
        dorms.reset()
        expenses.reset()
        idempotency.reset()
        dormEvents.reset()
        val mailRemoved = mail.resetRuntime()
        files.reset()
        avatars.reset()
        val releasesRemoved = if (request.includeAppReleases) {
            before.appReleases.also { appReleases.reset() }
        } else {
            0
        }
        val auditsRemoved = if (request.includeAdminAudit) {
            before.adminAudits.also { adminAudit.reset() }
        } else {
            0
        }

        return ResetResult(
            ok = true,
            users = before.users,
            dorms = before.dorms,
            expenses = before.expenses,
            dormEvents = before.dormEvents,
            adminAudits = auditsRemoved,
            mailEntries = mailRemoved,
            files = before.files,
            avatars = before.avatars,
            appReleases = releasesRemoved,
            message = "已清空：${before.users} 个账号 / ${before.dorms} 个宿舍 / ${before.expenses} 笔账单 / " +
                "${before.files} 个文件" +
                (if (request.includeAppReleases) " / $releasesRemoved 个客户端版本" else "") +
                "；后台账号、邮件配置、密钥保留",
        )
    }

    companion object {
        /** 手打的确认词（大小写不敏感）。 */
        const val CONFIRM_WORD = "RESET"
    }
}
