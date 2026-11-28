package com.kernixdev.conest.core.validation

import java.security.MessageDigest

/**
 * 一条账单 commit 的规范化载荷（`docs/expense-versions.md` §2）。
 *
 * 与网络 DTO、Mock 存储解耦：只要能把「一版账单」填成这个结构，
 * 就能用同一套算法算 hash / 校验整链 —— 服务端（Mock）、界面（本地校验）共用。
 */
data class ExpenseCommitPayload(
    val expenseId: String,
    val version: Int,
    val authorId: String,
    val createdAt: String,
    /** `create` / `edit`（后续若加撤回走 `revoke`，不删历史）。 */
    val op: String,
    /** 本次实际变化的字段名，按字段名升序。 */
    val fields: List<String>,
    val prevHash: String,
    val amountMinor: Long,
    val currency: String,
    val note: String,
    val occurredAt: String,
    val payerId: String,
)

/** 载荷 + 它自称的 hash，用于整链校验。 */
data class ExpenseCommitEntry(
    val payload: ExpenseCommitPayload,
    val hash: String,
)

/** 链校验结果：`brokenAtVersion` 是第一个不自洽的版本号（`null` = 全链通过）。 */
data class ExpenseChainResult(
    val valid: Boolean,
    val checkedVersions: Int,
    val brokenAtVersion: Int?,
)

/**
 * 账单版本链的规范化与哈希（`docs/expense-versions.md` §3 的可执行实现）。
 *
 * 规范摘要：
 * - canonical JSON：键按 Unicode 码点升序、分隔符只有 `,` 与 `:`、非 ASCII 原样保留；
 * - 哈希输入是 commit 去掉 `hash` 后的 canonical JSON，UTF-8 字节；
 * - `hash = "sha256:" + hex`；`version == 1` 的 `prevHash` 是 64 个 0。
 *
 * 为什么手写字节序列而不是用 kotlinx.serialization：默认按字段声明顺序输出，
 * 与规范里的键序不一致，算出来的 hash 对不上 `tools/expense_chain_ref.py`。
 *
 * 已用文档 §3.2 的测试向量逐字节核对（v1 = `sha256:e64d612b…`）。
 */
object ExpenseChain {

    /** §3.1 创世值。 */
    const val GENESIS_PREV_HASH: String =
        "sha256:0000000000000000000000000000000000000000000000000000000000000000"

    /** create commit 的 `change.fields`：五个快照字段按字段名升序。 */
    val CREATE_FIELDS: List<String> = listOf(
        "amountMinor",
        "currency",
        "note",
        "occurredAt",
        "payerId",
    )

    /**
     * 字节序列（键已按升序排好，不能改顺序）：
     * `authorId` → `change{fields,op}` → `createdAt` → `expenseId` → `prevHash` → `snapshot` → `version`
     */
    fun canonical(payload: ExpenseCommitPayload): String = buildString {
        append("{\"authorId\":").append(quote(payload.authorId))
        append(",\"change\":{\"fields\":[")
        append(payload.fields.joinToString(",") { quote(it) })
        append("],\"op\":").append(quote(payload.op))
        append("}")
        append(",\"createdAt\":").append(quote(payload.createdAt))
        append(",\"expenseId\":").append(quote(payload.expenseId))
        append(",\"prevHash\":").append(quote(payload.prevHash))
        append(",\"snapshot\":{")
        append("\"amountMinor\":").append(payload.amountMinor)
        append(",\"currency\":").append(quote(payload.currency))
        append(",\"note\":").append(quote(payload.note))
        append(",\"occurredAt\":").append(quote(payload.occurredAt))
        append(",\"payerId\":").append(quote(payload.payerId))
        append("}")
        append(",\"version\":").append(payload.version)
        append("}")
    }

    fun hash(payload: ExpenseCommitPayload): String = "sha256:" + sha256Hex(canonical(payload))

    /**
     * 按 version 升序校验整条链：`prevHash` 必须等于上一版 hash（v1 用创世值），
     * 且每一版自称的 hash 必须等于由自身内容重算出来的值。
     *
     * 不做分页：调用方传入该账单的**全部** commit。
     */
    fun verify(expenseId: String, entries: List<ExpenseCommitEntry>): ExpenseChainResult {
        var prev = GENESIS_PREV_HASH
        var checked = 0
        for (entry in entries.sortedBy { it.payload.version }) {
            checked += 1
            val payload = entry.payload
            if (payload.expenseId != expenseId || payload.prevHash != prev) {
                return ExpenseChainResult(false, checked, payload.version)
            }
            if (hash(payload) != entry.hash) {
                return ExpenseChainResult(false, checked, payload.version)
            }
            prev = entry.hash
        }
        return ExpenseChainResult(true, checked, null)
    }

    fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { byte -> "%02x".format(byte.toInt() and 0xFF) }
    }

    /**
     * 字符串转义：与 Python `json.dumps(..., ensure_ascii=False)` 一致，
     * 只转义 `"`、`\` 与 U+0000–U+001F（控制字符走短转义或 `\u00XX`）。
     */
    private fun quote(value: String): String = buildString {
        append('"')
        value.forEach { char ->
            when {
                char == '"' -> append("\\\"")
                char == '\\' -> append("\\\\")
                char == '\b' -> append("\\b")
                char == '\u000C' -> append("\\f")
                char == '\n' -> append("\\n")
                char == '\r' -> append("\\r")
                char == '\t' -> append("\\t")
                char < ' ' -> append("\\u%04x".format(char.code))
                else -> append(char)
            }
        }
        append('"')
    }
}
