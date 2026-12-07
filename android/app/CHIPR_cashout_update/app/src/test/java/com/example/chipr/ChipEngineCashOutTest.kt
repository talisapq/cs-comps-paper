package com.example.chipr

import com.example.chipr.engine.CashOut
import com.example.chipr.engine.ChipEngine
import com.example.chipr.engine.EngineResult
import com.example.chipr.engine.TableState
import com.example.chipr.model.GameConfig
import com.example.chipr.model.GameStage
import com.example.chipr.model.Player
import com.example.chipr.model.PlayerActionType.*
import org.junit.Assert.*
import org.junit.Test

/** Cashing out between ordinary hands, not only at game over. */
class ChipEngineCashOutTest {

    private fun table(stacks: List<Int>) = TableState(
        players = stacks.mapIndexed { i, st -> Player(id = "p$i", name = "P$i", avatar = "x", chipStack = st, isHost = i == 0) },
        config = GameConfig(startingChips = 1000, buyInAmount = 100, smallBlind = 5, bigBlind = 10)
    )

    private fun EngineResult.state(): TableState = when (this) {
        is EngineResult.Ok -> state
        is EngineResult.Error -> fail("Unexpected error: $message") as Nothing
    }

    private fun EngineResult.error(): String = when (this) {
        is EngineResult.Error -> message
        is EngineResult.Ok -> fail("Expected an error") as Nothing
    }

    /** Three players, everyone folds to the big blind: a finished ordinary hand. */
    private fun finishedHand(stacks: List<Int> = listOf(1000, 1000, 1000)): TableState {
        var s = ChipEngine.startHand(table(stacks), rotateDealer = false).state()
        s = ChipEngine.applyAction(s, FOLD).state(); s = ChipEngine.applyAction(s, FOLD).state()
        assertEquals(GameStage.HAND_COMPLETE, s.stage)
        return s
    }

    @Test fun aPlayerCanCashOutAfterAnOrdinaryHand_andTheGameContinues() {
        val s = finishedHand()
        assertFalse(s.gameOver)
        val after = ChipEngine.cashOut(s, "p1").state()                    // P1 was the small blind: 995 chips
        assertEquals(listOf("P0", "P2"), after.players.map { it.name })
        assertFalse(after.gameOver)
        assertTrue(after.log.any { it.contains("P1 cashed out $99.50") })
        val next = ChipEngine.nextHand(after).state()                      // the other two play on
        assertEquals(GameStage.PRE_FLOP, next.stage)
        assertEquals(2005, next.players.sumOf { it.chipStack } + next.pot)  // 3000 - 995 taken home
    }

    @Test fun moneyAddsUp_whatLeavesPlusWhatStaysEqualsEverythingBought() {
        val s = finishedHand()
        val total = s.players.sumOf { it.chipStack }
        val leaving = s.players.first { it.id == "p1" }.chipStack
        val after = ChipEngine.cashOut(s, "p1").state()
        assertEquals(total, leaving + after.players.sumOf { it.chipStack })
    }

    @Test fun cashingOutWithOnlyTwoPlayersEndsTheGameForTheOneLeft() {
        var s = ChipEngine.startHand(table(listOf(1000, 1000)), rotateDealer = false).state()
        s = ChipEngine.applyAction(s, FOLD).state()                        // heads-up: dealer folds, BB wins
        assertEquals(GameStage.HAND_COMPLETE, s.stage)
        assertFalse(s.gameOver)
        val after = ChipEngine.cashOut(s, "p0").state()
        assertEquals(1, after.players.size)
        assertTrue(after.gameOver)                                         // the last player now sees the game-over choices
        assertTrue(after.log.any { it.contains("Game over") })
    }

    @Test fun aBustedPlayerCanLeaveForNothing_withoutEndingTheGame() {
        var s = ChipEngine.startHand(table(listOf(1000, 1000, 10)), rotateDealer = false).state()
        s = ChipEngine.applyAction(s, CALL).state(); s = ChipEngine.applyAction(s, CALL).state()   // P0, P1 call
        s = ChipEngine.applyAction(s, CHECK).state()                                            // P2 (BB, 0 left) can't act: all-in
        // finish the hand: check it down, then P0 beats the short stack
        var guard = 0
        while (s.stage != GameStage.SHOWDOWN && guard++ < 30) {
            s = ChipEngine.applyAction(s, CHECK).state()
        }
        assertEquals(GameStage.SHOWDOWN, s.stage)
        while (s.stage == GameStage.SHOWDOWN) {
            val i = s.pendingPotIndices.first()
            val winner = if ("p0" in s.pots[i].eligibleIds) "p0" else s.pots[i].eligibleIds.first()
            for (v in ChipEngine.requiredVoters(s)) { s = ChipEngine.voteWinners(s, v.id, listOf(winner)).let { if (it is EngineResult.Ok) it.state else s } }
            if (guard++ > 60) break
        }
        assertEquals(GameStage.HAND_COMPLETE, s.stage)
        val busted = s.players.first { it.id == "p2" }
        assertEquals(0, busted.chipStack)
        val after = ChipEngine.cashOut(s, "p2").state()
        assertEquals("$0", CashOut.format(CashOut.cents(busted.chipStack, s.config)))
        assertEquals(2, after.players.size)
        assertFalse(after.gameOver)
    }

    @Test fun notDuringAHandOrTheLobby() {
        val betting = ChipEngine.startHand(table(listOf(1000, 1000, 1000)), false).state()
        assertTrue(ChipEngine.cashOut(betting, "p0").error().contains("between hands"))
        assertTrue(ChipEngine.cashOut(table(listOf(1000, 1000)), "p0").error().contains("between hands"))
        assertTrue(ChipEngine.cashOut(finishedHand(), "ghost").error().contains("Unknown"))
    }

    @Test fun dealerButtonStaysOnTheRightSeatWhenSomeoneLeaves() {
        val base = table(listOf(1000, 1000, 1000, 1000)).copy(stage = GameStage.HAND_COMPLETE, dealerIndex = 2)
        val a = ChipEngine.cashOut(base, "p0").state()
        assertEquals("P2", a.players[a.dealerIndex].name)
        val b = ChipEngine.cashOut(base, "p2").state()
        assertEquals("P1", b.players[b.dealerIndex].name)
    }
}
