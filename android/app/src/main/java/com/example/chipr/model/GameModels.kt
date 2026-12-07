package com.example.chipr.model

import kotlinx.serialization.Serializable

@Serializable
data class GameConfig(
    val gameTitle: String = "Friday Night Texas Hold'em",
    val buyInAmount: Int = 100,
    val startingChips: Int = 1000,
    val bettingLimit: String = "No Limit",
    val smallBlind: Int = 1,
    val bigBlind: Int = 2,
    val anteEnabled: Boolean = false,
    val anteAmount: Int = 0,
    val soundEffectsEnabled: Boolean = true
)

@Serializable
enum class PlayerRole {
    NONE, DEALER, SMALL_BLIND, BIG_BLIND
}

@Serializable
enum class GameStage {
    LOBBY, PRE_FLOP, FLOP, TURN, RIVER,
    SHOWDOWN,       // betting is over: the app is waiting for you to pick the winner(s) of each pot
    HAND_COMPLETE   // every pot has been paid out
}

@Serializable
enum class PlayerActionType {
    FOLD, CHECK, CALL, BET, RAISE,
    ALL_IN          // NEW
}

/** Use these instead of raw strings. Values match what the old code already used. */
object PlayerStatus {
    const val ACTIVE = "Active"
    const val FOLDED = "Folded"
    const val ALL_IN = "All-In"
    const val OUT = "Out"          // NEW: busted (0 chips), skipped until they rebuy
}

@Serializable
data class Player(
    val id: String,
    val name: String,
    val avatar: String,
    val chipStack: Int,
    val currentBet: Int = 0,          // chips put in during the CURRENT betting round
    val totalContributed: Int = 0,    // NEW: chips put in during the WHOLE hand (drives side pots)
    val isHost: Boolean,
    val isBot: Boolean = false,
    val role: PlayerRole = PlayerRole.NONE,
    val status: String = PlayerStatus.ACTIVE,
    val holeCards: List<String> = emptyList()
)
