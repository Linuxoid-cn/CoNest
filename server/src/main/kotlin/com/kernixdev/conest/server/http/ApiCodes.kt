package com.kernixdev.conest.server.http

/**
 * 业务错误码（`docs/api.md` §1.1）。
 *
 * 统一响应包里 `code != 0` 表示业务失败；HTTP 状态码同时尽量语义化，
 * 客户端优先看 `code`，只有网关级失败才没有响应包。
 */
object ApiCodes {

    const val OK = 0

    /** 参数不合法。 */
    const val BAD_PARAM = 1001

    /** 邮箱已注册。 */
    const val EMAIL_TAKEN = 1002

    /** 邮箱验证码错误或已过期。 */
    const val BAD_CODE = 1003

    /** 邮箱或密码错误。 */
    const val BAD_CREDENTIALS = 1004

    /** accessToken 失效。 */
    const val TOKEN_INVALID = 1005

    /** 验证码发送过于频繁。 */
    const val TOO_FREQUENT = 1006

    /** 无权执行该操作（不是文件所有者 / 不是付款人 / 不是宿舍长）。 */
    const val FORBIDDEN = 1007

    /** 用户已在其他宿舍。 */
    const val ALREADY_IN_DORM = 2001

    /** 邀请码无效。 */
    const val INVALID_INVITE = 2002

    /** 当前没有宿舍。 */
    const val NO_DORM = 2003

    /** 邀请码已过期（码本身有效，但超过宿舍长设置的有效期）。 */
    const val INVITE_EXPIRED = 2004

    /** 账单不存在。 */
    const val EXPENSE_NOT_FOUND = 3001

    /** 版本冲突（`expectedVersion` 不是当前版本）。 */
    const val VERSION_CONFLICT = 3002

    /** 金额不合法。 */
    const val BAD_AMOUNT = 3003

    /** 付款人 / 分摊成员不是本宿舍成员。 */
    const val NOT_MEMBER = 3004

    /** 不是宿舍长。 */
    const val NOT_LEADER = 3005

    /** 账单已作废。 */
    const val EXPENSE_REVOKED = 3006

    /** 当前结算状态不允许这个动作（例如已还清又想再确认一次）。 */
    const val SETTLE_INVALID = 3007

    /** 附件数量超上限（单笔账单最多 6 个）。 */
    const val ATTACHMENT_LIMIT = 3008

    /** 上传票据失效（大小不在 (0, 5MB]）。 */
    const val UPLOAD_TICKET_INVALID = 4001

    /** 文件超过 5 MB。 */
    const val FILE_TOO_LARGE = 4002

    /** 服务端内部错误。 */
    const val INTERNAL = 5000

    /** 实时通道（WebSocket）本期未实现：HTTP 501。 */
    const val REALTIME_NOT_IMPLEMENTED = 501

    /** 路径不存在（网关级，不是业务码）。 */
    const val NOT_FOUND = 404

    /** 业务码 → HTTP 状态码。 */
    fun httpStatus(code: Int): Int = when (code) {
        OK -> 200
        BAD_PARAM, BAD_CODE, BAD_AMOUNT, NOT_MEMBER, UPLOAD_TICKET_INVALID, SETTLE_INVALID -> 400
        BAD_CREDENTIALS, TOKEN_INVALID -> 401
        NOT_LEADER, FORBIDDEN -> 403
        INVALID_INVITE, NO_DORM, EXPENSE_NOT_FOUND, NOT_FOUND -> 404
        INVITE_EXPIRED -> 410
        EMAIL_TAKEN, ALREADY_IN_DORM, VERSION_CONFLICT, EXPENSE_REVOKED, ATTACHMENT_LIMIT -> 409
        FILE_TOO_LARGE -> 413
        TOO_FREQUENT -> 429
        INTERNAL -> 500
        REALTIME_NOT_IMPLEMENTED -> 501
        else -> 400
    }
}
