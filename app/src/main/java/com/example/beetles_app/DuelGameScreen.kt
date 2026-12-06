package com.example.beetles_app

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.random.Random

enum class DuelPhase { WAITING, PLAYING, OPPONENT_TURN, ROUND_END, GAME_OVER }

@Composable
fun DuelGameScreen(
    roomId: String,
    isHost: Boolean,
    onExit: () -> Unit,
    viewModel: GameViewModel = koinViewModel()
) {
    val client = remember { DuelClient() }
    val scope = rememberCoroutineScope()
    val myName = RegistrationScreenLogic.state.firstName

    val bugs = remember { mutableStateListOf<Bug>() }
    var phase by remember { mutableStateOf(DuelPhase.WAITING) }
    var round by remember { mutableStateOf(0) }
    var activePlayer by remember { mutableStateOf("") }
    var myScore by remember { mutableStateOf(0) }
    var oppScore by remember { mutableStateOf(0) }
    var oppName by remember { mutableStateOf("") }
    var winner by remember { mutableStateOf("") }
    var settings by remember { mutableStateOf(NetSettings(1f, 5, 10, 60)) }
    var lastRoundSent by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        runCatching { client.connect() }
        // Подключаемся к комнате заново (на случай если сокет переподключился)
        client.send(NetMessage(action = "JoinRoom", roomId = roomId, playerName = myName))

        client.incoming.collect { msg ->
            when (msg.action) {
                "StartRound" -> {
                    round = msg.round
                    activePlayer = msg.activePlayer
                    settings = msg.settings ?: NetSettings(1f, 5, 10, 60)
                    lastRoundSent = false

                    SettingsLogic.updateSettings(
                        speed = settings.speed,
                        maxCockroaches = settings.maxCockroaches,
                        bonusInterval = settings.bonusInterval,
                        roundDuration = settings.roundDuration
                    )

                    val rnd = Random(msg.seed + msg.round)
                    bugs.clear()
                    repeat(settings.maxCockroaches) { i ->
                        bugs.add(randomBugAwayFromOthers(rnd, bugs, i.toLong()))
                    }

                    viewModel.restart()
                    phase = if (msg.activePlayer == myName) DuelPhase.PLAYING
                    else DuelPhase.OPPONENT_TURN
                }

                "RoundResult" -> {
                    if (isHost) { myScore = msg.hostScore; oppScore = msg.guestScore }
                    else        { myScore = msg.guestScore; oppScore = msg.hostScore }
                    phase = DuelPhase.ROUND_END
                }

                "GameOver" -> {
                    myScore = if (isHost) msg.hostScore else msg.guestScore
                    oppScore = if (isHost) msg.guestScore else msg.hostScore
                    winner = msg.winnerName
                    phase = DuelPhase.GAME_OVER
                }

                "OpponentJoined" -> oppName = msg.guestName
                else -> {}
            }
        }
    }

    DisposableEffect(Unit) { onDispose { client.close() } }

    LaunchedEffect(viewModel.timeLeft, phase) {
        if (phase == DuelPhase.PLAYING && viewModel.timeLeft <= 0 && !lastRoundSent) {
            lastRoundSent = true
            scope.launch(Dispatchers.IO) {
                client.send(
                    NetMessage(
                        action = "RoundResult",
                        round = round,
                        hostScore = if (isHost) viewModel.score else 0,
                        guestScore = if (isHost) 0 else viewModel.score,
                        hostHits = if (isHost) viewModel.hits else 0,
                        hostMisses = if (isHost) viewModel.misses else 0,
                        guestHits = if (isHost) 0 else viewModel.hits,
                        guestMisses = if (isHost) 0 else viewModel.misses
                    )
                )
            }
        }
    }

    LaunchedEffect(round, phase) {
        if (phase != DuelPhase.PLAYING && phase != DuelPhase.OPPONENT_TURN) return@LaunchedEffect
        while (true) {
            delay(16)
            bugs.forEachIndexed { index, bug ->
                var vx = bug.vx
                var vy = bug.vy
                var x = bug.x + vx
                var y = bug.y + vy
                val half = bug.size / 2f
                if (x < half) { x = half; vx = abs(vx) }
                if (x > 1f - half) { x = 1f - half; vx = -abs(vx) }
                if (y < half) { y = half; vy = abs(vy) }
                if (y > 1f - half) { y = 1f - half; vy = -abs(vy) }
                bugs[index] = bug.copy(x = x, y = y, vx = vx, vy = vy)
            }
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(Color(0xFF25344a))) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        val density = LocalDensity.current

        Box(
            Modifier.fillMaxSize().pointerInput(phase, bugs.size) {
                if (phase != DuelPhase.PLAYING) return@pointerInput
                detectTapGestures { offset ->
                    val hit = bugs.firstOrNull { bug ->
                        val r = bug.size * w / 2f
                        val dx = offset.x - bug.x * w
                        val dy = offset.y - bug.y * h
                        dx * dx + dy * dy < r * r
                    }
                    if (hit != null) {
                        bugs.remove(hit)
                        viewModel.addScore(hit.type.score)
                        scope.launch(Dispatchers.IO) {
                            client.send(NetMessage(action = "PlayerTap", round = round, bugId = hit.id, isBonus = false))
                        }
                    } else {
                        viewModel.addMiss()
                    }
                }
            }
        ) {
            bugs.forEach { bug ->
                val sizePx = bug.size * w
                with(density) {
                    val angle = Math.toDegrees(
                        Math.atan2(bug.vy.toDouble(), bug.vx.toDouble())
                    ).toFloat() + 90f
                    Image(
                        painter = painterResource(bug.type.imageRes),
                        contentDescription = null,
                        modifier = Modifier
                            .offset(
                                (bug.x * w - sizePx / 2f).toDp(),
                                (bug.y * h - sizePx / 2f).toDp()
                            )
                            .size(sizePx.toDp())
                            .rotate(angle)
                    )
                }
            }
        }

        Column(
            Modifier.align(Alignment.TopCenter).padding(top = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("Round $round", color = Color(0xFFFDFDFD), fontSize = 18.sp)
            Text("You: $myScore | $oppName: $oppScore", color = Color(0xFF9BB0C4), fontSize = 16.sp)
            Text("Time: ${viewModel.timeLeft}s", color = Color(0xFFFDFDFD), fontSize = 16.sp)
        }
        if (phase == DuelPhase.OPPONENT_TURN) {
            Box(Modifier.fillMaxSize().background(Color(0xCC25344A)), contentAlignment = Alignment.Center) {
                Text("Opponent's turn...", color = Color(0xFFFDFDFD), fontSize = 24.sp)
            }
        }

        if (phase == DuelPhase.ROUND_END) {
            Box(Modifier.fillMaxSize().background(Color(0xCC25344A)), contentAlignment = Alignment.Center) {
                Text("Round $round finished.\nNext round loading...", color = Color(0xFFFDFDFD), fontSize = 20.sp, textAlign = TextAlign.Center)
            }
        }

        if (phase == DuelPhase.GAME_OVER) {
            AlertDialog(
                onDismissRequest = {},
                title = {
                    Text(
                        when {
                            winner == "Draw" -> "Draw!"
                            winner == myName -> "You win!"
                            else -> "You lose"
                        }
                    )
                },
                text = {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("You: $myScore")
                        Text("$oppName: $oppScore")
                        Text("Winner: $winner")
                    }
                },
                confirmButton = {
                    Button(onClick = onExit) { Text("Exit") }
                }
            )
        }
    }
}