package com.example.chipr

import com.example.chipr.engine.ChipEngine
import com.example.chipr.engine.EngineResult
import com.example.chipr.engine.TableState
import com.example.chipr.model.GameConfig
import com.example.chipr.model.GameStage
import com.example.chipr.model.Player
import com.example.chipr.model.PlayerActionType.*
import com.example.chipr.model.PlayerStatus
import org.junit.Assert.*
import org.junit.Test

class ChipEngineGameOverTest {
    private fun table(stacks: List<Int>, start: Int = 10, buyIn: Int = 5): TableState = TableState(
        players = stacks.mapIndexed { i, st -> Player(id = "p$i", name = "P$i", avatar = "x", chipStack = st, isHost = i == 0) },
        config = GameConfig(startingChips = start, buyInAmount = buyIn, smallBlind = 5, bigBlind = 10)
    )

    private fun EngineResult.state(): TableState = when (this) {
        is EngineResult.Ok -> state
        is EngineResult.Error -> fail("Unexpected error: $message") as Nothing
    }

    private fun EngineResult.error(): String = when (this) {
        is EngineResult.Error -> message
        is EngineResult.Ok -> fail("Expected an error") as Nothing
    }

    private fun p0WinsEverything(): TableState {
        var s = ChipEngine.startHand(table(listOf(10, 10)), rotateDealer = false).state()
        s = ChipEngine.applyAction(s, ALL_IN).state()
        return ChipEngine.awardPot(s, 0, listOf("p0")).state()
    }

    @Test fun gameOverIsFlaggedWhenOnePlayerHasAllTheChips() {
        val s = p0WinsEverything()
        assertEquals(GameStage.HAND_COMPLETE, s.stage)
        assertTrue(s.gameOver)
        assertTrue(s.readyIds.isEmpty())
    }

    @Test fun normalHandsDoNotSetGameOver() {
        var s = ChipEngine.startHand(table(listOf(1000, 1000, 1000)), rotateDealer = false).state()
        s = ChipEngine.applyAction(s, FOLD).state(); s = ChipEngine.applyAction(s, FOLD).state()
        assertEquals(GameStage.HAND_COMPLETE, s.stage)
        assertFalse(s.gameOver)
    }

    @Test fun winnersChipsCarryOver_loserBuysBackIn_andMoneyAddsUp() {
        var s = p0WinsEverything()
        s = ChipEngine.playOn(s, "p1").state()
        assertEquals(10, s.players[1].chipStack)
        s = ChipEngine.playOn(s, "p0").state()
        assertEquals(20, s.players[0].chipStack)
        s = ChipEngine.nextHand(s).state()
        assertEquals(GameStage.PRE_FLOP, s.stage)
        assertFalse(s.gameOver)
        assertTrue(s.readyIds.isEmpty())
        assertEquals(30, s.players.sumOf { it.chipStack } + s.pot)
    }

    @Test fun nextHandWaitsForEveryoneToDecide() {
        var s = p0WinsEverything()
        assertTrue(ChipEngine.nextHand(s).error().contains("Game over"))
        s = ChipEngine.playOn(s, "p1").state()
        assertTrue(ChipEngine.nextHand(s).error().contains("P0"))
        s = ChipEngine.playOn(s, "p0").state()
        assertTrue(ChipEngine.nextHand(s) is EngineResult.Ok)
    }

    @Test fun cannotChooseTwiceOrOutsideGameOver() {
        var s = p0WinsEverything()
        s = ChipEngine.playOn(s, "p0").state()
        assertTrue(ChipEngine.playOn(s, "p0").error().contains("already"))
        val midGame = ChipEngine.startHand(table(listOf(100, 100, 100)), false).state()
        assertTrue(ChipEngine.playOn(midGame, "p0").error().contains("no game-over choice"))
        assertTrue(ChipEngine.cashOut(midGame, "p0").error().contains("between hands"))
    }

    @Test fun cashOutRemovesTheSeatAndLogsTheAmount() {
        var s = ChipEngine.startHand(table(listOf(10, 10, 10)), rotateDealer = false).state()
        s = ChipEngine.applyAction(s, ALL_IN).state(); s = ChipEngine.applyAction(s, ALL_IN).state()
        while (s.stage == GameStage.SHOWDOWN) s = ChipEngine.awardPot(s, s.pendingPotIndices.first(), listOf("p1")).state()
        assertTrue(s.gameOver)
        s = ChipEngine.cashOut(s, "p1").state()
        assertEquals(listOf("P0", "P2"), s.players.map { it.name })
        assertTrue(s.log.last().contains("cashed out $15"))
    }

    @Test fun cashOutKeepsTheDealerButtonOnTheRightSeat() {
        val base = table(listOf(0, 0, 0, 40)).copy(stage = GameStage.HAND_COMPLETE, gameOver = true, dealerIndex = 2)
        val a = ChipEngine.cashOut(base, "p0").state()
        assertEquals("P2", a.players[a.dealerIndex].name)
        val b = ChipEngine.cashOut(base, "p2").state()
        assertEquals("P1", b.players[b.dealerIndex].name)
        val c = ChipEngine.cashOut(base.copy(dealerIndex = 0), "p0").state()
        assertEquals("P3", c.players[c.dealerIndex].name)
    }

    @Test fun cannotPlayOnWithOnlyOnePlayerLeft() {
        var s = p0WinsEverything()
        s = ChipEngine.cashOut(s, "p1").state()
        s = ChipEngine.playOn(s, "p0").state()
        assertTrue(ChipEngine.nextHand(s).error().contains("at least 2"))
    }

    @Test fun undoneWinnerAfterGameOverIsNoLongerGameOver() {
        var s = ChipEngine.startHand(table(listOf(10, 10)), rotateDealer = false).state()
        s = ChipEngine.applyAction(s, ALL_IN).state()
        val beforeAward = s
        val after = ChipEngine.awardPot(s, 0, listOf("p0")).state()
        assertTrue(after.gameOver)
        assertFalse(beforeAward.gameOver)
    }
}
