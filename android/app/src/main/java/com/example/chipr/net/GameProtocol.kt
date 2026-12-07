package com.example.chipr.net

import com.example.chipr.engine.TableState
import com.example.chipr.model.PlayerActionType
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
sealed interface GameMessage

@Serializable
@SerialName("join")
data class JoinRequest(val playerId: String, val name: String, val avatar: String) : GameMessage

@Serializable
@SerialName("action")
data class ActionRequest(val action: PlayerActionType, val amount: Int = 0) : GameMessage

@Serializable
@SerialName("vote")
data class VoteWinnersRequest(val winnerIds: List<String>) : GameMessage

@Serializable
@SerialName("award")
data class AwardPotRequest(val potIndex: Int, val winnerIds: List<String>) : GameMessage

@Serializable
@SerialName("award_all")
data class AwardAllRequest(val winnerIds: List<String>) : GameMessage

@Serializable
@SerialName("start")
data object StartGameRequest : GameMessage

@Serializable
@SerialName("showdown")
data object ForceShowdownRequest : GameMessage

@Serializable
@SerialName("next_hand")
data object NextHandRequest : GameMessage

@Serializable
@SerialName("rebuy")
data class RebuyRequest(val playerId: String) : GameMessage

@Serializable
@SerialName("undo")
data object UndoRequest : GameMessage

@Serializable
@SerialName("play_on")
data object PlayOnRequest : GameMessage

@Serializable
@SerialName("cash_out")
data object CashOutRequest : GameMessage

@Serializable
@SerialName("cashed_out")
data class CashedOut(val cents: Long) : GameMessage

@Serializable
@SerialName("join_ok")
data class JoinAccepted(val playerId: String) : GameMessage

@Serializable
@SerialName("join_no")
data class JoinRejected(val reason: String) : GameMessage

@Serializable
@SerialName("state")
data class StateUpdate(val table: TableState) : GameMessage

@Serializable
@SerialName("rejected")
data class RequestRejected(val message: String) : GameMessage
