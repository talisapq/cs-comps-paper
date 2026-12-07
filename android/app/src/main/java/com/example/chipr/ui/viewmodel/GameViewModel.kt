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

enum class ConnectionStatus { IDLE, CONNECTING, CONNECTED, FAILED }

data class GameUiState(
    val gameCode: String = "",
    val config: GameConfig = GameConfig(),
    val playerName: String = "",
    val playerAvatar: String = "👑",
    val isHost: Boolean = false,
    val myPlayerId: String = "",
    val connection: ConnectionStatus = ConnectionStatus.IDLE,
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
    val gameOver: Boolean = false,
    val readyIds: Set<String> = emptySet(),
    val cashedOutCents: Long? = null,
    val votedIds: Set<String> = emptySet(),
    val offlineIds: Set<String> = emptySet(),
    val voteNotice: String? = null,
    val voteRound: Int = 0
)

class GameViewModel : ViewModel() {
    var networkFactory: NetworkFactory? = null

    private val myPlayerId = "p_${UUID.randomUUID()}"
    private var host: HostSession? = null
    private var client: ClientSession? = null
    private var pendingClientTransport: Transport? = null
    private var lastJoin: Triple<String, String, String>? = null

    private val _uiState = MutableStateFlow(GameUiState(myPlayerId = myPlayerId))
    val uiState: StateFlow<GameUiState> = _uiState.asStateFlow()

    init {
        generateNewGameCode()
    }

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

    fun generateNewGameCode(): String {
        val code = (100000..999999).random().toString()
        _uiState.update { it.copy(gameCode = code) }
        return code
    }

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
                    if (isGameOver()) _uiState.update { it.copy(connection = ConnectionStatus.FAILED) }
                    else fail("Lost connection to the host. Tap Reconnect.")
                }
            )
            client = session
            session.join()
        }
        return true
    }

    fun reconnect() {
        val (code, name, avatar) = lastJoin ?: return
        beginJoin(code, name, avatar, keepHistory = true)
    }

    private fun joinLocally(name: String, avatar: String): Boolean {
        val h = host
        if (h == null) {
            setError("Host a game first.")
            return false
        }
        val peer = "local_${UUID.randomUUID()}"
        h.onMessage(peer, JoinRequest("p_${UUID.randomUUID()}", name, avatar))
        h.onPeerDisconnected(peer)
        return true
    }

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
    fun voteWinners(winnerIds: List<String>) = request(VoteWinnersRequest(winnerIds))

    fun awardPot(potIndex: Int, winnerIds: List<String>) = voteWinners(winnerIds)
    fun awardAllEligible(winnerIds: List<String>) = voteWinners(winnerIds)
    fun forceShowdown() = request(ForceShowdownRequest)
    fun rebuy(playerId: String) = request(RebuyRequest(playerId))
    fun undo() = request(UndoRequest)

    fun playOn() = request(PlayOnRequest)

    fun cashOut() {
        val state = _uiState.value
        if (state.gameStage != GameStage.HAND_COMPLETE) {
            setError("You can only cash out between hands.")
            return
        }
        val chips = state.players.firstOrNull { it.id == myPlayerId }?.chipStack ?: 0
        val myCents = CashOut.cents(chips, state.config)
        val c = client
        when {
            host != null -> _uiState.update { it.copy(cashedOutCents = myCents) }
            c != null && state.connection == ConnectionStatus.CONNECTED -> c.request(CashOutRequest)
            else -> _uiState.update { it.copy(cashedOutCents = myCents) }
        }
    }
}
