package com.shiva.nativeapp

import android.os.Handler
import android.os.Looper
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.TimeUnit
import java.net.URL

class FixerRealtime {
    private val handler = Handler(Looper.getMainLooper())
    private val client = OkHttpClient.Builder()
        .pingInterval(25, TimeUnit.SECONDS)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()

    private var socket: WebSocket? = null
    private var currentSession: FixerSession? = null
    private var eventHandler: ((String) -> Unit)? = null
    private var stopped = true
    private var reconnectAttempt = 0

    fun start(session: FixerSession, onEvent: (String) -> Unit) {
        stop()
        currentSession = session
        eventHandler = onEvent
        stopped = false
        reconnectAttempt = 0
        connect()
    }

    private fun connect() {
        val session = currentSession ?: return
        if (stopped) return
        val base = session.baseUrl.trimEnd('/')
        val parsed = runCatching { URL(base) }.getOrNull() ?: return
        val localHost = parsed.host == "127.0.0.1" || parsed.host == "localhost"
        val wsUrl = when {
            parsed.protocol == "https" -> base.replaceFirst("https://", "wss://") + "/ws"
            parsed.protocol == "http" && localHost -> base.replaceFirst("http://", "ws://") + "/ws"
            else -> return
        }
        val request = Request.Builder()
            .url(wsUrl)
            .header("Authorization", "Bearer " + session.token)
            .build()

        socket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                reconnectAttempt = 0
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                eventHandler?.invoke(text)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (response != null && (response.code == 401 || response.code == 403)) {
                    eventHandler?.invoke("{\"type\":\"session.expired\"}")
                } else {
                    scheduleReconnect()
                }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (code == 4401) {
                    eventHandler?.invoke("{\"type\":\"session.expired\"}")
                } else {
                    scheduleReconnect()
                }
            }
        })
    }

    private fun scheduleReconnect() {
        if (stopped) return
        val delay = (1000L shl reconnectAttempt.coerceAtMost(5)).coerceAtMost(30_000L)
        reconnectAttempt = (reconnectAttempt + 1).coerceAtMost(5)
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed({ connect() }, delay)
    }

    fun stop() {
        stopped = true
        handler.removeCallbacksAndMessages(null)
        socket?.close(1000, "Session ended")
        socket = null
        currentSession = null
        eventHandler = null
    }
}
