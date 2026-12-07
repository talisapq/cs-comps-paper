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

class ChipEngineVoteTest {
    private fun table(stacks: List<Int>) = TableState(
        players = stacks.mapIndexed { i, st -> Player(id = "p$i", name = "P$i", avatar = "x", chipStack = st, isHost = i == 0) },
        config = GameConfig(smallBlind = 5, bigBlind = 10)
    )

    private fun EngineResult.state(): TableState = when (this) {
        is EngineResult.Ok -> state
        is EngineResult.Error -> fail("Unexpected error: $message") as Nothing
    }

    private fun EngineResult.error(): String = when (this) {
        is EngineResult.Error -> message
        is EngineResult.Ok -> fail("Expected an error") as Nothing
    }

    private fun sidePotShowdown(): TableState {
        var s = ChipEngine.startHand(table(listOf(100, 300, 1000)), rotateDealer = false).state()
        s = ChipEngine.applyAction(s, ALL_IN).state(); s = ChipEngine.applyAction(s, ALL_IN).state()
        s = ChipEngine.applyAction(s, CALL).state()
        assertEquals(2, s.pots.size)
        return s
    }

    private fun TableState.vote(who: String, vararg winners: String) = ChipEngine.voteWinners(this, who, winners.toList()).state()

    @Test fun potIsPaidOnlyAfterEveryoneVotesTheSame_andEachSidePotIsVotedSeparately() {
        var s = sidePotShowdown()
        s = s.vote("p0", "p0"); s = s.vote("p1", "p0")
        assertEquals(GameStage.SHOWDOWN, s.stage)
        assertTrue(s.pots[0].amount == 300 && !s.pots[0].awarded)
        s = s.vote("p2", "p0")
        assertTrue(s.pots[0].awarded)
        assertFalse(s.pots[1].awarded)
        assertTrue(s.winnerVotes.isEmpty())
        s = s.vote("p0", "p1"); s = s.vote("p1", "p1")
        assertEquals(GameStage.SHOWDOWN, s.stage)
        s = s.vote("p2", "p1")
        assertEquals(GameStage.HAND_COMPLETE, s.stage)
        assertEquals(listOf(300, 400, 700), s.players.map { it.chipStack })
        assertEquals(1400, s.players.sumOf { it.chipStack })
    }

    @Test fun mismatchClearsVotesAndTellsEveryoneWhoPickedWhat() {
        var s = sidePotShowdown()
        val before = s.voteRound
        s = s.vote("p0", "p0"); s = s.vote("p1", "p1"); s = s.vote("p2", "p1")
        assertEquals(GameStage.SHOWDOWN, s.stage)
        assertTrue(s.winnerVotes.isEmpty())
        assertTrue(s.voteNotice!!.contains("P0: P0") && s.voteNotice!!.contains("P1: P1"))
        assertEquals(before + 1, s.voteRound)
        s = s.vote("p0", "p0")
        assertNull(s.voteNotice)
    }

    @Test fun revotingReplacesTheEarlierVote() {
        var s = sidePotShowdown()
        s = s.vote("p0", "p1"); s = s.vote("p0", "p2")
        assertEquals(listOf("p2"), s.winnerVotes["p0"])
    }

    @Test fun cannotVoteForIneligibleOrNobody_orOutsideShowdown() {
        val s = sidePotShowdown()
        assertTrue(ChipEngine.voteWinners(s, "p0", listOf("ghost")).error().contains("eligible"))
        assertTrue(ChipEngine.voteWinners(s, "p0", emptyList()).error().contains("at least one"))
        assertTrue(ChipEngine.voteWinners(s, "ghost", listOf("p0")).error().contains("Unknown"))
        val betting = ChipEngine.startHand(table(listOf(100, 100, 100)), false).state()
        assertTrue(ChipEngine.voteWinners(betting, "p0", listOf("p0")).error().contains("nothing to vote"))
    }

    @Test fun foldedPlayersVoteToo_butBustedSittersOutDoNot() {
        var s = ChipEngine.startHand(table(listOf(1000, 1000, 1000, 0)), rotateDealer = false).state()
        assertEquals(PlayerStatus.OUT, s.players[3].status)
        s = ChipEngine.applyAction(s, CALL).state()
        s = ChipEngine.applyAction(s, FOLD).state()
        s = ChipEngine.applyAction(s, CHECK).state()
        repeat(3) { s = ChipEngine.applyAction(s, CHECK).state(); s = ChipEngine.applyAction(s, CHECK).state() }
        assertEquals(GameStage.SHOWDOWN, s.stage)
        assertTrue(ChipEngine.voteWinners(s, "p3", listOf("p0")).error().contains("Only players in this hand"))
        s = s.vote("p0", "p0"); s = s.vote("p2", "p0")
        assertEquals(GameStage.SHOWDOWN, s.stage)
        s = s.vote("p1", "p0")
        assertEquals(GameStage.HAND_COMPLETE, s.stage)
    }

    @Test fun offlinePlayersAreNotWaitedFor() {
        var s = sidePotShowdown()
        s = s.vote("p0", "p0"); s = s.vote("p1", "p0")
        s = ChipEngine.resolveVotes(s.copy(offlineIds = setOf("p2")))
        assertTrue(s.pots[0].awarded)
    }

    @Test fun splitVotesMustMatchExactly() {
        var s = sidePotShowdown()
        s = s.vote("p0", "p1", "p2"); s = s.vote("p1", "p2", "p1"); s = s.vote("p2", "p1", "p2")
        assertTrue(s.pots[0].awarded)
        assertTrue(s.log.any { it.contains("split") })
    }

    @Test fun uncontestedPotsStillNeedNoVote() {
        var s = ChipEngine.startHand(table(listOf(1000, 1000, 1000)), rotateDealer = false).state()
        s = ChipEngine.applyAction(s, FOLD).state(); s = ChipEngine.applyAction(s, FOLD).state()
        assertEquals(GameStage.HAND_COMPLETE, s.stage)
    }
}
