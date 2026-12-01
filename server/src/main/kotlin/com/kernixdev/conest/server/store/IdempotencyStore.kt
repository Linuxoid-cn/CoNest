package com.kernixdev.conest.server.store

import kotlinx.serialization.Serializable
import java.io.File
import java.time.Instant
import java.time.OffsetDateTime

/** 一条幂等记录：某个 `Idempotency-Key` 首次落库得到的账单 id 与时间。 */
@Serializable
data class StoredIdempotencyKey(
    val expenseId: String,
    val createdAt: String,
)

@Serializable
data class IdempotencyDb(
    val keys: Map<String, StoredIdempotencyKey> = emptyMap(),
)

/**
 * `Idempotency-Key` 去重表（`<dataDir>/idempotency.json`）。
 *
 * 弱网重试/连点会带同一个 key，服务端 24h 内直接返回首次创建的账单，不写第二条。
 * 落盘而不是只放内存：重启后重试仍然不会重复记账。
 */
class IdempotencyStore(dataDir: File) {

    private val file = File(dataDir, "idempotency.json")

    private var db: IdempotencyDb = load()

    /** 24h 内命中则返回首次创建的账单 id。 */
    @Synchronized
    fun find(key: String): String? {
        val record = db.keys[key] ?: return null
        val created = runCatching { OffsetDateTime.parse(record.createdAt).toInstant() }.getOrNull()
            ?: return null
        val ageMillis = Instant.now().toEpochMilli() - created.toEpochMilli()
        if (ageMillis > TTL_MILLIS) {
            // 过期记录顺手清掉，避免文件无限增长
            db = db.copy(keys = db.keys - key)
            persist()
            return null
        }
        return record.expenseId
    }

    @Synchronized
    fun put(key: String, expenseId: String) {
        db = db.copy(
            keys = db.keys + (key to StoredIdempotencyKey(expenseId, OffsetDateTime.now().toString())),
        )
        persist()
    }

    // ------------------------------------------------------------------ 内部

    private fun load(): IdempotencyDb {
        val text = StoreFiles.read(file) ?: return IdempotencyDb()
        return runCatching {
            com.kernixdev.conest.server.http.ApiJson.json.decodeFromString(IdempotencyDb.serializer(), text)
        }.getOrDefault(IdempotencyDb())
    }

    /** P18.1：清空幂等键（后台「清空所有数据」用）。 */
    @Synchronized
    fun reset() {
        db = IdempotencyDb()
        persist()
    }

    private fun persist() {
        val text = com.kernixdev.conest.server.http.ApiJson.json.encodeToString(IdempotencyDb.serializer(), db)
        StoreFiles.writeAtomically(file, text)
    }

    private companion object {
        const val TTL_MILLIS = 24L * 60L * 60L * 1000L
    }
}
