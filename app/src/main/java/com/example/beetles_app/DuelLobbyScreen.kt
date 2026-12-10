package com.example.beetles_app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

@Composable
fun DuelLobbyScreen(
    onBack: () -> Unit,
    onGameReady: (roomId: String, isHost: Boolean) -> Unit
) {
    val scope = rememberCoroutineScope()
    val client = remember { DuelClient() }
    var myName by remember { mutableStateOf(RegistrationScreenLogic.state.firstName) }
    var roomCode by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("Введите имя") }
    var myRoomId by remember { mutableStateOf("") }
    var isHostRole by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        try { client.connect() } catch (e: Exception) { status = "Ошибка сети" }

        client.incoming.collect { msg ->
            when (msg.action) {
                "RoomCreated" -> {
                    myRoomId = msg.roomId
                    isHostRole = true
                    status = "Комната: ${msg.roomId}. Ожидаем соперника..."
                }
                "StartRound" -> {
                    onGameReady(myRoomId, isHostRole)
                }
                "Error" -> {
                    status = "Ошибка: ${msg.message}"
                }
            }
        }
    }

    DisposableEffect(Unit) { onDispose { client.close() } }

    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp).verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Button(onClick = { client.close(); onBack() }) { Text("Назад") }
        Spacer(Modifier.height(24.dp))
        Text("Дуэль", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = Color(0xFFFDFDFD))
        Spacer(Modifier.height(24.dp))

        OutlinedTextField(
            value = myName, onValueChange = { myName = it },
            label = { Text("Ваше имя") }, modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(16.dp))
        Button(
            onClick = { scope.launch { client.send(NetMessage(action = "CreateRoom", playerName = myName)) } },
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF4CAF50)),
            enabled = myName.isNotBlank()
        ) { Text("Создать комнату") }

        Spacer(Modifier.height(32.dp))
        Text("— ИЛИ —", color = Color(0xFF9BB0C4))
        Spacer(Modifier.height(16.dp))

        OutlinedTextField(
            value = roomCode, onValueChange = { roomCode = it.filter { c -> c.isDigit() }.take(4) },
            label = { Text("Код комнаты (4 цифры)") }, modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        Button(
            onClick = {
                scope.launch {
                    myRoomId = roomCode; isHostRole = false
                    client.send(NetMessage(action = "JoinRoom", roomId = roomCode, playerName = myName))
                }
            },
            modifier = Modifier.fillMaxWidth(),
            enabled = myName.isNotBlank() && roomCode.length == 4
        ) { Text("Присоединиться") }

        Spacer(Modifier.height(24.dp))
        Text(status, color = Color(0xFF9BB0C4), fontSize = 16.sp, fontWeight = FontWeight.Bold)
    }
}