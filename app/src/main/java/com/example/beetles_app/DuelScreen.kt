package com.example.beetles_app

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioAttributes
import android.media.SoundPool
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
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

enum class DuelState { LOBBY, WAITING, PLAYING, GAME_OVER }

@Composable
fun DuelScreen(
    onBack: () -> Unit,
    viewModel: GameViewModel = koinViewModel()
) {
    val client = remember { DuelClient() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    var currentState by remember { mutableStateOf(DuelState.LOBBY) }
    var statusText by remember { mutableStateOf("Введите имя и создайте/подключитесь к комнате") }

    var myName by rememberSaveable { mutableStateOf("") }
    var roomCode by rememberSaveable { mutableStateOf("") }
    var isHost by rememberSaveable { mutableStateOf(false) }

    val bugs = remember { mutableStateListOf<Bug>() }
    val bonuses = remember { mutableStateListOf<Bonus>() }
    var round by remember { mutableStateOf(1) }
    var myScore by remember { mutableStateOf(0) }
    var oppScore by remember { mutableStateOf(0) }
    var oppName by remember { mutableStateOf("Соперник") }
    var winner by remember { mutableStateOf("") }
    var settings by remember { mutableStateOf(NetSettings(1f, 5, 10, 60)) }
    var lastRoundSent by remember { mutableStateOf(false) }
    var waitText by remember { mutableStateOf("Ожидайте...") }
    var goldPrice by remember { mutableStateOf(7500f) }

    var myHits by remember { mutableStateOf(0) }
    var myMisses by remember { mutableStateOf(0) }
    var oppHits by remember { mutableStateOf(0) }
    var oppMisses by remember { mutableStateOf(0) }

    val sensorManager = remember { context.getSystemService(Context.SENSOR_SERVICE) as SensorManager }
    val accelerometer = remember { sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) }
    var accelX by remember { mutableFloatStateOf(0f) }
    var accelY by remember { mutableFloatStateOf(0f) }
    var tiltModeActive by remember { mutableStateOf(false) }
    var isScreamPlaying by remember { mutableStateOf(false) }

    DisposableEffect(accelerometer) {
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                if (event.sensor.type == Sensor.TYPE_ACCELEROMETER) {
                    accelX = event.values[0]
                    accelY = event.values[1]
                }
            }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }
        if (accelerometer != null) {
            sensorManager.registerListener(listener, accelerometer, SensorManager.SENSOR_DELAY_GAME)
        }
        onDispose { sensorManager.unregisterListener(listener) }
    }

    val soundPool = remember {
        SoundPool.Builder()
            .setMaxStreams(1)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .build()
    }
    val screamSoundId = remember { soundPool.load(context, R.raw.bug_scream, 1) }

    DisposableEffect(Unit) {
        onDispose { soundPool.release() }
    }

    LaunchedEffect(Unit) {
        runCatching { client.connect() }
        client.incoming.collect { msg ->
            when (msg.action) {
                "RoomCreated" -> {
                    roomCode = msg.roomId
                    isHost = true
                    statusText = "Комната: ${msg.roomId}. Ожидаем соперника..."
                }
                "StartRound" -> {
                    round = msg.round
                    settings = msg.settings ?: NetSettings(1f, 5, 10, 60)
                    lastRoundSent = false

                    // Загрузка цены золота в фоне (убирает фриз)
                    scope.launch(Dispatchers.IO) {
                        goldPrice = com.example.beetles_app.data.GoldApi.getGoldPrice()
                    }

                    SettingsLogic.updateSettings(settings.speed, settings.maxCockroaches, settings.bonusInterval, settings.roundDuration)

                    val rnd = Random(msg.seed + msg.round)
                    bugs.clear()
                    bonuses.clear()
                    repeat(settings.maxCockroaches) { i -> bugs.add(randomBugAwayFromOthers(rnd, bugs, i.toLong())) }

                    if (msg.activePlayer == myName) {
                        viewModel.restart()
                        currentState = DuelState.PLAYING
                    } else {
                        waitText = "Ожидайте, играет ${msg.activePlayer}..."
                        currentState = DuelState.WAITING
                    }
                }
                "RoundResult" -> {
                    if (isHost) { myScore = msg.hostScore; oppScore = msg.guestScore }
                    else { myScore = msg.guestScore; oppScore = msg.hostScore }
                    myHits = if (isHost) msg.hostHits else msg.guestHits
                    myMisses = if (isHost) msg.hostMisses else msg.guestMisses
                    oppHits = if (isHost) msg.guestHits else msg.hostHits
                    oppMisses = if (isHost) msg.guestMisses else msg.hostMisses
                }
                "GameOver" -> {
                    myScore = if (isHost) msg.hostScore else msg.guestScore
                    oppScore = if (isHost) msg.guestScore else msg.hostScore
                    myHits = if (isHost) msg.hostHits else msg.guestHits
                    myMisses = if (isHost) msg.hostMisses else msg.guestMisses
                    oppHits = if (isHost) msg.guestHits else msg.hostHits
                    oppMisses = if (isHost) msg.guestMisses else msg.hostMisses
                    winner = msg.winnerName
                    currentState = DuelState.GAME_OVER
                }
                "OpponentLeft" -> {
                    currentState = DuelState.GAME_OVER
                    statusText = "Соперник покинул игру"
                    winner = myName
                }
                "Error" -> { statusText = "Ошибка: ${msg.message}" }
            }
        }
    }

    DisposableEffect(Unit) { onDispose { client.close() } }

    LaunchedEffect(viewModel.timeLeft, currentState) {
        if (currentState == DuelState.PLAYING && viewModel.timeLeft <= 0 && !lastRoundSent) {
            lastRoundSent = true
            scope.launch(Dispatchers.IO) {
                client.send(NetMessage(
                    action = "RoundResult", round = round,
                    hostScore = if (isHost) viewModel.score else 0,
                    guestScore = if (isHost) 0 else viewModel.score,
                    hostHits = if (isHost) viewModel.hits else 0, hostMisses = if (isHost) viewModel.misses else 0,
                    guestHits = if (isHost) 0 else viewModel.hits, guestMisses = if (isHost) 0 else viewModel.misses
                ))
            }
        }
    }

    LaunchedEffect(round, currentState) {
        if (currentState != DuelState.PLAYING) return@LaunchedEffect

        val bonusJob = launch {
            while (true) {
                delay(15_000L)
                bonuses.clear()
                bonuses.add(Bonus(id = System.currentTimeMillis(), x = Random.nextFloat(), y = Random.nextFloat()))
            }
        }

        val goldBugJob = launch {
            while (true) {
                delay(20_000L)
                if (viewModel.timeLeft > 0 && bugs.none { it.type == BugType.GOLD }) {
                    bugs.add(Bug(id = System.currentTimeMillis(), x = Random.nextFloat(), y = Random.nextFloat(),
                        vx = BugType.GOLD.defaultSpeed * (if (Random.nextBoolean()) 1f else -1f),
                        vy = BugType.GOLD.defaultSpeed * (if (Random.nextBoolean()) 1f else -1f),
                        size = BugType.GOLD.defaultSize, type = BugType.GOLD))
                }
            }
        }

        while (true) {
            delay(33) // 30 FPS для устранения фризов
            if (tiltModeActive && (abs(accelX) > 1f || abs(accelY) > 1f)) {
                if (!isScreamPlaying) {
                    soundPool.play(screamSoundId, 1f, 1f, 1, 0, 1f)
                    isScreamPlaying = true
                }
            } else {
                isScreamPlaying = false
            }

            bugs.forEachIndexed { index, bug ->
                var vx = bug.vx; var vy = bug.vy
                if (tiltModeActive) {
                    vx += -accelX * 0.03f
                    vy += accelY * 0.03f
                    vx = vx.coerceIn(-0.03f, 0.03f)
                    vy = vy.coerceIn(-0.03f, 0.03f)
                }
                var x = bug.x + vx; var y = bug.y + vy
                val half = bug.size / 2f
                if (x < half) { x = half; if (tiltModeActive) vx = 0f else vx = abs(vx) }
                if (x > 1f - half) { x = 1f - half; if (tiltModeActive) vx = 0f else vx = -abs(vx) }
                if (y < half) { y = half; if (tiltModeActive) vy = 0f else vy = abs(vy) }
                if (y > 1f - half) { y = 1f - half; if (tiltModeActive) vy = 0f else vy = -abs(vy) }
                bugs[index] = bug.copy(x = x, y = y, vx = vx, vy = vy)
            }
        }
    }

    LaunchedEffect(tiltModeActive) {
        if (tiltModeActive) {
            delay(5_000L)
            tiltModeActive = false
            bugs.forEachIndexed { index, bug ->
                bugs[index] = bug.copy(
                    vx = bug.type.defaultSpeed * (if (Random.nextBoolean()) 1f else -1f),
                    vy = bug.type.defaultSpeed * (if (Random.nextBoolean()) 1f else -1f)
                )
            }
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(Color(0xFF25344a))) {
        val widthPx = constraints.maxWidth.toFloat()
        val heightPx = constraints.maxHeight.toFloat()
        val density = LocalDensity.current

        when (currentState) {
            DuelState.LOBBY -> {
                Column(Modifier.fillMaxSize().padding(24.dp).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                    Button(onClick = onBack) { Text("Назад") }
                    Text("Дуэль", fontSize = 30.sp, color = Color.White, modifier = Modifier.padding(20.dp))

                    var inputName by remember { mutableStateOf(myName) }
                    OutlinedTextField(
                        value = inputName,
                        onValueChange = { inputName = it },
                        label = { Text("Ваше имя") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(16.dp))

                    Button(
                        onClick = {
                            myName = inputName
                            scope.launch { client.send(NetMessage(action = "CreateRoom", playerName = inputName)) }
                        },
                        enabled = inputName.isNotBlank() && roomCode.isEmpty()
                    ) { Text("Создать комнату") }

                    Spacer(Modifier.height(16.dp))

                    if (roomCode.isNotEmpty()) {
                        Text("Код: $roomCode", color = Color.Green, fontSize = 24.sp)
                        CircularProgressIndicator(color = Color.Green)
                    } else {
                        var inputCode by remember { mutableStateOf("") }
                        OutlinedTextField(
                            value = inputCode,
                            onValueChange = { inputCode = it.filter { c -> c.isDigit() }.take(4) },
                            label = { Text("Код комнаты") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            onClick = {
                                myName = inputName
                                scope.launch { client.send(NetMessage(action = "JoinRoom", roomId = inputCode, playerName = inputName)) }
                            },
                            enabled = inputName.isNotBlank() && inputCode.length == 4
                        ) { Text("Присоединиться") }
                    }
                    Spacer(Modifier.height(24.dp))
                    Text(statusText, color = Color(0xFF9BB0C4), fontSize = 14.sp, textAlign = TextAlign.Center)
                }
            }

            DuelState.PLAYING -> {
                Box(Modifier.fillMaxSize().pointerInput(bugs.size) {
                    detectTapGestures { offset ->
                        var tappedBonus: Bonus? = null
                        for (bonus in bonuses) {
                            val sizePx = bonus.size * widthPx
                            val centerX = bonus.x * widthPx
                            val centerY = bonus.y * heightPx
                            val radius = sizePx / 2f
                            val dx = offset.x - centerX
                            val dy = offset.y - centerY
                            if (dx * dx + dy * dy < radius * radius) { tappedBonus = bonus; break }
                        }

                        var tapped: Bug? = null
                        for (bug in bugs) {
                            val sizePx = bug.size * widthPx
                            val centerX = bug.x * widthPx
                            val centerY = bug.y * heightPx
                            val radius = sizePx / 2f
                            val dx = offset.x - centerX
                            val dy = offset.y - centerY
                            if (dx * dx + dy * dy < radius * radius) { tapped = bug; break }
                        }

                        if (tappedBonus != null) {
                            bonuses.remove(tappedBonus)
                            viewModel.addScore(10)
                            tiltModeActive = true
                            soundPool.play(screamSoundId, 1f, 1f, 1, 0, 1f)
                        } else if (tapped != null) {
                            if (tapped.type == BugType.GOLD) {
                                viewModel.addScore((goldPrice / 10).toInt())
                            } else {
                                viewModel.addScore(tapped.type.score)
                            }
                            bugs.remove(tapped)
                            if (tapped.type != BugType.GOLD) {
                                bugs.add(randomBugAwayFromOthers(Random.Default, bugs, System.currentTimeMillis() + tapped.id))
                            }
                        } else {
                            viewModel.addMiss()
                        }
                    }
                }) {
                    bugs.forEach { bug ->
                        val sizePx = bug.size * widthPx
                        with(density) {
                            val angle = Math.toDegrees(Math.atan2(bug.vy.toDouble(), bug.vx.toDouble())).toFloat() + 90f
                            Image(painter = painterResource(bug.type.imageRes), contentDescription = null,
                                modifier = Modifier.offset((bug.x * widthPx - sizePx / 2f).toDp(), (bug.y * heightPx - sizePx / 2f).toDp()).size(sizePx.toDp()).rotate(angle))
                        }
                    }
                    bonuses.forEach { bonus ->
                        val sizePx = bonus.size * widthPx
                        with(density) {
                            Image(painter = painterResource(R.drawable.bonus), contentDescription = "Bonus",
                                modifier = Modifier.offset((bonus.x * widthPx - sizePx / 2f).toDp(), (bonus.y * heightPx - sizePx / 2f).toDp()).size(sizePx.toDp()))
                        }
                    }

                    Column(Modifier.align(Alignment.TopCenter).padding(top = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Раунд $round", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                        Text("Время: ${viewModel.timeLeft}с", color = Color.White, fontSize = 20.sp)
                        Text("Хиты: ${viewModel.hits} | Промахи: ${viewModel.misses}", color = Color.Gray, fontSize = 14.sp)
                    }
                }
            }

            DuelState.WAITING -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = Color.Green)
                        Spacer(Modifier.height(16.dp))
                        Text(waitText, color = Color.White, fontSize = 20.sp, textAlign = TextAlign.Center)
                        Text("Раунд $round", color = Color.Gray, modifier = Modifier.padding(top = 8.dp))
                    }
                }
            }

            DuelState.GAME_OVER -> {
                val myAccuracy = if (myHits + myMisses > 0) myHits * 100 / (myHits + myMisses) else 0
                val oppAccuracy = if (oppHits + oppMisses > 0) oppHits * 100 / (oppHits + oppMisses) else 0
                val isOpponentLeft = statusText == "Соперник покинул игру"

                AlertDialog(
                    onDismissRequest = {},
                    title = {
                        Text(
                            if (isOpponentLeft) "Соперник отключился"
                            else if (winner == myName) "Вы победили!"
                            else if (winner == "Draw") "Ничья!"
                            else "Вы проиграли",
                            fontSize = 24.sp
                        )
                    },
                    text = {
                        if (isOpponentLeft) {
                            Text("Ваш соперник вышел из игры. Комната закрыта.", fontSize = 16.sp)
                        } else {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("Ваш счет: $myScore", fontSize = 18.sp)
                                Text("Счет соперника: $oppScore", fontSize = 18.sp)
                                Spacer(Modifier.height(8.dp))

                                Text("=== Ваша статистика ===", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                                Text("Хиты: $myHits | Промахи: $myMisses", fontSize = 14.sp, color = Color.Gray)
                                Text("Точность: $myAccuracy%", fontSize = 14.sp, color = Color.Gray)

                                Spacer(Modifier.height(8.dp))
                                Text("=== Статистика соперника ===", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                                Text("Хиты: $oppHits | Промахи: $oppMisses", fontSize = 14.sp, color = Color.Gray)
                                Text("Точность: $oppAccuracy%", fontSize = 14.sp, color = Color.Gray)

                                Spacer(Modifier.height(8.dp))
                                Text("=== Сложность ===", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                                Text("Скорость: ${settings.speed}x", fontSize = 14.sp, color = Color.Gray)
                                Text("Жуков: ${settings.maxCockroaches}", fontSize = 14.sp, color = Color.Gray)
                                Text("Длительность: ${settings.roundDuration}с", fontSize = 14.sp, color = Color.Gray)
                            }
                        }
                    },
                    confirmButton = { Button(onClick = onBack) { Text("Выйти в меню") } }
                )
            }
        }
    }
}