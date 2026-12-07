package com.example.chipr

import com.example.chipr.model.GameConfig
import com.example.chipr.model.GameStage
import com.example.chipr.model.PlayerActionType
import com.example.chipr.ui.viewmodel.GameViewModel
import org.junit.Assert.*
import org.junit.Test

class GameViewModelTest {

    @Test
    fun testInitialGameCodeGeneration() {
        val viewModel = GameViewModel()
        val code = viewModel.uiState.value.gameCode
        assertNotNull(code)
        assertEquals(6, code.length)
        assertTrue(code.all { it.isDigit() })
    }

    @Test
    fun testHostGameConfiguration() {
        val viewModel = GameViewModel()
        val config = GameConfig(
            gameTitle = "High Roller Night",
            buyInAmount = 500,
            startingChips = 5000,
            bettingLimit = "Pot Limit",
            smallBlind = 5,
            bigBlind = 10,
            anteEnabled = true,
            anteAmount = 2,
            soundEffectsEnabled = true
        )

        val code = viewModel.hostGame("High Roller Host", "👑", config)
        assertEquals(6, code.length)

        val state = viewModel.uiState.value
        assertEquals("High Roller Host", state.playerName)
        assertEquals("👑", state.playerAvatar)
        assertTrue(state.isHost)
        assertEquals("High Roller Night", state.config.gameTitle)
        assertEquals(500, state.config.buyInAmount)
        assertEquals(1, state.players.size)
        assertEquals("High Roller Host", state.players[0].name)
    }

    @Test
    fun testJoinGameSuccess() {
        // No network factory in a unit test, so joining seats the player at this phone's own table.
        val viewModel = GameViewModel()
        val hostCode = viewModel.hostGame("Host Dan", "👑", GameConfig())

        val success = viewModel.joinGame(hostCode, "Challenger Bob", "♠️")
        assertTrue(success)

        val state = viewModel.uiState.value
        assertTrue(state.isHost)                       // this phone is still the host
        assertEquals(2, state.players.size)
        assertEquals("Challenger Bob", state.players[1].name)
    }

    @Test
    fun testJoinGameRejectsBadCode() {
        val viewModel = GameViewModel()
        assertFalse(viewModel.joinGame("12", "Bob", "♠️"))
        assertEquals("Please enter the 6-digit game code.", viewModel.uiState.value.errorMessage)
    }

    @Test
    fun testStartGame() {
        val viewModel = GameViewModel()
        val code = viewModel.hostGame("Host Dan", "👑", GameConfig(startingChips = 1000, smallBlind = 5, bigBlind = 10))
        viewModel.joinGame(code, "Player 2", "♠️")
        viewModel.joinGame(code, "Player 3", "♣️")
        
        viewModel.startGame()

        val stateAfterStart = viewModel.uiState.value
        assertEquals(3, stateAfterStart.players.size)
        assertEquals(GameStage.PRE_FLOP, stateAfterStart.gameStage)
        assertTrue(stateAfterStart.pot > 0)
    }

    @Test
    fun testPlayerActionFold() {
        val viewModel = GameViewModel()
        val code = viewModel.hostGame("Host Dan", "👑", GameConfig())
        viewModel.joinGame(code, "Player 2", "♠️")
        viewModel.joinGame(code, "Player 3", "♣️")
        viewModel.startGame()

        val stateBefore = viewModel.uiState.value
        val actingPlayerIndex = stateBefore.currentTurnIndex

        viewModel.playerAction(PlayerActionType.FOLD)

        val stateAfter = viewModel.uiState.value
        val foldedPlayer = stateAfter.players[actingPlayerIndex]
        assertEquals("Folded", foldedPlayer.status)
    }
}
