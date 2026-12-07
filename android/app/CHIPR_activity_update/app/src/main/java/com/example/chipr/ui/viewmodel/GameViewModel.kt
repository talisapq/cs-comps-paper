package com.example.chipr.ui.viewmodel

import androidx.lifecycle.ViewModel
import com.example.chipr.engine.CashOut
import com.example.chipr.engine.ChipEngine
import com.example.chipr.engine.mergeActivityLog
import com.example.chipr.engine.Pot
import com.example.chipr.engine.TableState
import com.example.chipr.model.GameConfig
import com.example.chipr.model.GameStage
import com.example.chipr.model.Player
import com.example.chipr.model.PlayerActionType
import com.example.chipr.model.PlayerRole
import com.example.chipr.model.PlayerStatus
import com.example.chipr.net.ActionRequest
import com.example.chipr.net.CashOutRequest
import com.example.chipr.net.ClientSession
import com.example.chipr.net.ForceShowdownRequest
import com.example.chipr.net.GameMessage
import com.example.chipr.net.HostSession
import com.example.chipr.net.HostTransport
import com.example.chipr.net.JoinRequest
import com.example.chipr.net.LocalHostTransport
import com.example.chipr.net.NetworkFactory
import com.example.chipr.net.NextHandRequest
import com.example.chipr.net.PlayOnRequest
import com.example.chipr.net.RebuyRequest
import com.example.chipr.net.StartGameRequest
import com.example.chipr.net.Transport
import com.example.chipr.net.UndoRequest
import com.example.chipr.net.VoteWinnersRequest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.UUID

/** Where this phone is in hosting / joining. */
enum class ConnectionStatus { IDLE, CONNECTING, CONNECTED, FAILED }

data class GameUiState(
    val gameCode: String = "",
    val config: GameConfig = GameConfig(),
    val playerName: String = "",
    val playerAvatar: String = "👑",
    val isHost: Boolean = false,
    val myPlayerId: String = "",                       // NEW: which seat is THIS phone
    val connection: ConnectionStatus = ConnectionStatus.IDLE, // NEW
    val players: List<Player> = emptyList(),
    val gameStage: GameStage = GameStage.LOBBY,
    val pot: Int = 0,
    val pots: List<Pot> = emptyList(),
    val currentBetToCall: Int = 0,
    val dealerIndex: Int = 0,
    val currentTurnIndex: Int = 0,
    val handHistory: List<String> = emptyList(),
    val errorMessage: String? = null,
    val winnerMessage: String? = null,
    val canUndo: Boolean = false,
    val minRaiseTo: Int = 0,
    val maxRaiseTo: Int = 0,
    val gameOver: Boolean = false,                    // NEW: one player has all the chips; time to choose
    val readyIds: Set<String> = emptySet(),           // NEW: players who picked "Play another hand"
    val cashedOutCents: Long? = null,                 // set when THIS phone has cashed out (shows the receipt)
    val votedIds: Set<String> = emptySet(),           // NEW: who has already voted on the pot (not WHAT they voted)
    val offlineIds: Set<String> = emptySet(),         // NEW: players whose phone is disconnected
    val voteNotice: String? = null,                   // NEW: "Votes didn't match..." until someone votes again
    val voteRound: Int = 0                            // NEW: changes whenever votes reset; use it to clear your selection
)

/**
 * One ViewModel per phone.
 *  - On the HOST phone it owns a HostSession (the real game) and advertises the table.
 *  - On a JOINING phone it owns a ClientSession that sends requests to the host and displays
 *    whatever table the host sends back.
 * The screens call the same functions either way.
 */
class GameViewModel : ViewModel() {

    /** Set once from MainActivity. If it is null the app runs without networking (unit tests). */
    var networkFactory: NetworkFactory? = null

    private val myPlayerId = "p_${UUID.randomUUID()}"
    private var host: HostSession? = null
    private var client: ClientSession? = null
    private var pendingClientTransport: Transport? = null
    private var lastJoin: Triple<String, String, String>? = null // code, name, avatar (for Reconnect)

    private val _uiState = MutableStateFlow(GameUiState(myPlayerId = myPlayerId))
    val uiState: StateFlow<GameUiState> = _uiState.asStateFlow()

    init {
        generateNewGameCode()
    }

    // ------------------------------------------------------------ showing a table

    private fun showTable(table: TableState, canUndo: Boolean) {
        val minRaise = ChipEngine.minRaiseTo(table)
        val maxRaise = table.currentPlayer?.let { ChipEngine.maxRaiseTo(table, it) } ?: 0
        _uiState.update {
            it.copy(
                config = table.config,
                players = table.players,
                gameStage = table.stage,
                pot = table.pot,
                pots = table.pots,
                currentBetToCall = table.currentBetToCall,
                dealerIndex = table.dealerIndex,
                currentTurnIndex = table.currentTurnIndex,
                handHistory = mergeActivityLog(it.handHistory, table.log, table.logOffset),
                winnerMessage = table.winnerMessage,
                canUndo = canUndo,
                minRaiseTo = minRaise,
                maxRaiseTo = maxRaise,
                gameOver = table.gameOver,
                readyIds = table.readyIds,
                votedIds = table.winnerVotes.keys,
                offlineIds = table.offlineIds,
                voteNotice = table.voteNotice,
                voteRound = table.voteRound
            )
        }
    }

    private fun isGameOver(): Boolean {
        val state = _uiState.value
        return state.gameStage == GameStage.HAND_COMPLETE && state.gameOver
    }

    private fun setError(message: String) = _uiState.update { it.copy(errorMessage = message) }

    private fun fail(message: String) =
        _uiState.update { it.copy(connection = ConnectionStatus.FAILED, errorMessage = message) }

    fun clearError() = _uiState.update { it.copy(errorMessage = null) }

    // ------------------------------------------------------------ host / join

    fun generateNewGameCode(): String {
        val code = (100000..999999).random().toString()
        _uiState.update { it.copy(gameCode = code) }
        return code
    }

    /** Starts a table and makes it discoverable under the game code. Returns the code. */
    fun hostGame(hostName: String, avatar: String, config: GameConfig): String {
        stopNetworking()
        val code = if (_uiState.value.gameCode.length == 6) _uiState.value.gameCode else generateNewGameCode()
        val name = hostName.ifBlank { "Dealer Dan" }
        val avatarOrDefault = avatar.ifBlank { "👑" }
        val me = Player(
            id = myPlayerId,
            name = name,
            avatar = avatarOrDefault,
            chipStack = config.startingChips,
            isHost = true,
            role = PlayerRole.DEALER,
            status = PlayerStatus.ACTIVE
        )
        val transport: HostTransport = networkFactory?.hostTransport() ?: LocalHostTransport()
        _uiState.update {
            it.copy(
                gameCode = code, config = config, playerName = name, playerAvatar = avatarOrDefault,
                isHost = true, connection = ConnectionStatus.CONNECTING, errorMessage = null,
                handHistory = emptyList()
            )
        }
        host = HostSession(
            transport = transport,
            hostPlayer = me,
            config = config,
            onState = { table -> showTable(table, host?.canUndo == true) },
            onError = { setError(it) }
        )
        transport.startAdvertising(code) { error ->
            if (error == null) _uiState.update { it.copy(connection = ConnectionStatus.CONNECTED) }
            else fail("Couldn't open the table: $error")
        }
        return code
    }

    /**
     * Looks for the table with this code and asks for a seat. Returns true if the search STARTED;
     * watch uiState.connection (CONNECTING -> CONNECTED or FAILED) to know how it went.
     */
    fun joinGame(gameCode: String, playerName: String, avatar: String): Boolean =
        beginJoin(gameCode, playerName, avatar, keepHistory = false)

    private fun beginJoin(gameCode: String, playerName: String, avatar: String, keepHistory: Boolean): Boolean {
        val code = gameCode.trim()
        if (code.length != 6 || !code.all { it.isDigit() }) {
            setError("Please enter the 6-digit game code.")
            return false
        }
        val name = playerName.ifBlank { "Player" }
        val avatarOrDefault = avatar.ifBlank { "♠️" }

        val factory = networkFactory
        if (factory == null) return joinLocally(name, avatarOrDefault)

        stopNetworking()
        lastJoin = Triple(code, name, avatarOrDefault)
        val transport = factory.clientTransport(name)
        pendingClientTransport = transport
        _uiState.update {
            it.copy(
                gameCode = code, playerName = name, playerAvatar = avatarOrDefault, isHost = false,
                connection = ConnectionStatus.CONNECTING, errorMessage = null,
                handHistory = if (keepHistory) it.handHistory else emptyList()
            )
        }
        transport.connect(code) { hostPeerId, error ->
            if (hostPeerId == null) {
                fail(error ?: "Couldn't find a table with code $code.")
                return@connect
            }
            val session = ClientSession(
                transport = transport,
                hostPeerId = hostPeerId,
                myPlayerId = myPlayerId,
                name = name,
                avatar = avatarOrDefault,
                onJoined = { _uiState.update { it.copy(connection = ConnectionStatus.CONNECTED, errorMessage = null) } },
                onJoinRejected = { reason ->
                    stopNetworking()
                    fail(reason)
                },
                onState = { table -> showTable(table, canUndo = false) },
                onRejected = { setError(it) },
                onCashedOut = { cents -> _uiState.update { it.copy(cashedOutCents = cents) } },
                onHostLost = {
                    // If the game is already over the host is just cashing out; keep the final screen, no scary message.
                    if (isGameOver()) _uiState.update { it.copy(connection = ConnectionStatus.FAILED) }
                    else fail("Lost connection to the host. Tap Reconnect.")
                }
            )
            client = session
            session.join()
        }
        return true
    }

    /** After a dropped connection: same phone, same seat, same chips. */
    fun reconnect() {
        val (code, name, avatar) = lastJoin ?: return
        beginJoin(code, name, avatar, keepHistory = true)   // same table: keep the history already on this phone
    }

    /** Local-only fallback (no networking): seats the player directly at this phone's own table. Used by unit tests. */
    private fun joinLocally(name: String, avatar: String): Boolean {
        val h = host
        if (h == null) {
            setError("Host a game first.")
            return false
        }
        val peer = "local_${UUID.randomUUID()}"
        h.onMessage(peer, JoinRequest("p_${UUID.randomUUID()}", name, avatar))
        h.onPeerDisconnected(peer) // no phone behind this seat: the host plays it
        return true
    }

    /** Leaves the table and stops all networking. */
    fun leaveGame() {
        stopNetworking()
        _uiState.value = GameUiState(myPlayerId = myPlayerId, gameCode = _uiState.value.gameCode)
    }

    private fun stopNetworking() {
        host?.close()
        client?.close()
        pendingClientTransport?.close()
        host = null
        client = null
        pendingClientTransport = null
    }

    override fun onCleared() {
        stopNetworking()
    }

    // ------------------------------------------------------------ game buttons (same on every phone)

    /** The host runs the request itself; everyone else sends it to the host. */
    private fun request(message: GameMessage) {
        val h = host
        if (h != null) {
            h.hostRequest(message)
            return
        }
        val c = client
        if (c != null) c.request(message) else setError("You're not connected to a table.")
    }

    fun startGame() = request(StartGameRequest)
    fun nextHand() = request(NextHandRequest)
    fun playerAction(actionType: PlayerActionType, amount: Int = 0) = request(ActionRequest(actionType, amount))
    /** Cast (or change) YOUR vote for who won the pot being decided. Several ids = split pot. */
    fun voteWinners(winnerIds: List<String>) = request(VoteWinnersRequest(winnerIds))

    // Old names, kept so existing screens still compile. They now just cast this phone's own vote.
    fun awardPot(potIndex: Int, winnerIds: List<String>) = voteWinners(winnerIds)
    fun awardAllEligible(winnerIds: List<String>) = voteWinners(winnerIds)
    fun forceShowdown() = request(ForceShowdownRequest)
    fun rebuy(playerId: String) = request(RebuyRequest(playerId))
    fun undo() = request(UndoRequest)

    /** After game over: stay for another hand. A busted player buys back in; the winner keeps their chips. */
    fun playOn() = request(PlayOnRequest)

    /**
     * After game over: take the chips' value and leave. [GameUiState.cashedOutCents] becomes non-null
     * when it's done (show a receipt, then call leaveGame() and go Home).
     */
    fun cashOut() {
        val state = _uiState.value
        if (!(state.gameStage == GameStage.HAND_COMPLETE && state.gameOver)) {
            setError("You can only cash out when the game is over.")
            return
        }
        val chips = state.players.firstOrNull { it.id == myPlayerId }?.chipStack ?: 0
        val myCents = CashOut.cents(chips, state.config)
        val c = client
        when {
            // Host: nothing to ask anyone. The receipt shows now; the table closes when the host taps Done.
            host != null -> _uiState.update { it.copy(cashedOutCents = myCents) }
            // Guest with a live connection: the host removes the seat and sends the receipt back.
            c != null && state.connection == ConnectionStatus.CONNECTED -> c.request(CashOutRequest)
            // Host already gone: use the last standings this phone saw.
            else -> _uiState.update { it.copy(cashedOutCents = myCents) }
        }
    }
}
