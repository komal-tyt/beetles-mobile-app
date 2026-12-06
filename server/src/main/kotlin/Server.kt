package server

import io.ktor.serialization.kotlinx.json.*
import io.ktor.server.application.*
import io.ktor.server.engine.*
import io.ktor.server.netty.*
import io.ktor.server.plugins.contentnegotiation.*
import io.ktor.server.routing.*
import io.ktor.server.websocket.*
import io.ktor.websocket.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.seconds

@Serializable
data class NetMessage(
    val action: String,
    val playerName: String = "",
    val roomId: String = "",
    val guestName: String = "",
    val round: Int = 0,
    val seed: Long = 0L,
    val settings: NetSettings? = null,
    val activePlayer: String = "",
    val bugId: Long = 0L,
    val isBonus: Boolean = false,
    val hostScore: Int = 0,
    val guestScore: Int = 0,
    val hostHits: Int = 0,
    val hostMisses: Int = 0,
    val guestHits: Int = 0,
    val guestMisses: Int = 0,
    val winnerName: String = "",
    val message: String = ""
)

@Serializable
data class NetSettings(val speed: Float, val maxCockroaches: Int, val bonusInterval: Int, val roundDuration: Int)




class Room(val id: String, val hostName: String) {
    var host: DefaultWebSocketServerSession? = null
    var guest: DefaultWebSocketServerSession? = null
    var guestName: String = ""
    var settings: NetSettings? = null
    var seed: Long = 0L
    var hostScore = 0; var guestScore = 0
    var hostHits = 0; var hostMisses = 0
    var guestHits = 0; var guestMisses = 0
    var round = 0
}

fun main() {
    embeddedServer(Netty, port = 8080, host = "0.0.0.0") {
        install(WebSockets) { pingPeriod = java.time.Duration.ofSeconds(15) }
        install(ContentNegotiation) { json() }
        routing {
            webSocket("/duel") { duelSession() }
        }
    }.start(wait = true)
}

private val rooms = ConcurrentHashMap<String, Room>()
private val json = Json { ignoreUnknownKeys = true; classDiscriminator = "type" }

private suspend fun DefaultWebSocketServerSession.duelSession() {
    println("SERVER: --- Новое WebSocket подключение ---")
    var myRoom: Room? = null
    var isHost = false

    suspend fun sendMsg(target: DefaultWebSocketServerSession?, msg: NetMessage) {
        try {
            target?.send(Frame.Text(json.encodeToString(NetMessage.serializer(), msg)))
            println("SERVER: Отправлено сообщение: ${msg::class.simpleName}")
        } catch (e: Exception) {
            println("SERVER: Ошибка при отправке: ${e.message}")
        }
    }

    try {
        for (frame in incoming) {
            if (frame !is Frame.Text) continue

            val text = frame.readText()
            println("SERVER: Получен текст: $text") // <--- ВИДИМ, ЧТО ПРИШЛО

            val msg = runCatching {
                json.decodeFromString<NetMessage>(text)
            }.onFailure {
                println("SERVER: ОШИБКА ДЕСЕРИАЛИЗАЦИИ: ${it.message}") // <--- ВИДИМ, ЕСЛИ JSON БИТЫЙ
            }.getOrNull() ?: continue

            println("SERVER: Успешно распознано сообщение: ${msg::class.simpleName}")

            when (msg.action) {
                "CreateRoom" -> {
                    println("SERVER: Создаю комнату для ${msg.playerName}")
                    val id = (1000..9999).random().toString()
                    val room = Room(id, msg.playerName)
                    room.host = this
                    room.seed = (1..1_000_000).random().toLong()
                    rooms[id] = room
                    myRoom = room; isHost = true
                    sendMsg(this, NetMessage(action = "RoomCreated", playerName = msg.playerName, roomId = id))
                }

                "JoinRoom" -> {
                    val room = rooms[msg.roomId]
                    if (room == null) {
                        sendMsg(this, NetMessage(action = "Error", message = "Room not found"))
                        continue
                    }
                    if (room.guest != null) {
                        sendMsg(this, NetMessage(action = "Error", message = "Room is full"))
                        continue
                    }
                    room.guest = this
                    room.guestName = msg.playerName
                    myRoom = room; isHost = false

                    sendMsg(room.host, NetMessage(action = "OpponentJoined", guestName = msg.playerName))
                    sendMsg(this, NetMessage(action = "OpponentJoined", guestName = room.hostName))

                    room.round = 1
                    val s = NetSettings(1f, 5, 10, 60)
                    room.settings = s
                    val start = NetMessage(action = "StartRound", round = 1, seed = room.seed, settings = s, activePlayer = room.hostName)
                    sendMsg(room.host, start)
                    sendMsg(room.guest, start)
                }

                "RoundResult" -> {
                    val room = myRoom ?: continue
                    if (isHost) {
                        room.hostScore = msg.hostScore
                        room.hostHits = msg.hostHits
                        room.hostMisses = msg.hostMisses
                    } else {
                        room.guestScore = msg.guestScore
                        room.guestHits = msg.guestHits
                        room.guestMisses = msg.guestMisses
                    }

                    val result = NetMessage(
                        action = "RoundResult",
                        round = msg.round,
                        hostScore = room.hostScore,
                        guestScore = room.guestScore,
                        hostHits = room.hostHits,
                        hostMisses = room.hostMisses,
                        guestHits = room.guestHits,
                        guestMisses = room.guestMisses
                    )
                    sendMsg(room.host, result)
                    sendMsg(room.guest, result)

                    if (msg.round == 1) {
                        room.round = 2
                        val start = NetMessage(action = "StartRound", round = 2, seed = room.seed, settings = room.settings!!, activePlayer = room.guestName)
                        sendMsg(room.host, start)
                        sendMsg(room.guest, start)
                    } else {
                        val winner = when {
                            room.hostScore > room.guestScore -> room.hostName
                            room.guestScore > room.hostScore -> room.guestName
                            else -> "Draw"
                        }
                        val over = NetMessage(action = "GameOver", winnerName = winner, hostScore = room.hostScore, guestScore = room.guestScore)
                        sendMsg(room.host, over)
                        sendMsg(room.guest, over)
                    }
                }
            }
        }
    } catch (e: Exception) {
        println("SERVER: КРИТИЧЕСКАЯ ОШИБКА: ${e.message}")
        e.printStackTrace()
    } finally {
        println("SERVER: Соединение закрыто")
        myRoom?.let { room ->
            if (isHost) room.host = null else room.guest = null
            if (room.host == null && room.guest == null) rooms.remove(room.id)
        }
    }
}