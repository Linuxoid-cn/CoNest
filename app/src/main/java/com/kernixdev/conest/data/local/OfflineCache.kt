package com.kernixdev.conest.data.local

import android.content.Context
import com.kernixdev.conest.core.net.dto.ExpenseDto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/**
 * 离线缓存 + 待发队列（P16，体检 P1-2）。
 *
 * 只做两件最有用的事，不引 Room：
 * 1. **列表缓存**：最近一次成功的 `GET /expenses` 落盘；断网时直接拿它渲染（顶部标「离线」）；
 * 2. **待发队列**：记账时网络失败的草稿先落盘，下次 `refresh()` 时按原样重放
 *    （复用创建时的 `Idempotency-Key`，服务端只会落一条）。
 *
 * 文件都在 `filesDir/offline/`，纯 JSON，删掉即清空。
 */
class OfflineCache(private val context: Context) {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = false
    }

    private val dir: File get() = File(context.filesDir, "offline").apply { mkdirs() }

    private val listFile: File get() = File(dir, "expenses.json")

    private val queueFile: File get() = File(dir, "pending.json")

    // ------------------------------------------------------------------ 列表缓存

    private val listLock = Any()

    fun readExpenses(): List<ExpenseDto> = synchronized(listLock) {
        if (!listFile.isFile) return emptyList()
        runCatching {
            json.decodeFromString(CachedList.serializer(), listFile.readText(Charsets.UTF_8)).items
        }.getOrDefault(emptyList())
    }

    suspend fun writeExpenses(items: List<ExpenseDto>) = withContext(Dispatchers.IO) {
        synchronized(listLock) {
            runCatching {
                listFile.writeText(
                    json.encodeToString(CachedList.serializer(), CachedList(items.take(MAX_CACHED))),
                    Charsets.UTF_8,
                )
            }
        }
    }

    // ------------------------------------------------------------------ 待发队列

    private val queueLock = Any()

    /** 记一条待补发的记账草稿（同一 idempotencyKey 只留一条）。 */
    fun enqueue(draft: PendingExpense) = synchronized(queueLock) {
        val list = readQueue().filterNot { it.idempotencyKey == draft.idempotencyKey } + draft
        writeQueue(list.take(MAX_PENDING))
    }

    fun readQueue(): List<PendingExpense> = synchronized(queueLock) {
        if (!queueFile.isFile) return emptyList()
        runCatching {
            json.decodeFromString(PendingDb.serializer(), queueFile.readText(Charsets.UTF_8)).items
        }.getOrDefault(emptyList())
    }

    fun removePending(idempotencyKey: String) = synchronized(queueLock) {
        writeQueue(readQueue().filterNot { it.idempotencyKey == idempotencyKey })
    }

    private fun writeQueue(list: List<PendingExpense>) {
        runCatching {
            queueFile.writeText(json.encodeToString(PendingDb.serializer(), PendingDb(list)), Charsets.UTF_8)
        }
    }

    @Serializable
    private data class CachedList(val items: List<ExpenseDto> = emptyList())

    @Serializable
    private data class PendingDb(val items: List<PendingExpense> = emptyList())

    private companion object {
        /** 缓存最多 200 条：够首屏 + 翻几页，不至于把磁盘写爆。 */
        const val MAX_CACHED = 200

        /** 待发队列上限：超过就丢最旧的（避免长期离线无限增长）。 */
        const val MAX_PENDING = 50
    }
}

/** 一条「网络失败、待补发」的记账草稿（字段与 `POST /expenses` 一一对应）。 */
@Serializable
data class PendingExpense(
    val idempotencyKey: String,
    val amountMinor: Long,
    val currency: String,
    val note: String,
    val payerId: String,
    val occurredAt: String,
    val category: String = "",
    val splitMemberIds: List<String> = emptyList(),
    val createdAt: String = "",
)
