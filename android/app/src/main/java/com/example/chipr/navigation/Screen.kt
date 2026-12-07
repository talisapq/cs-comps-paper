package com.example.chipr.navigation

import kotlinx.serialization.Serializable

sealed interface Screen {
    @Serializable
    data object Home : Screen

    @Serializable
    data object HostGame : Screen

    @Serializable
    data object JoinGame : Screen

    @Serializable
    data class PokerTable(
        val gameId: String,
        val playerName: String,
        val isHost: Boolean
    ) : Screen
}
