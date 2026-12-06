package com.example.beetles_app

import kotlinx.serialization.Serializable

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
data class NetSettings(
    val speed: Float,
    val maxCockroaches: Int,
    val bonusInterval: Int,
    val roundDuration: Int
)