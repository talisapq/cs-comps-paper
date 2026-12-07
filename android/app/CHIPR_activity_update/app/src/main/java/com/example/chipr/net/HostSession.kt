package com.example.chipr.net

import com.example.chipr.engine.CashOut
import com.example.chipr.engine.ChipEngine
import com.example.chipr.engine.EngineResult
import com.example.chipr.engine.TableState
import com.example.chipr.model.GameConfig
import com.example.chipr.model.GameStage
import com.example.chipr.model.Player

/**
 * Runs on the HOST phone. Owns the one true TableState, validates every request with the rules below,
 * runs it through ChipEngine, and broadcasts the new table to everybody.
 *
 * Who may do what:
 *  - Betting action: ONLY the player whose turn it is. The one exception: the host may act for a player
 *    whose phone is offline, so a dropped connection can't freeze the table
 *  - Winner of a pot: every player in the hand votes; the pot is paid when all votes match
 *    (nobody, including the host, can award a pot alone)
 *  - Start game / next hand / showdown / undo: host only
 *  - Rebuy: yourself (or the host for anyone)
 *  - Join: only before the first hand or between hands
 */
class HostSession(
    private val transport: Transport,
    hostPlayer: Player,
    config: GameConfig,
    private val onState: (TableState) -> Unit,
    private val onError: (String) -> Unit,
    private val maxPlayers: Int = MAX_PLAYERS
) : TransportListener {

    companion object {
        const val MAX_PLAYERS = 9
        /** Nearby payloads are limited to 32 KB, so only the latest log lines are sent to phones. */
        const val LOG_LIMIT = 30

        /** What phones receive: the table with only the newest log lines, plus how many lines were left out. */
        fun snapshotOf(table: TableState): TableState {
            val tail = table.log.takeLast(LOG_LIMIT)
            return table.copy(log = tail, logOffset = table.log.size - tail.size)
        }
        private const val HOST_ONLY = "Only the host can do that."
        private const val VOTE_ONLY = "Winners are decided by everyone voting."
    }

    val hostId: String = hostPlayer.id

    var table: TableState = TableState(
        players = listOf(hostPlayer),
        config = config,
        log = listOf("Table created by ${hostPlayer.name}.")
    )
        private set

    private val undoStack = ArrayDeque<TableState>()
    private val peerToPlayer = mutableMapOf<String, String>()

    val canUndo: Boolean get() = undoStack.isNotEmpty()

    init {
        transport.listener = this
        publish()
    }

    /** The host phone's own buttons call this. */
    fun hostRequest(message: GameMessage) = handle(hostId, message, onError) {}

    fun close() = transport.close()

    // ------------------------------------------------------------ incoming from phones

    override fun onMessage(peerId: String, message: GameMessage) {
        if (message is JoinRequest) {
            handleJoin(peerId, message)
            return
        }
        val playerId = peerToPlayer[peerId]
        if (playerId == null) {
            transport.send(peerId, RequestRejected("You haven't joined this table."))
            return
        }
        handle(
            from = playerId,
            message = message,
            reject = { transport.send(peerId, RequestRejected(it)) },
            reply = { transport.send(peerId, it) }
        )
    }

    override fun onPeerDisconnected(peerId: String) {
        val playerId = peerToPlayer.remove(peerId) ?: return
        val name = table.players.firstOrNull { it.id == playerId }?.name ?: return
        // They can no longer vote, so don't make everyone wait for them (this may settle a vote already in progress).
        table = ChipEngine.resolveVotes(
            table.copy(offlineIds = table.offlineIds + playerId, log = table.log + "$name lost connection.")
        )
        publish()
    }

    // ------------------------------------------------------------ joining

    private fun handleJoin(peerId: String, req: JoinRequest) {
        val existing = table.players.firstOrNull { it.id == req.playerId }
        if (existing != null) {
            // Same phone coming back (screen locked, out of range, ...): re-seat it, don't duplicate it.
            peerToPlayer.entries.removeAll { it.value == existing.id }
            peerToPlayer[peerId] = existing.id
            table = table.copy(offlineIds = table.offlineIds - existing.id, log = table.log + "${existing.name} reconnected.")
            transport.send(peerId, JoinAccepted(existing.id))
            transport.send(peerId, StateUpdate(snapshot()))   // direct copy: don't rely on the broadcast reaching a brand-new link
            publish()
            return
        }
        if (table.stage != GameStage.LOBBY && table.stage != GameStage.HAND_COMPLETE) {
            transport.send(peerId, JoinRejected("A hand is in progress. Try again when it ends."))
            return
        }
        if (table.players.size >= maxPlayers) {
            transport.send(peerId, JoinRejected("The table is full."))
            return
        }
        val player = Player(
            id = req.playerId,
            name = uniqueName(req.name.ifBlank { "Player" }),
            avatar = req.avatar.ifBlank { "♠️" },
            chipStack = table.config.startingChips,
            isHost = false
        )
        table = table.copy(players = table.players + player, log = table.log + "${player.name} joined the table.")
        undoStack.clear() // membership changed; old snapshots no longer match the seats
        peerToPlayer[peerId] = player.id
        transport.send(peerId, JoinAccepted(player.id))
        transport.send(peerId, StateUpdate(snapshot()))       // direct copy: don't rely on the broadcast reaching a brand-new link
        publish()
    }

    private fun uniqueName(base: String): String {
        var candidate = base
        var n = 2
        while (table.players.any { it.name.equals(candidate, ignoreCase = true) }) {
            candidate = "$base ($n)"
            n++
        }
        return candidate
    }

    // ------------------------------------------------------------ requests

    private fun handle(from: String, message: GameMessage, reject: (String) -> Unit, reply: (GameMessage) -> Unit) {
        val isHost = from == hostId
        when (message) {
            is ActionRequest -> {
                val current = table.currentPlayer
                val allowed = current != null &&
                    (current.id == from || (isHost && current.id in table.offlineIds))
                if (table.isBettingStage && !allowed) {
                    reject("It's not your turn.")
                } else {
                    commit(ChipEngine.applyAction(table, message.action, message.amount), reject)
                }
            }
            is VoteWinnersRequest -> commit(ChipEngine.voteWinners(table, from, message.winnerIds), reject)
            is AwardPotRequest, is AwardAllRequest -> reject(VOTE_ONLY)
            StartGameRequest ->
                if (isHost) commit(ChipEngine.startHand(table, rotateDealer = table.handNumber > 0), reject) else reject(HOST_ONLY)
            ForceShowdownRequest ->
                if (isHost) commit(ChipEngine.forceShowdown(table), reject) else reject(HOST_ONLY)
            NextHandRequest ->
                if (isHost) commit(ChipEngine.nextHand(table), reject) else reject(HOST_ONLY)
            is RebuyRequest ->
                if (isHost || from == message.playerId) commit(ChipEngine.rebuy(table, message.playerId), reject)
                else reject("You can only rebuy for yourself.")
            PlayOnRequest -> commit(ChipEngine.playOn(table, from), reject)
            CashOutRequest ->
                if (isHost) reject("The host cashes out by leaving the table.") else cashOutGuest(from, reject, reply)
            UndoRequest ->
                if (!isHost) reject(HOST_ONLY) else undo(reject)
            else -> reject("Unexpected message.")
        }
    }

    private fun commit(result: EngineResult, reject: (String) -> Unit) {
        when (result) {
            is EngineResult.Ok -> {
                undoStack.addLast(table)
                if (undoStack.size > 50) undoStack.removeFirst()
                table = result.state
                publish()
            }
            is EngineResult.Error -> reject(result.message)
        }
    }

    /** Removes a guest's seat and sends them their receipt. */
    private fun cashOutGuest(playerId: String, reject: (String) -> Unit, reply: (GameMessage) -> Unit) {
        val chips = table.players.firstOrNull { it.id == playerId }?.chipStack ?: 0
        val cents = CashOut.cents(chips, table.config)
        when (val result = ChipEngine.cashOut(table, playerId)) {
            is EngineResult.Ok -> {
                undoStack.clear() // seats changed; old snapshots no longer match
                table = result.state
                peerToPlayer.entries.removeAll { it.value == playerId }
                publish()
                reply(CashedOut(cents))
            }
            is EngineResult.Error -> reject(result.message)
        }
    }

    private fun undo(reject: (String) -> Unit) {
        val previous = undoStack.removeLastOrNull()
        if (previous == null) {
            reject("Nothing to undo.")
            return
        }
        table = previous
        publish()
    }

    private fun snapshot(): TableState = snapshotOf(table)

    private fun publish() {
        transport.broadcast(StateUpdate(snapshot()))
        onState(table)
    }
}
