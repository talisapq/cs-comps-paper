package com.example.chipr.net

import com.example.chipr.engine.TableState
import com.example.chipr.model.PlayerActionType
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Everything two phones can say to each other. The host is the single source of truth. */
@Serializable
sealed interface GameMessage

// ---------------------------------------------------------------- phone -> host

@Serializable
@SerialName("join")
data class JoinRequest(val playerId: String, val name: String, val avatar: String) : GameMessage

/** Fold / check / call / raise / all-in. Only accepted from the player whose turn it is (or the host). */
@Serializable
@SerialName("action")
data class ActionRequest(val action: PlayerActionType, val amount: Int = 0) : GameMessage

/** One player's vote for who won the pot being decided. The pot is paid when every player's vote matches. */
@Serializable
@SerialName("vote")
data class VoteWinnersRequest(val winnerIds: List<String>) : GameMessage

/** No longer accepted by the host (winners are chosen by vote); kept so old messages still decode. */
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

/** After game over: "I'm staying for another hand" (busted players buy back in automatically). */
@Serializable
@SerialName("play_on")
data object PlayOnRequest : GameMessage

/** After game over: "I'm leaving with my chips". The host removes the seat and replies with [CashedOut]. */
@Serializable
@SerialName("cash_out")
data object CashOutRequest : GameMessage

// ---------------------------------------------------------------- host -> phone

/** The host's receipt for a [CashOutRequest]: how much the leaving player takes home, in cents. */
@Serializable
@SerialName("cashed_out")
data class CashedOut(val cents: Long) : GameMessage


@Serializable
@SerialName("join_ok")
data class JoinAccepted(val playerId: String) : GameMessage

@Serializable
@SerialName("join_no")
data class JoinRejected(val reason: String) : GameMessage

/** The full table after every change. Cards are physical, so there is no secret info to hide. */
@Serializable
@SerialName("state")
data class StateUpdate(val table: TableState) : GameMessage

@Serializable
@SerialName("rejected")
data class RequestRejected(val message: String) : GameMessage
