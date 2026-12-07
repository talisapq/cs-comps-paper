package com.example.chipr

import com.example.chipr.model.GameConfig
import com.example.chipr.model.GameStage
import com.example.chipr.model.PlayerActionType
import com.example.chipr.net.*
import com.example.chipr.ui.viewmodel.ConnectionStatus
import com.example.chipr.ui.viewmodel.GameViewModel
import org.junit.Assert.*
import org.junit.Test

/** Pretend radio: hosts register under their code, joining phones find them by code. */
private class FakeAir : NetworkFactory {
    val hosts = mutableMapOf<String, FakeHost>()
    private var counter = 0
    override fun hostTransport(): HostTransport = FakeHost(this)
    override fun clientTransport(playerName: String): ClientTransport = FakeClient(this, "peer${counter++}")
}

private class FakeHost(val air: FakeAir) : HostTransport {
    override var listener: TransportListener? = null
    val clients = mutableMapOf<String, FakeClient>()
    var code: String? = null
    override fun startAdvertising(code: String, onResult: (error: String?) -> Unit) {
        this.code = code; air.hosts[code] = this; onResult(null)
    }
    override fun send(peerId: String, message: GameMessage) { clients[peerId]?.listener?.onMessage("host", message) }
    override fun broadcast(message: GameMessage) { clients.values.toList().forEach { it.listener?.onMessage("host", message) } }
    override fun close() { code?.let { air.hosts.remove(it) }; clients.values.toList().forEach { it.listener?.onPeerDisconnected("host") }; clients.clear() }
}

private class FakeClient(val air: FakeAir, val peerId: String) : ClientTransport {
    override var listener: TransportListener? = null
    var host: FakeHost? = null
    override fun connect(code: String, onResult: (hostPeerId: String?, error: String?) -> Unit) {
        val h = air.hosts[code]
        if (h == null) { onResult(null, "No table found with code $code."); return }
        host = h; h.clients[peerId] = this; onResult("host", null)
    }
    override fun send(peerId: String, message: GameMessage) { host?.listener?.onMessage(this.peerId, message) }
    override fun broadcast(message: GameMessage) {}
    override fun close() { val h = host ?: return; host = null; h.clients.remove(peerId); h.listener?.onPeerDisconnected(peerId) }
}

class GameViewModelNetworkTest {

    private fun phone(air: FakeAir) = GameViewModel().also { it.networkFactory = air }

    private fun startTable(air: FakeAir, joiners: Int): Pair<GameViewModel, List<GameViewModel>> {
        val host = phone(air)
        val code = host.hostGame("Hannah", "👑", GameConfig(startingChips = 1000, smallBlind = 5, bigBlind = 10))
        val phones = (1..joiners).map { i -> phone(air).also { assertTrue(it.joinGame(code, "Guest$i", "🙂")) } }
        return host to phones
    }

    @Test fun hostIsReadyAndGuestsJoinWithTheCode() {
        val air = FakeAir()
        val host = phone(air)
        val code = host.hostGame("Hannah", "👑", GameConfig())
        assertEquals(6, code.length)
        assertEquals(ConnectionStatus.CONNECTED, host.uiState.value.connection)
        val guest = phone(air)
        assertTrue(guest.joinGame(code, "Gus", "🙂"))
        assertEquals(ConnectionStatus.CONNECTED, guest.uiState.value.connection)
        assertFalse(guest.uiState.value.isHost)
        assertEquals(listOf("Hannah", "Gus"), guest.uiState.value.players.map { it.name })   // guest sees the host's table
        assertEquals(guest.uiState.value.players, host.uiState.value.players)
    }

    @Test fun wrongCodeFailsWithAMessage() {
        val air = FakeAir()
        phone(air).hostGame("Hannah", "👑", GameConfig())
        val guest = phone(air)
        assertTrue(guest.joinGame("111111", "Gus", "🙂"))                 // search starts...
        assertEquals(ConnectionStatus.FAILED, guest.uiState.value.connection)   // ...and finds nothing
        assertTrue(guest.uiState.value.errorMessage!!.contains("No table"))
    }

    @Test fun malformedCodeIsRefusedImmediately() {
        val guest = phone(FakeAir())
        assertFalse(guest.joinGame("12ab", "Gus", "🙂"))
        assertEquals("Please enter the 6-digit game code.", guest.uiState.value.errorMessage)
    }

    @Test fun guestsPlayTheirOwnTurnsOnTheirOwnPhones() {
        val air = FakeAir()
        val (host, guests) = startTable(air, joiners = 2)          // Hannah(D), Guest1(SB), Guest2(BB)
        host.startGame()
        assertEquals(GameStage.PRE_FLOP, guests[0].uiState.value.gameStage)
        // 3 players: dealer Hannah acts first
        guests[0].playerAction(PlayerActionType.FOLD)
        assertEquals("It's not your turn.", guests[0].uiState.value.errorMessage)
        host.playerAction(PlayerActionType.CALL)                   // Hannah calls
        assertEquals(guests[0].uiState.value.players[1].id, guests[0].uiState.value.players[guests[0].uiState.value.currentTurnIndex].id)
        guests[0].playerAction(PlayerActionType.CALL)              // Guest1 completes small blind
        guests[1].playerAction(PlayerActionType.CHECK)             // Guest2 checks the option
        assertEquals(GameStage.FLOP, host.uiState.value.gameStage)
        assertEquals(GameStage.FLOP, guests[1].uiState.value.gameStage)
        assertEquals(30, guests[1].uiState.value.pot)
    }

    @Test fun guestsCannotRunTheTable() {
        val (_, guests) = startTable(FakeAir(), joiners = 1)
        guests[0].startGame()
        assertEquals("Only the host can do that.", guests[0].uiState.value.errorMessage)
    }

    @Test fun cannotJoinWhileAHandIsRunning() {
        val air = FakeAir()
        val host = phone(air)
        val code = host.hostGame("Hannah", "👑", GameConfig())
        val g1 = phone(air); g1.joinGame(code, "G1", "🙂")
        host.startGame()
        val late = phone(air); late.joinGame(code, "Late", "🙂")
        assertEquals(ConnectionStatus.FAILED, late.uiState.value.connection)
        assertTrue(late.uiState.value.errorMessage!!.contains("in progress"))
        assertEquals(2, host.uiState.value.players.size)
    }

    @Test fun reconnectKeepsTheSameSeat() {
        val air = FakeAir()
        val host = phone(air)
        val code = host.hostGame("Hannah", "👑", GameConfig())
        val guest = phone(air); guest.joinGame(code, "Gus", "🙂")
        val seatId = guest.uiState.value.myPlayerId
        // phone drops out of range
        (air.hosts[code]!!.clients.values.first()).close()
        assertEquals(2, host.uiState.value.players.size)
        guest.reconnect()
        assertEquals(ConnectionStatus.CONNECTED, guest.uiState.value.connection)
        assertEquals(2, host.uiState.value.players.size)                         // no duplicate Gus
        assertEquals(1, host.uiState.value.players.count { it.id == seatId })
    }

    @Test fun hostUndoReachesEveryPhone() {
        val (host, guests) = startTable(FakeAir(), joiners = 2)
        host.startGame()
        host.playerAction(PlayerActionType.CALL)
        assertTrue(host.uiState.value.canUndo)
        assertFalse(guests[0].uiState.value.canUndo)       // only the host sees Undo
        host.undo()
        assertEquals(15, guests[1].uiState.value.pot)
    }

    @Test fun hostCashingOutAtGameOverDoesNotStrandGuests() {
        val air = FakeAir()
        val host = phone(air)
        val code = host.hostGame("Hannah", "👑", GameConfig(startingChips = 10, buyInAmount = 5, smallBlind = 5, bigBlind = 10))
        val guest = phone(air); guest.joinGame(code, "Gus", "🙂")
        host.startGame()
        host.playerAction(PlayerActionType.ALL_IN)                       // heads-up shove: betting is over
        val winner = host.uiState.value.myPlayerId
        host.voteWinners(listOf(winner)); guest.voteWinners(listOf(winner))   // both phones agree: Hannah wins everything
        assertEquals(GameStage.HAND_COMPLETE, guest.uiState.value.gameStage)
        assertEquals(20, guest.uiState.value.players.first { it.name == "Hannah" }.chipStack)

        host.leaveGame()                                                 // host taps "Cash out" first

        assertNull(guest.uiState.value.errorMessage)                     // no "lost connection" scare
        assertEquals(GameStage.HAND_COMPLETE, guest.uiState.value.gameStage)   // final standings still on screen
        assertEquals(2, guest.uiState.value.players.size)
    }

    private fun gameOverTable(air: FakeAir): Triple<GameViewModel, GameViewModel, String> {
        val host = phone(air)
        val code = host.hostGame("Hannah", "👑", GameConfig(startingChips = 10, buyInAmount = 5, smallBlind = 5, bigBlind = 10))
        val guest = phone(air); guest.joinGame(code, "Gus", "🙂")
        host.startGame()
        host.playerAction(PlayerActionType.ALL_IN)
        val winner = host.uiState.value.myPlayerId
        host.voteWinners(listOf(winner)); guest.voteWinners(listOf(winner))      // both phones agree: Hannah won
        return Triple(host, guest, code)
    }

    @Test fun guestCashOutGetsAReceiptFromTheHost() {
        val air = FakeAir()
        val (host, guest, _) = gameOverTable(air)
        assertTrue(guest.uiState.value.gameOver)
        guest.cashOut()
        assertEquals(0L, guest.uiState.value.cashedOutCents)                       // Gus lost everything
        assertEquals(listOf("Hannah"), host.uiState.value.players.map { it.name })
    }

    @Test fun hostCashOutShowsReceiptImmediately_andWinnerGetsThePot() {
        val air = FakeAir()
        val (host, _, _) = gameOverTable(air)
        host.cashOut()
        assertEquals(1000L, host.uiState.value.cashedOutCents)                     // 20 chips * $5 / 10 = $10.00
    }

    @Test fun cashOutIsRefusedMidGame() {
        val air = FakeAir()
        val host = phone(air)
        val code = host.hostGame("Hannah", "👑", GameConfig())
        val guest = phone(air); guest.joinGame(code, "Gus", "🙂")
        host.startGame()
        host.cashOut()
        assertNull(host.uiState.value.cashedOutCents)
        assertEquals("You can only cash out between hands.", host.uiState.value.errorMessage)
    }

    @Test fun guestCanStillCashOutAfterTheHostHasLeft() {
        val air = FakeAir()
        val (host, guest, _) = gameOverTable(air)
        host.leaveGame()
        assertNull(guest.uiState.value.errorMessage)                               // quiet: the game was over
        guest.cashOut()                                                            // host unreachable: uses last standings
        assertEquals(0L, guest.uiState.value.cashedOutCents)
    }

    @Test fun playAnotherHandKeepsWinningsAndRebuysTheLoser() {
        val air = FakeAir()
        val (host, guest, _) = gameOverTable(air)
        guest.playOn(); host.playOn()
        assertTrue(host.uiState.value.readyIds.size == 2)
        host.nextHand()
        assertEquals(GameStage.PRE_FLOP, guest.uiState.value.gameStage)
        assertFalse(guest.uiState.value.gameOver)
        assertEquals(30, guest.uiState.value.players.sumOf { it.chipStack } + guest.uiState.value.pot)
    }

    @Test fun hostCannotPickTheWinnerAlone() {
        val air = FakeAir()
        val host = phone(air)
        val code = host.hostGame("Hannah", "👑", GameConfig(startingChips = 10, buyInAmount = 5, smallBlind = 5, bigBlind = 10))
        val guest = phone(air); guest.joinGame(code, "Gus", "🙂")
        host.startGame(); host.playerAction(PlayerActionType.ALL_IN)
        val me = host.uiState.value.myPlayerId
        host.voteWinners(listOf(me))
        assertEquals(GameStage.SHOWDOWN, guest.uiState.value.gameStage)             // still waiting for Gus
        assertEquals(setOf(me), guest.uiState.value.votedIds)                       // Gus can see who has voted
        guest.voteWinners(listOf(me))
        assertEquals(GameStage.HAND_COMPLETE, guest.uiState.value.gameStage)
    }

    @Test fun disagreeingVotesShowANoticeOnEveryPhone() {
        val air = FakeAir()
        val host = phone(air)
        val code = host.hostGame("Hannah", "👑", GameConfig(startingChips = 10, buyInAmount = 5, smallBlind = 5, bigBlind = 10))
        val guest = phone(air); guest.joinGame(code, "Gus", "🙂")
        host.startGame(); host.playerAction(PlayerActionType.ALL_IN)
        host.voteWinners(listOf(host.uiState.value.myPlayerId))
        guest.voteWinners(listOf(guest.uiState.value.myPlayerId))                   // each claims the pot
        assertEquals(GameStage.SHOWDOWN, host.uiState.value.gameStage)
        assertTrue(guest.uiState.value.voteNotice!!.contains("didn't match"))
        assertTrue(host.uiState.value.votedIds.isEmpty())
    }

    @Test fun hostCannotFoldForAGuestWhoseTurnItIs() {
        val air = FakeAir()
        val (host, guests) = startTable(air, joiners = 2)          // Hannah(D), Guest1(SB), Guest2(BB)
        host.startGame()
        host.playerAction(PlayerActionType.CALL)                   // Hannah acts first
        host.playerAction(PlayerActionType.FOLD)                   // now it is Guest1's turn, not hers
        assertEquals("It's not your turn.", host.uiState.value.errorMessage)
        assertEquals("Active", host.uiState.value.players.first { it.name == "Guest1" }.status)
    }

    // ------------------------------------------------------------ live activity history

    /** Plays one whole hand heads-up by always calling/checking, then both phones vote for the host as winner. */
    private fun playCheckDownHand(host: GameViewModel, guest: GameViewModel) {
        var guard = 0
        while (host.uiState.value.gameStage != GameStage.SHOWDOWN && guard++ < 50) {
            val s = host.uiState.value
            val p = s.players[s.currentTurnIndex]
            val owner = if (p.id == host.uiState.value.myPlayerId) host else guest
            owner.playerAction(if (s.currentBetToCall > p.currentBet) PlayerActionType.CALL else PlayerActionType.CHECK)
        }
        assertEquals(GameStage.SHOWDOWN, host.uiState.value.gameStage)
        val winner = host.uiState.value.myPlayerId
        host.voteWinners(listOf(winner)); guest.voteWinners(listOf(winner))
    }

    @Test fun guestKeepsTheWholeActivityHistory_notJustTheLastThirtyLines() {
        val air = FakeAir()
        val host = phone(air)
        val code = host.hostGame("Hannah", "👑", GameConfig(startingChips = 1000, smallBlind = 5, bigBlind = 10))
        val guest = phone(air); guest.joinGame(code, "Gus", "🙂")
        host.startGame()
        playCheckDownHand(host, guest)
        repeat(4) { host.nextHand(); playCheckDownHand(host, guest) }           // five hands in total
        val hostHistory = host.uiState.value.handHistory
        assertTrue("expected a long history, got ${hostHistory.size}", hostHistory.size > 40)
        assertEquals(hostHistory, guest.uiState.value.handHistory)              // identical, full length
        assertEquals("Table created by Hannah.", guest.uiState.value.handHistory.first())
    }

    @Test fun undoShortensTheHistoryOnEveryPhone() {
        val air = FakeAir()
        val host = phone(air)
        val code = host.hostGame("Hannah", "👑", GameConfig(startingChips = 1000, smallBlind = 5, bigBlind = 10))
        val guest = phone(air); guest.joinGame(code, "Gus", "🙂")
        host.startGame()
        val before = host.uiState.value.handHistory.size
        host.playerAction(PlayerActionType.CALL)
        assertTrue(guest.uiState.value.handHistory.size > before)
        host.undo()
        assertEquals(before, host.uiState.value.handHistory.size)
        assertEquals(host.uiState.value.handHistory, guest.uiState.value.handHistory)
    }

    @Test fun reconnectingKeepsTheHistoryAlreadyOnThePhone() {
        val air = FakeAir()
        val host = phone(air)
        val code = host.hostGame("Hannah", "👑", GameConfig())
        val guest = phone(air); guest.joinGame(code, "Gus", "🙂")
        host.startGame()
        val seen = guest.uiState.value.handHistory
        (air.hosts[code]!!.clients.values.first()).close()                      // phone drops
        guest.reconnect()
        assertTrue(guest.uiState.value.handHistory.containsAll(seen))
        assertEquals(host.uiState.value.handHistory, guest.uiState.value.handHistory)
    }

    @Test fun guestCashesOutAfterAnOrdinaryHand_hostDealsOnWithTheRest() {
        val air = FakeAir()
        val (host, guests) = startTable(air, joiners = 2)          // Hannah (D), Guest1 (SB), Guest2 (BB)
        host.startGame()
        host.playerAction(PlayerActionType.FOLD)                   // Hannah folds
        guests[0].playerAction(PlayerActionType.FOLD)              // Guest1 folds: Guest2 wins the blinds
        assertEquals(GameStage.HAND_COMPLETE, host.uiState.value.gameStage)
        assertFalse(host.uiState.value.gameOver)
        guests[0].cashOut()
        assertEquals(9950L, guests[0].uiState.value.cashedOutCents)                // 995 chips = $99.50
        assertEquals(listOf("Hannah", "Guest2"), host.uiState.value.players.map { it.name })
        host.nextHand()
        assertEquals(GameStage.PRE_FLOP, guests[1].uiState.value.gameStage)
    }
}

