package com.example.beetles_app

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocketSession
import io.ktor.serialization.kotlinx.json.json
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

class DuelClient(
    private val serverUrl: String = "ws://192.168.0.11:8080/duel" //СВОЙ IP
) {
    private val json = Json {
        ignoreUnknownKeys = true
        classDiscriminator = "type"
    }

    private val http = HttpClient(OkHttp) {
        install(WebSockets)
        install(ContentNegotiation) { json(json) }
    }

    private var session: io.ktor.client.plugins.websocket.DefaultClientWebSocketSession? = null
    private var readerJob: Job? = null

    private val _incoming = MutableSharedFlow<NetMessage>(extraBufferCapacity = 128)
    val incoming: SharedFlow<NetMessage> = _incoming

    val isConnected: Boolean get() = session != null

    suspend fun connect() {
        if (session != null) return
        session = http.webSocketSession(serverUrl)
        readerJob = CoroutineScope(Dispatchers.IO).launch {
            try {
                for (frame in session!!.incoming) {
                    if (frame is Frame.Text) {
                        runCatching {
                            json.decodeFromString<NetMessage>(frame.readText())
                        }.onSuccess { _incoming.emit(it) }
                    }
                }
            } catch (_: Exception) {
                session = null
            }
        }
    }

    suspend fun send(msg: NetMessage) {
        session?.send(Frame.Text(json.encodeToString(NetMessage.serializer(), msg)))
    }

    fun close() {
        readerJob?.cancel()
        CoroutineScope(Dispatchers.IO).launch { runCatching { session?.close() } }
        session = null
    }
}