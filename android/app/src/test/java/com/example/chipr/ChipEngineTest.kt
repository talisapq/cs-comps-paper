package com.example.chipr

import com.example.chipr.engine.ChipEngine
import com.example.chipr.engine.EngineResult
import com.example.chipr.engine.Pot
import com.example.chipr.engine.TableState
import com.example.chipr.model.GameConfig
import com.example.chipr.model.GameStage
import com.example.chipr.model.Player
import com.example.chipr.model.PlayerActionType
import com.example.chipr.model.PlayerRole
import com.example.chipr.model.PlayerStatus
import org.junit.Assert.*
import org.junit.Test

class ChipEngineTest {

    private fun samplePlayers() = listOf(
        Player(id = "1", name = "Alice", avatar = "👑", chipStack = 1000, isHost = true),
        Player(id = "2", name = "Bob", avatar = "♠️", chipStack = 1000, isHost = false),
        Player(id = "3", name = "Charlie", avatar = "♣️", chipStack = 1000, isHost = false),
        Player(id = "4", name = "Dave", avatar = "♦️", chipStack = 1000, isHost = false)
    )

    @Test
    fun test1StartHandRotatesDealerAndPostsBlinds() {
        val state = TableState(players = samplePlayers(), config = GameConfig(smallBlind = 5, bigBlind = 10))
        val res = ChipEngine.startHand(state, rotateDealer = false)
        assertTrue(res is EngineResult.Ok)
        val s = (res as EngineResult.Ok).state
        assertEquals(GameStage.PRE_FLOP, s.stage)
        assertEquals(1, s.handNumber)
        assertTrue(s.players.any { it.role == PlayerRole.DEALER })
        assertTrue(s.players.any { it.role == PlayerRole.SMALL_BLIND })
        assertTrue(s.players.any { it.role == PlayerRole.BIG_BLIND })
    }

    @Test
    fun test2HeadsUpDealerPostsSmallBlind() {
        val players = samplePlayers().take(2)
        val state = TableState(players = players, config = GameConfig(smallBlind = 5, bigBlind = 10))
        val res = ChipEngine.startHand(state, rotateDealer = false)
        assertTrue(res is EngineResult.Ok)
        val s = (res as EngineResult.Ok).state
        assertEquals(GameStage.PRE_FLOP, s.stage)
        val dealer = s.players[s.dealerIndex]
        assertEquals(PlayerRole.DEALER, dealer.role)
        assertEquals(5, dealer.currentBet)
    }

    @Test
    fun test3CheckAction() {
        val state = TableState(
            players = samplePlayers(),
            config = GameConfig(smallBlind = 5, bigBlind = 10),
            stage = GameStage.FLOP,
            currentBetToCall = 0,
            currentTurnIndex = 0
        )
        val res = ChipEngine.applyAction(state, PlayerActionType.CHECK)
        assertTrue(res is EngineResult.Ok)
    }

    @Test
    fun test4CallAction() {
        val state = TableState(
            players = samplePlayers(),
            config = GameConfig(smallBlind = 5, bigBlind = 10),
            stage = GameStage.FLOP,
            currentBetToCall = 20,
            currentTurnIndex = 0
        )
        val res = ChipEngine.applyAction(state, PlayerActionType.CALL)
        assertTrue(res is EngineResult.Ok)
        val s = (res as EngineResult.Ok).state
        assertEquals(20, s.players[0].currentBet)
        assertEquals(980, s.players[0].chipStack)
    }

    @Test
    fun test5FoldAction() {
        val state = TableState(
            players = samplePlayers(),
            config = GameConfig(smallBlind = 5, bigBlind = 10),
            stage = GameStage.FLOP,
            currentTurnIndex = 0
        )
        val res = ChipEngine.applyAction(state, PlayerActionType.FOLD)
        assertTrue(res is EngineResult.Ok)
        val s = (res as EngineResult.Ok).state
        assertEquals(PlayerStatus.FOLDED, s.players[0].status)
    }

    @Test
    fun test6RaiseAction() {
        val state = TableState(
            players = samplePlayers(),
            config = GameConfig(smallBlind = 5, bigBlind = 10),
            stage = GameStage.FLOP,
            currentBetToCall = 10,
            lastRaiseSize = 10,
            currentTurnIndex = 0
        )
        val res = ChipEngine.applyAction(state, PlayerActionType.RAISE, 40)
        assertTrue(res is EngineResult.Ok)
        val s = (res as EngineResult.Ok).state
        assertEquals(40, s.currentBetToCall)
        assertEquals(40, s.players[0].currentBet)
    }

    @Test
    fun test7AllInAction() {
        val players = samplePlayers().toMutableList().apply {
            this[0] = this[0].copy(chipStack = 50)
        }
        val state = TableState(
            players = players,
            config = GameConfig(smallBlind = 5, bigBlind = 10),
            stage = GameStage.FLOP,
            currentBetToCall = 20,
            currentTurnIndex = 0
        )
        val res = ChipEngine.applyAction(state, PlayerActionType.ALL_IN)
        assertTrue(res is EngineResult.Ok)
        val s = (res as EngineResult.Ok).state
        assertEquals(PlayerStatus.ALL_IN, s.players[0].status)
        assertEquals(0, s.players[0].chipStack)
    }

    @Test
    fun test8MinRaiseTo() {
        val state = TableState(
            config = GameConfig(bigBlind = 10),
            currentBetToCall = 20,
            lastRaiseSize = 20
        )
        assertEquals(40, ChipEngine.minRaiseTo(state))
    }

    @Test
    fun test9MaxRaiseTo() {
        val p = Player(id = "1", name = "Alice", avatar = "👑", chipStack = 500, isHost = true)
        val state = TableState(config = GameConfig(bettingLimit = "No Limit"))
        assertEquals(500, ChipEngine.maxRaiseTo(state, p))
    }

    @Test
    fun test10CloseBettingRoundAdvancesStage() {
        val res = ChipEngine.startHand(TableState(players = samplePlayers(), config = GameConfig(smallBlind = 5, bigBlind = 10)), rotateDealer = false)
        assertTrue(res is EngineResult.Ok)
        var s = (res as EngineResult.Ok).state
        while (s.isBettingStage) {
            val actionRes = ChipEngine.applyAction(s, PlayerActionType.CALL)
            if (actionRes is EngineResult.Ok) {
                s = actionRes.state
            } else {
                val checkRes = ChipEngine.applyAction(s, PlayerActionType.CHECK)
                if (checkRes is EngineResult.Ok) {
                    s = checkRes.state
                } else {
                    break
                }
            }
        }
        assertEquals(GameStage.SHOWDOWN, s.stage)
    }

    @Test
    fun test11ForceShowdown() {
        val res = ChipEngine.startHand(TableState(players = samplePlayers(), config = GameConfig(smallBlind = 5, bigBlind = 10)), rotateDealer = false)
        assertTrue(res is EngineResult.Ok)
        val s = (res as EngineResult.Ok).state
        val forceRes = ChipEngine.forceShowdown(s)
        assertTrue(forceRes is EngineResult.Ok)
        val forcedState = (forceRes as EngineResult.Ok).state
        assertEquals(GameStage.SHOWDOWN, forcedState.stage)
    }

    @Test
    fun test12BuildPotsSingleWinner() {
        val p1 = Player(id = "1", name = "A", avatar = "", chipStack = 500, totalContributed = 100, isHost = true)
        val p2 = Player(id = "2", name = "B", avatar = "", chipStack = 500, totalContributed = 100, isHost = false)
        val pots = ChipEngine.buildPots(listOf(p1, p2))
        assertEquals(1, pots.size)
        assertEquals(200, pots[0].amount)
    }

    @Test
    fun test13BuildPotsSidePot() {
        val p1 = Player(id = "1", name = "A", avatar = "", chipStack = 0, totalContributed = 50, isHost = true, status = PlayerStatus.ALL_IN)
        val p2 = Player(id = "2", name = "B", avatar = "", chipStack = 500, totalContributed = 200, isHost = false)
        val p3 = Player(id = "3", name = "C", avatar = "", chipStack = 500, totalContributed = 200, isHost = false)
        val pots = ChipEngine.buildPots(listOf(p1, p2, p3))
        assertEquals(2, pots.size)
        assertEquals(150, pots[0].amount) // Main pot: 50 * 3
        assertEquals(300, pots[1].amount) // Side pot: (200 - 50) * 2
    }

    @Test
    fun test14AwardPot() {
        val state = TableState(
            players = samplePlayers(),
            stage = GameStage.SHOWDOWN,
            pots = listOf(Pot(amount = 200, eligibleIds = listOf("1", "2")))
        )
        val res = ChipEngine.awardPot(state, 0, listOf("1"))
        assertTrue(res is EngineResult.Ok)
        val s = (res as EngineResult.Ok).state
        assertEquals(GameStage.HAND_COMPLETE, s.stage)
        assertEquals(1200, s.players[0].chipStack)
    }

    @Test
    fun test15AwardAllEligible() {
        val state = TableState(
            players = samplePlayers(),
            stage = GameStage.SHOWDOWN,
            pots = listOf(Pot(amount = 200, eligibleIds = listOf("1", "2")))
        )
        val res = ChipEngine.awardAllEligible(state, listOf("1"))
        assertTrue(res is EngineResult.Ok)
        val s = (res as EngineResult.Ok).state
        assertEquals(GameStage.HAND_COMPLETE, s.stage)
        assertEquals(1200, s.players[0].chipStack)
    }

    @Test
    fun test16NextHand() {
        val state = TableState(
            players = samplePlayers(),
            stage = GameStage.HAND_COMPLETE
        )
        val res = ChipEngine.nextHand(state)
        assertTrue(res is EngineResult.Ok)
        val s = (res as EngineResult.Ok).state
        assertEquals(GameStage.PRE_FLOP, s.stage)
        assertEquals(1, s.handNumber)
    }

    @Test
    fun test17Rebuy() {
        val players = samplePlayers().toMutableList().apply {
            this[0] = this[0].copy(chipStack = 0, status = PlayerStatus.OUT)
        }
        val state = TableState(
            players = players,
            config = GameConfig(startingChips = 1000),
            stage = GameStage.HAND_COMPLETE
        )
        val res = ChipEngine.rebuy(state, "1")
        assertTrue(res is EngineResult.Ok)
        val s = (res as EngineResult.Ok).state
        assertEquals(1000, s.players[0].chipStack)
        assertEquals(PlayerStatus.ACTIVE, s.players[0].status)
    }
}
