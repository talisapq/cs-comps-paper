package com.example.chipr

import com.example.chipr.engine.TableState
import com.example.chipr.model.GameConfig
import com.example.chipr.model.GameStage
import com.example.chipr.model.Player
import com.example.chipr.model.PlayerActionType
import com.example.chipr.net.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

/** A fake "air" between phones. Messages are delivered instantly and in order. */
private class Hub {
    val host = FakeTransport(this, "host", isHost = true)
    val clients = mutableMapOf<String, FakeTransport>()
    fun newClient(peerId: String) = FakeTransport(this, peerId, isHost = false).also { clients[peerId] = it }
    fun disconnect(peerId: String) {
        val c = clients[peerId] ?: return
        c.connected = false
        host.listener?.onPeerDisconnected(peerId)
        c.listener?.onPeerDisconnected("host")
    }
}

private class FakeTransport(val hub: Hub, val id: String, val isHost: Boolean) : Transport {
    override var listener: TransportListener? = null
    var connected = true
    var dropBroadcasts = false      // simulates a link that is too new to receive broadcasts yet
    override fun send(peerId: String, message: GameMessage) {
        if (isHost) hub.clients[peerId]?.takeIf { it.connected }?.listener?.onMessage("host", message)
        else if (connected) hub.host.listener?.onMessage(id, message)
    }
    override fun broadcast(message: GameMessage) {
        if (isHost && !dropBroadcasts) hub.clients.values.filter { it.connected }.forEach { it.listener?.onMessage("host", message) }
    }
    override fun close() {}
}

private class Phone(hub: Hub, val peerId: String, val playerId: String, val name: String) {
    var latest: TableState? = null
    var joined = false
    var joinRejectedReason: String? = null
    var hostLost = false
    var cashedOutCents: Long? = null
    val rejections = mutableListOf<String>()
    val session = ClientSession(
        transport = hub.newClient(peerId), hostPeerId = "host", myPlayerId = playerId, name = name, avatar = "🙂",
        onJoined = { joined = true }, onJoinRejected = { joinRejectedReason = it },
        onState = { latest = it }, onRejected = { rejections += it }, onHostLost = { hostLost = true },
        onCashedOut = { cashedOutCents = it }
    )
}

private class Room(chips: Int = 1000, sb: Int = 5, bb: Int = 10, phones: Int = 3) {
    val hub = Hub()
    var hostTable: TableState? = null
    val hostErrors = mutableListOf<String>()
    val host = HostSession(
        hub.host,
        Player(id = "H", name = "Host", avatar = "👑", chipStack = chips, isHost = true),
        GameConfig(startingChips = chips, smallBlind = sb, bigBlind = bb),
        onState = { hostTable = it }, onError = { hostErrors += it }
    )
    val phones = (1..phones).map { Phone(hub, "peer$it", "P$it", "Player$it") }
    fun joinAll() = phones.forEach { it.session.join() }
    /** Whichever phone (or the host) is up. */
    fun actor(): Pair<Phone?, TableState> {
        val t = host.table
        val cur = t.currentPlayer!!
        return phones.firstOrNull { it.playerId == cur.id } to t
    }
    fun act(a: PlayerActionType, amt: Int = 0) {
        val (phone, _) = actor()
        if (phone != null) phone.session.request(ActionRequest(a, amt)) else host.hostRequest(ActionRequest(a, amt))
    }
    fun assertEveryoneInSync() {
        val expected = HostSession.snapshotOf(host.table)
        phones.filter { it.joined }.forEach { assertEquals("${it.name} out of sync", expected, it.latest) }
    }
    fun total() = host.table.players.sumOf { it.chipStack } + host.table.pot
    /** Everybody (host and every phone) votes for the same winner(s). */
    fun allVote(winners: List<String>) {
        host.hostRequest(VoteWinnersRequest(winners))
        phones.filter { it.joined }.forEach { it.session.request(VoteWinnersRequest(winners)) }
    }
    /** 4-player hand: everybody limps and checks down to showdown. */
    fun playToShowdown() {
        host.hostRequest(StartGameRequest)
        act(PlayerActionType.CALL); act(PlayerActionType.CALL); act(PlayerActionType.CALL); act(PlayerActionType.CHECK)
        repeat(3) { repeat(4) { act(PlayerActionType.CHECK) } }
        assertEquals(GameStage.SHOWDOWN, host.table.stage)
    }
}

class NetworkSessionTest {

    @Test fun phonesJoinAndAllSeeTheSameLobby() {
        val r = Room(); r.joinAll()
        assertTrue(r.phones.all { it.joined })
        assertEquals(listOf("Host", "Player1", "Player2", "Player3"), r.host.table.players.map { it.name })
        assertEquals(GameStage.LOBBY, r.host.table.stage)
        r.assertEveryoneInSync()
    }

    @Test fun joinerGetsTheTableImmediately_evenIfBroadcastsDoNotReachItYet() {
        val r = Room(phones = 0)
        r.hub.host.dropBroadcasts = true
        val p = Phone(r.hub, "slow", "S1", "Slow")
        p.session.join()
        assertTrue(p.joined)
        assertNotNull(p.latest)
        assertEquals(listOf("Host", "Slow"), p.latest!!.players.map { it.name })
    }

    @Test fun onlyHostCanStartTheGame() {
        val r = Room(); r.joinAll()
        r.phones[0].session.request(StartGameRequest)
        assertEquals(GameStage.LOBBY, r.host.table.stage)
        assertEquals(listOf("Only the host can do that."), r.phones[0].rejections)
        r.host.hostRequest(StartGameRequest)
        assertEquals(GameStage.PRE_FLOP, r.host.table.stage)
        r.assertEveryoneInSync()
    }

    @Test fun onlyThePlayerWhoseTurnItIsCanAct() {
        val r = Room(); r.joinAll(); r.host.hostRequest(StartGameRequest)
        // 4 players: H dealer, P1 SB, P2 BB, P3 first to act
        val notTurn = r.phones[0]
        notTurn.session.request(ActionRequest(PlayerActionType.FOLD))
        assertEquals(listOf("It's not your turn."), notTurn.rejections)
        assertEquals("P3", r.host.table.currentPlayer!!.id)
        r.phones[2].session.request(ActionRequest(PlayerActionType.CALL))   // P3 calls
        assertEquals("H", r.host.table.currentPlayer!!.id)
        assertEquals(25, r.host.table.pot)
        r.assertEveryoneInSync()
    }

    @Test fun fullHandOverTheNetwork_allPlayersVoteForTheWinner() {
        val r = Room(); r.joinAll(); r.playToShowdown()
        assertEquals(1, r.host.table.pots.size)
        assertEquals(40, r.host.table.pots[0].amount)
        r.allVote(listOf("P2"))
        assertEquals(GameStage.HAND_COMPLETE, r.host.table.stage)
        assertEquals(1030, r.host.table.players.first { it.id == "P2" }.chipStack)
        assertEquals(4000, r.total())
        r.assertEveryoneInSync()
        r.host.hostRequest(NextHandRequest)
        assertEquals(1, r.host.table.dealerIndex)           // button moved to Player1
        r.assertEveryoneInSync()
    }

    @Test fun cannotJoinMidHand_butCanBetweenHands() {
        val r = Room(phones = 2); r.joinAll(); r.host.hostRequest(StartGameRequest)
        val late = Phone(r.hub, "late", "L1", "Late")
        late.session.join()
        assertFalse(late.joined)
        assertTrue(late.joinRejectedReason!!.contains("in progress"))
        // everyone folds to end the hand, then the late player is allowed in
        r.act(PlayerActionType.FOLD); r.act(PlayerActionType.FOLD)
        assertEquals(GameStage.HAND_COMPLETE, r.host.table.stage)
        late.joinRejectedReason = null
        late.session.join()
        assertTrue(late.joined)
        assertEquals(4, r.host.table.players.size)
    }

    @Test fun reconnectingPhoneKeepsItsSeatAndChips() {
        val r = Room(); r.joinAll(); r.host.hostRequest(StartGameRequest)
        r.act(PlayerActionType.CALL)                                   // P3 puts chips in
        val chipsBefore = r.host.table.players.first { it.id == "P3" }.chipStack
        r.hub.disconnect("peer3")
        assertTrue(r.phones[2].hostLost)
        assertTrue(r.host.table.log.last().contains("lost connection"))
        // phone comes back on a new connection (new endpoint id), same player id
        val back = Phone(r.hub, "peer3b", "P3", "Player3")
        back.session.join()
        assertTrue(back.joined)
        assertEquals(4, r.host.table.players.size)
        assertEquals(chipsBefore, r.host.table.players.first { it.id == "P3" }.chipStack)
        assertNotNull(back.latest)
        assertEquals(HostSession.snapshotOf(r.host.table), back.latest)
    }

    @Test fun hostCanActForADroppedPlayer() {
        val r = Room(); r.joinAll(); r.host.hostRequest(StartGameRequest)
        r.hub.disconnect("peer3")                                      // P3 is up first and has vanished
        r.host.hostRequest(ActionRequest(PlayerActionType.FOLD))
        assertEquals("Folded", r.host.table.players.first { it.id == "P3" }.status)
    }

    @Test fun duplicateNamesGetSuffixAndFullTableIsRejected() {
        val r = Room(phones = 0)
        val a = Phone(r.hub, "a", "A", "Sam"); val b = Phone(r.hub, "b", "B", "sam")
        a.session.join(); b.session.join()
        assertEquals(listOf("Host", "Sam", "sam (2)"), r.host.table.players.map { it.name })
        val extra = (1..6).map { Phone(r.hub, "x$it", "X$it", "X$it") }
        extra.forEach { it.session.join() }
        assertEquals(9, r.host.table.players.size)
        val tenth = Phone(r.hub, "ten", "T", "Ten"); tenth.session.join()
        assertEquals("The table is full.", tenth.joinRejectedReason)
    }

    @Test fun undoIsHostOnlyAndSyncsEveryone() {
        val r = Room(); r.joinAll(); r.host.hostRequest(StartGameRequest)
        r.act(PlayerActionType.CALL)
        r.phones[0].session.request(UndoRequest)
        assertEquals("Only the host can do that.", r.phones[0].rejections.last())
        r.host.hostRequest(UndoRequest)
        assertEquals("P3", r.host.table.currentPlayer!!.id)
        assertEquals(15, r.host.table.pot)
        r.assertEveryoneInSync()
    }

    @Test fun rebuyOnlyForYourself() {
        val r = Room(chips = 10, phones = 1); r.joinAll(); r.host.hostRequest(StartGameRequest)
        r.act(PlayerActionType.ALL_IN)                                  // heads-up shove ends betting
        r.allVote(listOf("H"))
        r.phones[0].session.request(RebuyRequest("H"))
        assertTrue(r.phones[0].rejections.last().contains("yourself"))
        r.phones[0].session.request(RebuyRequest("P1"))
        assertEquals(10, r.host.table.players.first { it.id == "P1" }.chipStack)
    }

    @Test fun phoneBeforeJoiningCannotDoAnything() {
        val r = Room(phones = 1)
        r.phones[0].session.request(StartGameRequest)
        assertEquals("You haven't joined this table.", r.phones[0].rejections.last())
    }

    // ------------------------------------------------------------ chaos

    @Test fun randomChaosFromManyPhones_everyoneStaysInSync_andChipsNeverChange() {
        val rnd = Random(777)
        repeat(150) { game ->
            val r = Room(chips = 200, sb = 2, bb = 4, phones = 4); r.joinAll()
            r.host.hostRequest(StartGameRequest)
            var steps = 0
            while (steps++ < 400 && !com.example.chipr.engine.ChipEngine.isGameOver(r.host.table)) {
                val t = r.host.table
                when (t.stage) {
                    GameStage.SHOWDOWN -> {
                        val i = t.pendingPotIndices.first()
                        val el = t.pots[i].eligibleIds
                        r.allVote(el.shuffled(rnd).take(1 + rnd.nextInt(el.size)))
                    }
                    GameStage.HAND_COMPLETE -> r.host.hostRequest(NextHandRequest)
                    else -> {
                        val roll = rnd.nextInt(10)
                        if (roll < 2) {   // a random phone does something it may not be allowed to do
                            val p = r.phones.random(rnd)
                            val junk = listOf(ActionRequest(PlayerActionType.RAISE, rnd.nextInt(500)), UndoRequest,
                                StartGameRequest, ForceShowdownRequest, NextHandRequest, AwardPotRequest(0, listOf(p.playerId)))
                            p.session.request(junk.random(rnd))
                        } else {
                            val toCall = t.currentBetToCall - t.currentPlayer!!.currentBet
                            val a = when {
                                roll == 2 -> PlayerActionType.FOLD
                                roll == 3 -> PlayerActionType.ALL_IN
                                roll < 5 -> PlayerActionType.RAISE
                                toCall > 0 -> PlayerActionType.CALL
                                else -> PlayerActionType.CHECK
                            }
                            val amt = com.example.chipr.engine.ChipEngine.minRaiseTo(t) + rnd.nextInt(20)
                            r.act(a, amt)
                            // if that was illegal the engine refused it; fall back to a safe move so the hand ends
                            val cur = r.host.table
                            if (cur === t) r.act(if (toCall > 0) PlayerActionType.CALL else PlayerActionType.CHECK)
                        }
                    }
                }
                assertEquals("chips changed in game $game", 1000, r.total())   // host + 4 phones x 200
                r.assertEveryoneInSync()
            }
        }
    }

    // ------------------------------------------------------------ game over: cash out / play another hand

    /** Host + P1, 10 chips each ($5 buy-in): host shoves and wins everything. */
    private fun gameOverRoom(): Room {
        val r = Room(chips = 10, phones = 1); r.joinAll(); r.host.hostRequest(StartGameRequest)
        r.act(PlayerActionType.ALL_IN)
        r.allVote(listOf("H"))
        assertTrue(r.host.table.gameOver)
        return r
    }

    @Test fun guestCashOutIsConfirmedByTheHostAndSeatIsRemoved() {
        val r = gameOverRoom()
        r.phones[0].session.request(CashOutRequest)
        assertEquals(0L, r.phones[0].cashedOutCents)                       // busted guest leaves with $0
        assertEquals(listOf("Host"), r.host.table.players.map { it.name })
        assertTrue(r.host.table.log.last().contains("cashed out"))
        r.phones[0].session.request(PlayOnRequest)                          // no longer seated
        assertEquals("You haven't joined this table.", r.phones[0].rejections.last())
    }

    @Test fun guestWhoWinsEverythingCashesOutTheWholePot() {
        val r = Room(chips = 10, phones = 1); r.joinAll(); r.host.hostRequest(StartGameRequest)
        r.act(PlayerActionType.ALL_IN)                                      // host (dealer/SB) calls the guest's blind all-in
        r.allVote(listOf("P1"))                // guest wins all 20 chips
        assertTrue(r.host.table.gameOver)
        r.phones[0].session.request(CashOutRequest)
        assertEquals(20000L, r.phones[0].cashedOutCents)                    // 20 chips * $100 buy-in / 10 starting chips = $200.00
        assertEquals(listOf("Host"), r.host.table.players.map { it.name })
    }

    @Test fun nextHandStartsOnlyWhenEveryoneChose_andEveryonePhoneUpdates() {
        val r = gameOverRoom()
        r.host.hostRequest(NextHandRequest)
        assertTrue(r.hostErrors.last().contains("Game over"))
        r.phones[0].session.request(PlayOnRequest)
        r.host.hostRequest(PlayOnRequest)
        r.host.hostRequest(NextHandRequest)
        assertEquals(GameStage.PRE_FLOP, r.host.table.stage)
        assertEquals(30, r.total())                                         // 20 carried over + 10 rebuy
        r.assertEveryoneInSync()
    }

    @Test fun cashOutNotDuringAHand_andHostCannotCashOutThroughTheNetwork() {
        val r = Room(phones = 1); r.joinAll(); r.host.hostRequest(StartGameRequest)
        r.phones[0].session.request(CashOutRequest)
        assertTrue(r.phones[0].rejections.last().contains("between hands"))
        assertNull(r.phones[0].cashedOutCents)
        r.host.hostRequest(CashOutRequest)
        assertTrue(r.hostErrors.last().contains("leaving"))
    }

    // ------------------------------------------------------------ only the player whose turn it is can act

    @Test fun hostCannotActForAPlayerWhoseTurnItIs() {
        val r = Room(); r.joinAll(); r.host.hostRequest(StartGameRequest)
        assertEquals("P3", r.host.table.currentPlayer!!.id)           // P3 is up, and connected
        r.host.hostRequest(ActionRequest(PlayerActionType.FOLD))
        assertEquals("It's not your turn.", r.hostErrors.last())
        assertEquals("P3", r.host.table.currentPlayer!!.id)           // nothing changed
        assertEquals("Active", r.host.table.players.first { it.id == "P3" }.status)
    }

    @Test fun hostCanOnlyActForAnOfflinePlayer_andTheyAreMarkedOffline() {
        val r = Room(); r.joinAll(); r.host.hostRequest(StartGameRequest)
        r.hub.disconnect("peer3")
        assertTrue("P3" in r.host.table.offlineIds)
        r.host.hostRequest(ActionRequest(PlayerActionType.FOLD))       // allowed: P3's phone is gone
        assertEquals("Folded", r.host.table.players.first { it.id == "P3" }.status)
        // P3 comes back: offline flag clears
        val back = Phone(r.hub, "peer3b", "P3", "Player3"); back.session.join()
        assertFalse("P3" in r.host.table.offlineIds)
    }

    // ------------------------------------------------------------ everybody votes on the winner

    @Test fun hostAloneCannotDecideThePot() {
        val r = Room(); r.joinAll(); r.playToShowdown()
        r.host.hostRequest(VoteWinnersRequest(listOf("H")))             // the host votes for himself...
        assertEquals(GameStage.SHOWDOWN, r.host.table.stage)            // ...and nothing happens
        assertEquals(setOf("H"), r.host.table.winnerVotes.keys)
        // the old host-only award is refused outright
        r.host.hostRequest(AwardPotRequest(0, listOf("H")))
        assertEquals("Winners are decided by everyone voting.", r.hostErrors.last())
        assertEquals(GameStage.SHOWDOWN, r.host.table.stage)
        assertEquals(4000, r.total())
    }

    @Test fun potIsPaidOnlyWhenTheLastPlayerVotesTheSame() {
        val r = Room(); r.joinAll(); r.playToShowdown()
        r.host.hostRequest(VoteWinnersRequest(listOf("P1")))
        r.phones[0].session.request(VoteWinnersRequest(listOf("P1")))
        r.phones[1].session.request(VoteWinnersRequest(listOf("P1")))
        assertEquals(GameStage.SHOWDOWN, r.host.table.stage)            // P3 hasn't voted yet
        r.phones[2].session.request(VoteWinnersRequest(listOf("P1")))
        assertEquals(GameStage.HAND_COMPLETE, r.host.table.stage)
        assertEquals(1030, r.host.table.players.first { it.id == "P1" }.chipStack)   // 1000 - 10 paid + 40 won
        r.assertEveryoneInSync()
    }

    @Test fun mismatchedVotesAreClearedAndEveryoneVotesAgain() {
        val r = Room(); r.joinAll(); r.playToShowdown()
        r.host.hostRequest(VoteWinnersRequest(listOf("H")))             // host claims the pot
        r.phones.forEach { it.session.request(VoteWinnersRequest(listOf("P2"))) }
        assertEquals(GameStage.SHOWDOWN, r.host.table.stage)
        assertTrue(r.host.table.winnerVotes.isEmpty())
        assertTrue(r.host.table.voteNotice!!.contains("didn't match"))
        r.phones.forEach { assertTrue(it.latest!!.voteNotice!!.contains("Host: Host")) }   // everyone sees who voted what
        r.allVote(listOf("P2"))
        assertEquals(GameStage.HAND_COMPLETE, r.host.table.stage)
        assertEquals(1030, r.host.table.players.first { it.id == "P2" }.chipStack)
        assertEquals(990, r.host.table.players.first { it.id == "H" }.chipStack)      // lost their 10; claiming the pot got them nothing
    }

    @Test fun aPlayerCanChangeTheirVoteBeforeTheLastOneIsIn() {
        val r = Room(); r.joinAll(); r.playToShowdown()
        r.phones[0].session.request(VoteWinnersRequest(listOf("H")))
        r.phones[0].session.request(VoteWinnersRequest(listOf("P3")))   // changed their mind
        r.host.hostRequest(VoteWinnersRequest(listOf("P3")))
        r.phones[1].session.request(VoteWinnersRequest(listOf("P3")))
        r.phones[2].session.request(VoteWinnersRequest(listOf("P3")))
        assertEquals(GameStage.HAND_COMPLETE, r.host.table.stage)
        assertEquals(1030, r.host.table.players.first { it.id == "P3" }.chipStack)
    }

    @Test fun splitPotNeedsEveryoneToPickTheSamePair() {
        val r = Room(); r.joinAll(); r.playToShowdown()
        r.allVote(listOf("P1", "P2"))
        assertEquals(GameStage.HAND_COMPLETE, r.host.table.stage)
        assertEquals(1010, r.host.table.players.first { it.id == "P1" }.chipStack)   // 990 + 20
        assertEquals(1010, r.host.table.players.first { it.id == "P2" }.chipStack)
    }

    @Test fun aDroppedPlayerDoesNotBlockTheVote_andTheVoteSettlesWhenTheyDrop() {
        val r = Room(); r.joinAll(); r.playToShowdown()
        r.host.hostRequest(VoteWinnersRequest(listOf("P1")))
        r.phones[0].session.request(VoteWinnersRequest(listOf("P1")))
        r.phones[1].session.request(VoteWinnersRequest(listOf("P1")))
        assertEquals(GameStage.SHOWDOWN, r.host.table.stage)            // waiting on P3
        r.hub.disconnect("peer3")                                       // P3's phone dies
        assertEquals(GameStage.HAND_COMPLETE, r.host.table.stage)       // the rest already agreed
        assertEquals(1030, r.host.table.players.first { it.id == "P1" }.chipStack)
    }

    @Test fun cannotVoteForSomeoneWhoIsNotInThePot() {
        val r = Room(); r.joinAll(); r.playToShowdown()
        r.phones[0].session.request(VoteWinnersRequest(listOf("nobody")))
        assertTrue(r.phones[0].rejections.last().contains("isn't eligible"))
        r.phones[0].session.request(VoteWinnersRequest(emptyList()))
        assertTrue(r.phones[0].rejections.last().contains("at least one"))
    }

    @Test fun guestCanCashOutAfterAnOrdinaryHand_andTheGameGoesOn() {
        val r = Room(phones = 2); r.joinAll(); r.host.hostRequest(StartGameRequest)   // Host (D), P1 (SB), P2 (BB)
        r.act(PlayerActionType.FOLD); r.act(PlayerActionType.FOLD)                    // P2 wins the blinds
        assertEquals(GameStage.HAND_COMPLETE, r.host.table.stage)
        assertFalse(r.host.table.gameOver)
        r.phones[0].session.request(CashOutRequest)                                   // P1 leaves with 995 chips
        assertEquals(9950L, r.phones[0].cashedOutCents)                               // 995 * $100 / 1000 = $99.50
        assertEquals(listOf("Host", "Player2"), r.host.table.players.map { it.name })
        assertFalse(r.host.table.gameOver)
        r.assertEveryoneInSync()
        r.host.hostRequest(NextHandRequest)                                           // the other two keep playing
        assertEquals(GameStage.PRE_FLOP, r.host.table.stage)
    }
}

