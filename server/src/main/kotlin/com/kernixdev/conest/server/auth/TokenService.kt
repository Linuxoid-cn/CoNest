package com.kernixdev.conest.server.auth

import com.kernixdev.conest.server.http.ApiCodes
import com.kernixdev.conest.server.http.ApiException
import com.kernixdev.conest.server.http.ApiJson
import com.kernixdev.conest.server.http.MeDto
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * 无状态令牌：服务端不存会话，令牌自己带着用户快照与过期时间，并用 HMAC 防篡改。
 *
 * 格式（accessToken / refreshToken 同构，靠类型前缀区分，互相不能冒用）：
 *
 * ```
 * <类型>.<base64url(MeDto JSON)>.<过期毫秒戳>.<HmacSHA256(密钥, "类型.payload.过期戳" 的 base64url)>
 * ```
 *
 * - 类型：`a1`（access）/ `r1`（refresh）；
 * - 密钥落盘到 `<dataDir>/secret.key`，进程重启后旧令牌仍然有效（不然每次重启都掉登录态）；
 * - 过期判据是**服务器当前时间**，客户端伪造不了（签名覆盖过期戳）；
 * - `parseAccess` 只接受 access 类型，`refresh` 接口用 `parseRefresh`，两条通道互不通用。
 */
class TokenService(
    private val secret: ByteArray,
    val accessTtlMinutes: Long,
    private val refreshTtlDays: Long = REFRESH_TTL_DAYS,
) {

    /** `expiresIn`（秒），客户端拿去做本地过期预判。 */
    val expiresInSeconds: Long get() = accessTtlMinutes * 60

    fun issueAccess(user: MeDto): String = issue(TYPE_ACCESS, user, accessTtlMinutes * 60_000L)

    fun issueRefresh(user: MeDto): String = issue(TYPE_REFRESH, user, refreshTtlDays * 86_400_000L)

    fun parseAccess(token: String?): MeDto? = parse(TYPE_ACCESS, token)

    fun parseRefresh(token: String?): MeDto? = parse(TYPE_REFRESH, token)

    /** 校验 accessToken，失败抛 `1005`（HTTP 401）。 */
    fun requireAccess(token: String?): MeDto = parseAccess(token)
        ?: throw ApiException(ApiCodes.TOKEN_INVALID, "登录状态已失效，请重新登录")

    private fun issue(type: String, user: MeDto, ttlMillis: Long): String {
        val payloadJson = ApiJson.json.encodeToString(MeDto.serializer(), user)
        val payload = base64Url(payloadJson.toByteArray(Charsets.UTF_8))
        val expiresAt = System.currentTimeMillis() + ttlMillis
        val signingInput = "$type.$payload.$expiresAt"
        return "$signingInput.${sign(signingInput)}"
    }

    private fun parse(type: String, token: String?): MeDto? {
        if (token.isNullOrBlank()) return null
        val parts = token.trim().split('.')
        if (parts.size != 4) return null
        if (parts[0] != type) return null
        val signingInput = "${parts[0]}.${parts[1]}.${parts[2]}"
        if (!constantTimeEquals(sign(signingInput), parts[3])) return null
        val expiresAt = parts[2].toLongOrNull() ?: return null
        if (expiresAt <= System.currentTimeMillis()) return null
        return runCatching {
            val json = String(Base64.getUrlDecoder().decode(parts[1]), Charsets.UTF_8)
            ApiJson.json.decodeFromString(MeDto.serializer(), json)
        }.getOrNull()
    }

    private fun sign(input: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secret, "HmacSHA256"))
        return base64Url(mac.doFinal(input.toByteArray(Charsets.UTF_8)))
    }

    private fun base64Url(bytes: ByteArray): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

    /** 定长比较，避免把签名比较变成时序侧信道。 */
    private fun constantTimeEquals(expected: String, actual: String): Boolean =
        MessageDigest.isEqual(expected.toByteArray(Charsets.UTF_8), actual.toByteArray(Charsets.UTF_8))

    companion object {

        private const val TYPE_ACCESS = "a1"
        private const val TYPE_REFRESH = "r1"
        private const val REFRESH_TTL_DAYS = 30L
        private const val SECRET_FILE = "secret.key"

        /**
         * 读取 HMAC 密钥；不存在就生成 32 字节随机数并落盘（`<dataDir>/secret.key`）。
         *
         * 这样重启后旧令牌还能校验，不需要客户端重新登录。
         */
        fun loadOrCreateSecret(dataDir: File): ByteArray {
            val file = File(dataDir, SECRET_FILE)
            if (file.isFile) {
                val text = runCatching { file.readText(Charsets.UTF_8).trim() }.getOrDefault("")
                if (text.isNotEmpty()) {
                    val decoded = runCatching { Base64.getDecoder().decode(text) }.getOrNull()
                    if (decoded != null && decoded.size >= 16) return decoded
                }
            }
            val secret = ByteArray(32).also { SecureRandom().nextBytes(it) }
            file.parentFile?.mkdirs()
            file.writeText(Base64.getEncoder().encodeToString(secret), Charsets.UTF_8)
            return secret
        }
    }
}
