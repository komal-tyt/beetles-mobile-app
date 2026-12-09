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
    var status by remember { mutableStateOf("Enter name and create/join") }
    var waiting by remember { mutableStateOf(false) }

    var isHostRole by remember { mutableStateOf(false) }
    var myRoomId by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        try {
            client.connect()
        } catch (e: Exception) {
            status = "Ошибка подключения к серверу"
        }

        client.incoming.collect { msg ->
            when (msg.action) {
                "RoomCreated" -> {
                    status = "Room ${msg.roomId}. Waiting for opponent..."
                    waiting = true
                }
                "OpponentJoined" -> {
                    status = "Opponent joined: ${msg.guestName}. Starting..."
                }
                "Error" -> {
                    status = "Error: ${msg.message}"
                    waiting = false
                }
                else -> {}
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose { client.close() }
    }

    LaunchedEffect(status) {
        if (status.contains("Starting")) {
            kotlinx.coroutines.delay(1000)
            onGameReady(myRoomId, isHostRole)
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp).verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Button(onClick = { client.close(); onBack() }) { Text("Back") }

        Spacer(Modifier.height(24.dp))
        Text("Duel Mode", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = Color(0xFFFDFDFD))
        Spacer(Modifier.height(24.dp))

        OutlinedTextField(
            value = myName,
            onValueChange = { myName = it },
            label = { Text("Your name") },
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(Modifier.height(16.dp))
        Button(
            onClick = {
                scope.launch {
                    client.send(NetMessage(action = "CreateRoom", playerName = myName))
                }
            },
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF4CAF50)),
            enabled = myName.isNotBlank()
        ) { Text("Create Room") }

        Spacer(Modifier.height(32.dp))
        Text("— OR —", color = Color(0xFF9BB0C4))
        Spacer(Modifier.height(16.dp))

        OutlinedTextField(
            value = roomCode,
            onValueChange = { roomCode = it.filter { c -> c.isDigit() }.take(4) },
            label = { Text("Room code (4 digits)") },
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        Button(
            onClick = {
                scope.launch {
                    client.send(NetMessage(action = "JoinRoom", roomId = roomCode, playerName = myName))
                    waiting = false
                }
            },
            modifier = Modifier.fillMaxWidth(),
            enabled = myName.isNotBlank() && roomCode.length == 4
        ) { Text("Join Room") }

        Spacer(Modifier.height(24.dp))
        Text(status, color = Color(0xFF9BB0C4), fontSize = 14.sp)
    }
}