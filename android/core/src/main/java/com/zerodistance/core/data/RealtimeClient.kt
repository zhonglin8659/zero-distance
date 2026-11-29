package com.zerodistance.core.data

import android.os.Handler
import android.os.Looper
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.zerodistance.core.BuildConfig
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.net.URLEncoder
import kotlin.random.Random

data class WsEvent(
    val type: String,
    val message: Message? = null,
    val conversationId: Long? = null,
    val messageId: Long? = null,
    val silent: Boolean = false,
    val reason: String? = null,
    val role: String? = null,
    val transaction: Transaction? = null,
)

object RealtimeClient {
    private val handler = Handler(Looper.getMainLooper())
    private val _events = MutableSharedFlow<WsEvent>(extraBufferCapacity = 32)
    val events = _events.asSharedFlow()

    @Volatile private var socket: WebSocket? = null
    @Volatile private var shouldReconnect = true
    @Volatile private var reconnectScheduled = false
    private var reconnectAttempt = 0

    fun connect() {
        if (socket != null) return
        val token = SessionStore.token ?: return
        shouldReconnect = true
        val wsBase = BuildConfig.API_BASE_URL
            .replaceFirst("https://", "wss://")
            .replaceFirst("http://", "ws://")
            .trimEnd('/')
        val encoded = URLEncoder.encode(token, "UTF-8")
        val request = Request.Builder().url("$wsBase/api/v1/ws?token=$encoded").build()
        socket = ApiClient.wsClient.newWebSocket(request, listener)
    }

    fun disconnect() {
        shouldReconnect = false
        reconnectScheduled = false
        reconnectAttempt = 0
        handler.removeCallbacksAndMessages(null)
        socket?.close(1000, "client closed")
        socket = null
    }

    private fun scheduleReconnect() {
        if (!shouldReconnect || reconnectScheduled) return
        reconnectScheduled = true
        val backoff = minOf(30_000L, 3_000L shl minOf(reconnectAttempt, 3))
        val delayMs = backoff + Random.nextLong(0, 1_000)
        reconnectAttempt += 1
        handler.postDelayed({
            reconnectScheduled = false
            socket = null
            connect()
        }, delayMs)
    }

    private val listener = object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            reconnectScheduled = false
            reconnectAttempt = 0
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            val event = parseEvent(text) ?: return
            _events.tryEmit(event)
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            socket = null
            if (code == 4001) {
                _events.tryEmit(WsEvent("auth.failed", reason = reason))
                shouldReconnect = false
                return
            }
            scheduleReconnect()
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            socket = null
            scheduleReconnect()
        }
    }

    private fun parseEvent(text: String): WsEvent? {
        return runCatching {
            val obj = JsonParser.parseString(text).asJsonObject
            val type = obj.string("type") ?: return null
            when (type) {
                "message.new" -> WsEvent(
                    type = type,
                    message = obj.get("message")?.let {
                        ApiClient.gson.fromJson(it, Message::class.java)
                    },
                    conversationId = obj.get("message")?.asJsonObject?.long("conversation_id"),
                )
                "message.deleted" -> WsEvent(
                    type = type,
                    conversationId = obj.long("conversation_id"),
                    messageId = obj.long("message_id"),
                    silent = obj.get("silent")?.asBoolean ?: false,
                )
                "conversation.changed" -> WsEvent(
                    type = type,
                    conversationId = obj.long("conversation_id"),
                )
                "role.changed" -> WsEvent(
                    type = type,
                    role = obj.string("role"),
                )
                "user.banned" -> WsEvent(
                    type = type,
                    reason = obj.string("reason"),
                )
                "auth.failed" -> WsEvent(type = type, reason = obj.string("reason"))
                "transaction.new", "transaction.updated" -> WsEvent(
                    type = type,
                    transaction = obj.get("transaction")?.let {
                        ApiClient.gson.fromJson(it, Transaction::class.java)
                    },
                )
                else -> WsEvent(type = type)
            }
        }.getOrNull()
    }

    private fun JsonObject.string(key: String): String? =
        get(key)?.takeIf { !it.isJsonNull }?.asString

    private fun JsonObject.long(key: String): Long? =
        get(key)?.takeIf { !it.isJsonNull }?.asLong
}