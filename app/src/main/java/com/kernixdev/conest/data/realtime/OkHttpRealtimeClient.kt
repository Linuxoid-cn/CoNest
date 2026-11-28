package com.kernixdev.conest.data.realtime

import com.kernixdev.conest.core.net.AppJson
import com.kernixdev.conest.core.net.TokenStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.TimeUnit

/** 一帧原始报文（`docs/api.md` §7.1）。 */
@Serializable
private data class RealtimeFrame(
    val type: String = "",
    val seq: Long = 0,
    val ts: String? = null,
    val data: JsonElement? = null,
)

/**
 * 真实后端的 WebSocket 通道。
 *
 * - 地址：`https://host/api/v1/` → `wss://host/api/v1/realtime`，重连时带 `?since=<lastSeq>` 续传；
 * - 认证：握手时带 `Authorization: Bearer`；
 * - 心跳：OkHttp 的 `pingInterval(30s)`；
 * - 断线：指数退避 1s → 2s → 4s → … 封顶 30s，主动断开则不再重连。
 *
 * Mock 模式下不会创建这个类（`AppGraph` 用 `MockRealtimeClient`）。
 */
class OkHttpRealtimeClient(
    private val tokenStore: TokenStore,
    private val baseUrl: String,
    private val scope: CoroutineScope,
) : RealtimeClient {

    private val _events = MutableSharedFlow<RealtimeEvent>(extraBufferCapacity = 64)
    override val events: Flow<RealtimeEvent> = _events.asSharedFlow()

    private val client = OkHttpClient.Builder()
        .pingInterval(30, TimeUnit.SECONDS)
        .build()

    private var socket: WebSocket? = null
    private var reconnectJob: Job? = null
    private var manuallyClosed = false
    private var attempt = 0
    private var lastSeq = 0L

    private val listener = object : WebSocketListener() {
        override fun onMessage(webSocket: WebSocket, text: String) {
            val frame = runCatching { AppJson.decodeFromString(RealtimeFrame.serializer(), text) }.getOrNull()
                ?: return
            if (frame.type == "pong") return
            if (frame.seq > lastSeq) lastSeq = frame.seq
            attempt = 0
            _events.tryEmit(
                RealtimeEvent(type = frame.type, seq = frame.seq, ts = frame.ts, data = frame.data),
            )
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(1000, null)
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            socket = null
            scheduleReconnect()
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            socket = null
            scheduleReconnect()
        }
    }

    override fun connect() {
        if (socket != null) return
        manuallyClosed = false
        open()
    }

    override fun disconnect() {
        manuallyClosed = true
        reconnectJob?.cancel()
        reconnectJob = null
        socket?.close(1000, "client closing")
        socket = null
    }

    private fun open() {
        if (manuallyClosed) return
        val request = Request.Builder()
            .url(realtimeUrl())
            .apply {
                tokenStore.current?.accessToken?.let { header("Authorization", "Bearer $it") }
            }
            .build()
        socket = client.newWebSocket(request, listener)
    }

    private fun scheduleReconnect() {
        if (manuallyClosed) return
        attempt += 1
        val backoff = (1_000L shl (attempt - 1).coerceIn(0, 5)).coerceAtMost(30_000L)
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            delay(backoff)
            if (!manuallyClosed && socket == null) open()
        }
    }

    private fun realtimeUrl(): String {
        val base = baseUrl.trimEnd('/')
        val wsBase = when {
            base.startsWith("https://") -> "wss://" + base.removePrefix("https://")
            base.startsWith("http://") -> "ws://" + base.removePrefix("http://")
            else -> base
        }
        val suffix = if (lastSeq > 0) "?since=$lastSeq" else ""
        return "$wsBase/realtime$suffix"
    }
}
