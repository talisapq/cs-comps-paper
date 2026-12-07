package com.example.chipr.engine

import com.example.chipr.model.GameConfig
import com.example.chipr.model.GameStage
import com.example.chipr.model.Player
import com.example.chipr.model.PlayerActionType
import com.example.chipr.model.PlayerRole
import com.example.chipr.model.PlayerStatus
import kotlinx.serialization.Serializable

/**
 * CHIPR chip engine.
 *
 * Pure Kotlin (no Android imports). Every function takes a TableState and returns a NEW TableState,
 * so the ViewModel can keep a list of old states and implement "Undo" for free.
 *
 * The app never sees the real cards. Players deal physical cards, bet through the app, and when
 * betting ends the app asks "who won each pot?" and moves the chips.
 *
 * Chip conservation rule (covered by tests): sum(chipStack) + pot is constant during a game,
 * except when rebuy() is used.
 */

/** One pot (main or side). [eligibleIds] are the players still allowed to win it. */
@Serializable
data class Pot(
    val amount: Int,
    val eligibleIds: List<String>,
    val awarded: Boolean = false,
    val winnerIds: List<String> = emptyList()
)

@Serializable
data class TableState(
    val players: List<Player> = emptyList(),      // list order == seating order, clockwise
    val config: GameConfig = GameConfig(),
    val stage: GameStage = GameStage.LOBBY,
    val dealerIndex: Int = 0,
    val currentTurnIndex: Int = 0,
    val currentBetToCall: Int = 0,                // highest bet in the current round
    val lastRaiseSize: Int = 0,                   // used for minimum-raise calculation
    val actedIds: Set<String> = emptySet(),       // players who acted since the last full raise
    val pots: List<Pot> = emptyList(),            // filled when stage reaches SHOWDOWN
    val payouts: Map<String, Int> = emptyMap(),   // chips won this hand per player id
    val handNumber: Int = 0,
    val winnerMessage: String? = null,
    val log: List<String> = emptyList(),
    /** True from the moment one player has all the chips until the next hand starts. */
    val gameOver: Boolean = false,
    /** While [gameOver]: players who chose "Play another hand" (busted players have already bought back in). */
    val readyIds: Set<String> = emptySet(),
    /** Showdown voting: voter id -> the winner ids they picked for the pot currently being decided. */
    val winnerVotes: Map<String, List<String>> = emptyMap(),
    /** Set when all votes were in but did not match; shown until someone votes again. */
    val voteNotice: String? = null,
    /** Goes up every time votes are cleared (pot paid or mismatch) so screens can reset their selection. */
    val voteRound: Int = 0,
    /** Players whose phone is disconnected. They can't vote, and the host may act for them. */
    val offlineIds: Set<String> = emptySet(),
    /** Only set on copies sent to phones: how many earlier log lines were left out of [log]. */
    val logOffset: Int = 0
) {
    /** Total chips currently in the middle (live bets + pots that have not been paid out yet). */
    val pot: Int
        get() = players.sumOf { it.totalContributed } + pots.filter { !it.awarded }.sumOf { it.amount }

    val currentPlayer: Player? get() = players.getOrNull(currentTurnIndex)
    val isBettingStage: Boolean
        get() = stage == GameStage.PRE_FLOP || stage == GameStage.FLOP ||
                stage == GameStage.TURN || stage == GameStage.RIVER

    /** Pots still waiting for you to pick a winner. */
    val pendingPotIndices: List<Int> get() = pots.indices.filter { !pots[it].awarded }
}

sealed interface EngineResult {
    data class Ok(val state: TableState) : EngineResult
    data class Error(val message: String) : EngineResult
}

private fun ok(s: TableState): EngineResult = EngineResult.Ok(s)
private fun err(m: String): EngineResult = EngineResult.Error(m)

object ChipEngine {

    // ---------------------------------------------------------------- helpers

    private fun canAct(p: Player) = p.status == PlayerStatus.ACTIVE
    private fun inHand(p: Player) = p.status == PlayerStatus.ACTIVE || p.status == PlayerStatus.ALL_IN

    private fun stageLabel(s: GameStage) = when (s) {
        GameStage.FLOP -> "Flop"
        GameStage.TURN -> "Turn"
        GameStage.RIVER -> "River"
        else -> s.name
    }

    /** Next seat after [from] (clockwise) that satisfies [pred], or null. */
    private fun nextSeat(players: List<Player>, from: Int, pred: (Player) -> Boolean): Int? {
        val n = players.size
        for (step in 1..n) {
            val i = (from + step) % n
            if (pred(players[i])) return i
        }
        return null
    }

    /** Does this player still owe the table a decision in the current betting round? */
    private fun needsToAct(s: TableState, p: Player): Boolean {
        if (!canAct(p)) return false
        if (p.currentBet < s.currentBetToCall) return true
        if (p.id in s.actedIds) return false
        // Bet is matched but the player hasn't acted yet (e.g. big-blind option / first check).
        // Only matters if someone else could still respond.
        return s.players.any { it.id != p.id && canAct(it) }
    }

    private fun nextToAct(s: TableState, from: Int): Int? = nextSeat(s.players, from) { needsToAct(s, it) }

    // ---------------------------------------------------------------- starting a hand

    /** Index of the next seat (after [from]) that still has chips. */
    fun nextDealerIndex(players: List<Player>, from: Int): Int =
        nextSeat(players, from) { it.chipStack > 0 } ?: from

    fun fundedPlayerCount(s: TableState) = s.players.count { it.chipStack > 0 }

    /** True when only one player still has chips. */
    fun isGameOver(s: TableState) = s.players.isNotEmpty() && fundedPlayerCount(s) <= 1

    /**
     * Starts a hand: rotates the dealer button (unless [rotateDealer] is false, used for the very
     * first hand), posts antes and blinds, and sets whose turn it is.
     */
    fun startHand(s: TableState, rotateDealer: Boolean = true): EngineResult {
        if (s.stage != GameStage.LOBBY && s.stage != GameStage.HAND_COMPLETE) {
            return err("Finish the current hand first.")
        }
        if (s.players.count { it.chipStack > 0 } < 2) {
            return err("At least 2 players with chips are needed.")
        }

        // Reset everyone for the new hand; busted players sit out.
        var players = s.players.map {
            it.copy(
                currentBet = 0,
                totalContributed = 0,
                role = PlayerRole.NONE,
                holeCards = emptyList(),
                status = if (it.chipStack > 0) PlayerStatus.ACTIVE else PlayerStatus.OUT
            )
        }

        // Dealer button: first hand uses the existing index (if it has chips), later hands move it.
        val dealer = when {
            rotateDealer -> nextDealerIndex(players, s.dealerIndex)
            players.getOrNull(s.dealerIndex)?.let { it.chipStack > 0 } == true -> s.dealerIndex
            else -> nextDealerIndex(players, s.dealerIndex)
        }

        val funded = players.count { it.status == PlayerStatus.ACTIVE }
        val headsUp = funded == 2
        val sb: Int
        val bb: Int
        if (headsUp) {
            // Heads-up rule: the dealer posts the small blind and acts first before the flop.
            sb = dealer
            bb = nextSeat(players, dealer) { it.status == PlayerStatus.ACTIVE }!!
        } else {
            sb = nextSeat(players, dealer) { it.status == PlayerStatus.ACTIVE }!!
            bb = nextSeat(players, sb) { it.status == PlayerStatus.ACTIVE }!!
        }

        val mutable = players.toMutableList()
        val log = mutableListOf("— Hand #${s.handNumber + 1} —")

        fun post(index: Int, amount: Int, asBlind: Boolean): Int {
            val p = mutable[index]
            val paid = minOf(p.chipStack, amount)
            val newStack = p.chipStack - paid
            mutable[index] = p.copy(
                chipStack = newStack,
                currentBet = p.currentBet + if (asBlind) paid else 0, // antes are dead money, not a bet
                totalContributed = p.totalContributed + paid,
                status = if (newStack == 0) PlayerStatus.ALL_IN else p.status
            )
            return paid
        }

        if (s.config.anteEnabled && s.config.anteAmount > 0) {
            for (i in mutable.indices) if (mutable[i].status == PlayerStatus.ACTIVE) post(i, s.config.anteAmount, false)
            log += "Everyone posts an ante of ${s.config.anteAmount}."
        }
        val sbPaid = post(sb, s.config.smallBlind, true)
        val bbPaid = post(bb, s.config.bigBlind, true)
        log += "${mutable[sb].name} posts small blind $sbPaid; ${mutable[bb].name} posts big blind $bbPaid."

        mutable[dealer] = mutable[dealer].copy(role = PlayerRole.DEALER)
        if (!headsUp) mutable[sb] = mutable[sb].copy(role = PlayerRole.SMALL_BLIND)
        mutable[bb] = mutable[bb].copy(role = PlayerRole.BIG_BLIND)
        players = mutable

        var state = s.copy(
            players = players,
            stage = GameStage.PRE_FLOP,
            dealerIndex = dealer,
            currentBetToCall = s.config.bigBlind,
            lastRaiseSize = s.config.bigBlind,
            actedIds = emptySet(),
            pots = emptyList(),
            payouts = emptyMap(),
            handNumber = s.handNumber + 1,
            winnerMessage = null,
            gameOver = false,
            readyIds = emptySet(),
            log = s.log + log
        )

        val first = nextToAct(state, bb)
        state = if (first == null) closeBettingRound(state) else state.copy(currentTurnIndex = first)
        return ok(state)
    }

    // ---------------------------------------------------------------- player actions

    /**
     * Applies one betting action for whoever's turn it is.
     *
     * [amount] is only used for BET / RAISE and means "bet/raise TO this total for the round"
     * (same meaning as the raise slider in your table screen). BET and RAISE are interchangeable:
     * the engine decides which one it is. ALL_IN ignores [amount].
     */
    fun applyAction(s: TableState, action: PlayerActionType, amount: Int = 0): EngineResult {
        if (!s.isBettingStage) return err("No betting is open right now.")
        val idx = s.currentTurnIndex
        val p = s.players.getOrNull(idx) ?: return err("No player to act.")
        if (!canAct(p)) return err("${p.name} cannot act.")

        val toCall = s.currentBetToCall - p.currentBet     // chips needed to match
        val maxTotal = p.currentBet + p.chipStack          // all-in "raise to" level

        return when (action) {
            PlayerActionType.FOLD -> {
                val players = s.players.toMutableList()
                players[idx] = p.copy(status = PlayerStatus.FOLDED)
                afterAction(s.copy(players = players, log = s.log + "${p.name}: Fold"), idx)
            }

            PlayerActionType.CHECK -> {
                if (toCall > 0) return err("You can't check — there is a bet of $toCall to call.")
                afterAction(s.copy(actedIds = s.actedIds + p.id, log = s.log + "${p.name}: Check"), idx)
            }

            PlayerActionType.CALL -> {
                if (toCall <= 0) return err("Nothing to call — you can check.")
                callFor(s, idx)
            }

            PlayerActionType.ALL_IN ->
                if (maxTotal <= s.currentBetToCall) callFor(s, idx) else raiseTo(s, idx, maxTotal)

            PlayerActionType.BET, PlayerActionType.RAISE -> {
                if (maxTotal <= s.currentBetToCall) return callFor(s, idx) // can only call (all-in)
                val target = minOf(amount, maxTotal)                        // clamp slider overshoot to all-in
                val minTotal = minOf(minRaiseTo(s), maxTotal)
                val maxAllowed = minOf(maxRaiseTo(s, p), maxTotal)
                when {
                    target < minTotal ->
                        err("Minimum ${if (s.currentBetToCall == 0) "bet" else "raise"} is $minTotal.")
                    target > maxAllowed ->
                        err("Maximum ${if (s.currentBetToCall == 0) "bet" else "raise"} is $maxAllowed.")
                    else -> raiseTo(s, idx, target)
                }
            }
        }
    }

    /** Smallest legal "raise to" total (or opening bet) for the current round. */
    fun minRaiseTo(s: TableState): Int =
        if (s.currentBetToCall == 0) s.config.bigBlind else s.currentBetToCall + s.lastRaiseSize

    /** Largest legal "raise to" total for [p]. Only "Pot Limit" is restricted; everything else is no-limit. */
    fun maxRaiseTo(s: TableState, p: Player): Int {
        val allIn = p.currentBet + p.chipStack
        if (s.config.bettingLimit != "Pot Limit") return allIn
        val toCall = s.currentBetToCall - p.currentBet
        return minOf(allIn, s.currentBetToCall + s.pot + toCall)
    }

    private fun callFor(s: TableState, idx: Int): EngineResult {
        val p = s.players[idx]
        val pay = minOf(p.chipStack, s.currentBetToCall - p.currentBet)
        val newStack = p.chipStack - pay
        val players = s.players.toMutableList()
        players[idx] = p.copy(
            chipStack = newStack,
            currentBet = p.currentBet + pay,
            totalContributed = p.totalContributed + pay,
            status = if (newStack == 0) PlayerStatus.ALL_IN else p.status
        )
        val text = if (newStack == 0) "${p.name}: Call $pay (All-In)" else "${p.name}: Call $$pay"
        return afterAction(s.copy(players = players, actedIds = s.actedIds + p.id, log = s.log + text), idx)
    }

    private fun raiseTo(s: TableState, idx: Int, target: Int): EngineResult {
        val p = s.players[idx]
        val add = target - p.currentBet
        val newStack = p.chipStack - add
        val raiseSize = target - s.currentBetToCall
        val isFullRaise = raiseSize >= s.lastRaiseSize
        val verb = if (s.currentBetToCall == 0) "Bet" else "Raise to"
        val players = s.players.toMutableList()
        players[idx] = p.copy(
            chipStack = newStack,
            currentBet = target,
            totalContributed = p.totalContributed + add,
            status = if (newStack == 0) PlayerStatus.ALL_IN else p.status
        )
        val text = "${p.name}: $verb $$target" + if (newStack == 0) " (All-In)" else ""
        return afterAction(
            s.copy(
                players = players,
                currentBetToCall = target,
                // A full raise re-opens the action for everybody; a short all-in does not reset anyone.
                lastRaiseSize = if (isFullRaise) raiseSize else s.lastRaiseSize,
                actedIds = if (isFullRaise) setOf(p.id) else s.actedIds + p.id,
                log = s.log + text
            ),
            idx
        )
    }

    /** After any action: end the hand if one player is left, else move the turn / close the round. */
    private fun afterAction(s: TableState, actedIdx: Int): EngineResult {
        if (s.players.count { inHand(it) } <= 1) {
            return ok(enterShowdown(s, "Everyone else folded."))
        }
        val next = nextToAct(s, actedIdx)
        return ok(if (next == null) closeBettingRound(s) else s.copy(currentTurnIndex = next))
    }

    // ---------------------------------------------------------------- rounds & showdown

    /** Bets are collected into the pot and the next street starts (or we go to showdown). */
    private fun closeBettingRound(s: TableState): TableState {
        val cleared = s.copy(
            players = s.players.map { it.copy(currentBet = 0) },
            currentBetToCall = 0,
            lastRaiseSize = s.config.bigBlind,
            actedIds = emptySet()
        )
        if (cleared.stage == GameStage.RIVER) return enterShowdown(cleared, "Betting is complete.")

        val next = when (cleared.stage) {
            GameStage.PRE_FLOP -> GameStage.FLOP
            GameStage.FLOP -> GameStage.TURN
            else -> GameStage.RIVER
        }
        // If nobody (or only one player) can still bet, no more betting happens: run out the board.
        if (cleared.players.count { canAct(it) } <= 1) {
            return enterShowdown(cleared, "All-in: deal the remaining community cards.")
        }
        val first = nextToAct(cleared.copy(stage = next), cleared.dealerIndex)!!
        return cleared.copy(
            stage = next,
            currentTurnIndex = first,
            log = cleared.log + "Deal the ${stageLabel(next)}."
        )
    }

    /** Host override: stop betting and go straight to picking winners (e.g. everyone agreed to show cards). */
    fun forceShowdown(s: TableState): EngineResult {
        if (!s.isBettingStage) return err("There is no hand in progress.")
        return ok(enterShowdown(s, "Showdown called."))
    }

    /**
     * Builds main/side pots from what each player put in, refunds/auto-awards pots that only one
     * player is eligible for, and moves to SHOWDOWN (or HAND_COMPLETE if nothing is left to decide).
     */
    private fun enterShowdown(s: TableState, reason: String): TableState {
        val pots = buildPots(s.players)
        val cleared = s.players.map { it.copy(currentBet = 0, totalContributed = 0) }
        var state = s.copy(
            players = cleared,
            pots = pots,
            stage = GameStage.SHOWDOWN,
            winnerVotes = emptyMap(),
            voteNotice = null,
            currentBetToCall = 0,
            actedIds = emptySet(),
            log = s.log + reason
        )
        // Pots with exactly one eligible player need no decision.
        for (i in pots.indices) {
            val only = pots[i].eligibleIds.singleOrNull() ?: continue
            state = payPot(state, i, listOf(only))
        }
        return finishIfAllAwarded(state)
    }

    /**
     * Side-pot maths. Every distinct contribution level of a live player creates a layer; folded
     * players' chips stay in the layers they reached but they can't win them.
     */
    fun buildPots(players: List<Player>): List<Pot> {
        val live = players.filter { inHand(it) }
        val levels = live.map { it.totalContributed }.filter { it > 0 }.distinct().sorted()
        val pots = mutableListOf<Pot>()
        var prev = 0
        for (level in levels) {
            val amount = players.sumOf { minOf(it.totalContributed, level) - minOf(it.totalContributed, prev) }
            val eligible = live.filter { it.totalContributed >= level }.map { it.id }
            if (amount > 0) pots += Pot(amount, eligible)
            prev = level
        }
        // Dead chips above the highest live level (rare) go into the last pot.
        val leftover = players.sumOf { maxOf(0, it.totalContributed - prev) }
        if (leftover > 0 && pots.isNotEmpty()) {
            val last = pots.removeAt(pots.lastIndex)
            pots += last.copy(amount = last.amount + leftover)
        }
        return pots
    }

    /**
     * THE "WHO WON?" BUTTON. Pays pot [potIndex] to [winnerIds]. Pick several winners for a split pot.
     * Odd leftover chips go to the winner closest to the left of the dealer.
     */
    fun awardPot(s: TableState, potIndex: Int, winnerIds: List<String>): EngineResult {
        if (s.stage != GameStage.SHOWDOWN) return err("There is nothing to award right now.")
        val pot = s.pots.getOrNull(potIndex) ?: return err("That pot doesn't exist.")
        if (pot.awarded) return err("That pot was already awarded.")
        val winners = winnerIds.distinct()
        if (winners.isEmpty()) return err("Pick at least one winner.")
        if (winners.any { it !in pot.eligibleIds }) return err("One of those players isn't eligible for this pot.")
        return ok(finishIfAllAwarded(payPot(s, potIndex, winners)))
    }

    // ---------------------------------------------------------------- winner voting

    /** Everyone who was dealt into the hand and is still connected has to agree on the winner. */
    fun requiredVoters(s: TableState): List<Player> =
        s.players.filter { it.status != PlayerStatus.OUT && it.id !in s.offlineIds }

    /**
     * THE "WHO WON?" VOTE. Each player picks the winner(s) of the pot being decided (several = split pot).
     * Voting again replaces your earlier vote. When every required voter has voted:
     *  - all votes identical -> the pot is paid and the game moves on
     *  - otherwise -> votes are cleared, everyone is told what was picked, and must vote again.
     */
    fun voteWinners(s: TableState, voterId: String, winnerIds: List<String>): EngineResult {
        if (s.stage != GameStage.SHOWDOWN) return err("There's nothing to vote on right now.")
        val potIndex = s.pendingPotIndices.firstOrNull() ?: return err("There's nothing to vote on right now.")
        val voter = s.players.firstOrNull { it.id == voterId } ?: return err("Unknown player.")
        if (voter.status == PlayerStatus.OUT) return err("Only players in this hand can vote.")
        val winners = winnerIds.distinct()
        if (winners.isEmpty()) return err("Pick at least one winner.")
        val pot = s.pots[potIndex]
        if (winners.any { it !in pot.eligibleIds }) return err("One of those players isn't eligible for this pot.")
        val withVote = s.copy(winnerVotes = s.winnerVotes + (voterId to winners.sorted()), voteNotice = null)
        return ok(resolveVotes(withVote))
    }

    /** Pays the pot (or resets the votes) if every required voter has voted. Safe to call any time. */
    fun resolveVotes(s: TableState): TableState {
        if (s.stage != GameStage.SHOWDOWN) return s
        val potIndex = s.pendingPotIndices.firstOrNull() ?: return s
        val required = requiredVoters(s)
        if (required.isEmpty() || required.any { it.id !in s.winnerVotes }) return s

        val ballots = required.map { s.winnerVotes.getValue(it.id).toSet() }.distinct()
        if (ballots.size == 1) {
            return finishIfAllAwarded(payPot(s, potIndex, ballots.first().toList()))
        }
        fun names(ids: Collection<String>) = ids.joinToString(" & ") { id -> s.players.firstOrNull { it.id == id }?.name ?: id }
        val summary = required.joinToString("; ") { "${it.name}: ${names(s.winnerVotes.getValue(it.id))}" }
        val notice = "Votes didn't match ($summary). Everyone vote again."
        return s.copy(
            winnerVotes = emptyMap(),
            voteNotice = notice,
            voteRound = s.voteRound + 1,
            log = s.log + notice
        )
    }

    /**
     * Convenience for the common case: one set of winners takes every pot they're eligible for.
     * Pots none of them are eligible for stay pending so the UI can ask again.
     */
    fun awardAllEligible(s: TableState, winnerIds: List<String>): EngineResult {
        if (s.stage != GameStage.SHOWDOWN) return err("There is nothing to award right now.")
        if (winnerIds.isEmpty()) return err("Pick at least one winner.")
        var state = s
        var paidAny = false
        for (i in s.pendingPotIndices) {
            val w = winnerIds.filter { it in s.pots[i].eligibleIds }
            if (w.isNotEmpty()) {
                state = payPot(state, i, w)
                paidAny = true
            }
        }
        if (!paidAny) return err("None of those players can win the pending pot(s).")
        return ok(finishIfAllAwarded(state))
    }

    private fun payPot(s: TableState, potIndex: Int, winnerIds: List<String>): TableState {
        val pot = s.pots[potIndex]
        val share = pot.amount / winnerIds.size
        var remainder = pot.amount % winnerIds.size

        // Odd chips: seat order starting left of the dealer.
        val n = s.players.size
        val ordered = (1..n).map { (s.dealerIndex + it) % n }
            .map { s.players[it] }
            .filter { it.id in winnerIds }

        val won = mutableMapOf<String, Int>()
        for (p in ordered) {
            val extra = if (remainder > 0) 1 else 0
            remainder -= extra
            won[p.id] = share + extra
        }
        val players = s.players.map { p -> won[p.id]?.let { p.copy(chipStack = p.chipStack + it) } ?: p }
        val payouts = s.payouts.toMutableMap().also { m -> won.forEach { (id, v) -> m[id] = (m[id] ?: 0) + v } }
        val pots = s.pots.toMutableList().also { it[potIndex] = pot.copy(awarded = true, winnerIds = winnerIds) }

        val label = potLabel(s.pots, potIndex)
        val names = ordered.joinToString(" & ") { it.name }
        val line = if (winnerIds.size == 1) "$names wins $label (${pot.amount})."
        else "$names split $label (${pot.amount})."
        return s.copy(
            players = players,
            payouts = payouts,
            pots = pots,
            winnerVotes = emptyMap(),
            voteNotice = null,
            voteRound = s.voteRound + 1,
            log = s.log + line
        )
    }

    fun potLabel(pots: List<Pot>, index: Int): String =
        if (index == 0) "the main pot" else "side pot $index"

    private fun finishIfAllAwarded(s: TableState): TableState {
        if (s.stage != GameStage.SHOWDOWN || s.pots.any { !it.awarded }) return s
        val summary = s.players.filter { (s.payouts[it.id] ?: 0) > 0 }
            .joinToString(" · ") { "${it.name} wins ${s.payouts[it.id]}" }
        val over = s.players.count { it.chipStack > 0 } <= 1
        return s.copy(
            stage = GameStage.HAND_COMPLETE,
            winnerMessage = "🏆 $summary",
            gameOver = over,
            readyIds = emptySet(),
            log = s.log + "Hand complete." + if (over) listOf("Game over: cash out or play another hand.") else emptyList()
        )
    }

    // ---------------------------------------------------------------- between hands

    /**
     * Moves everything to the next hand: rotates dealer + blinds, posts blinds, sets first turn.
     * After a game-over, every player still at the table must first choose [playOn] or [cashOut].
     */
    fun nextHand(s: TableState): EngineResult {
        if (s.stage != GameStage.HAND_COMPLETE) return err("Finish the current hand first.")
        if (s.gameOver) {
            val waiting = s.players.filter { it.id !in s.readyIds }
            if (waiting.isNotEmpty()) {
                return err("Game over: waiting for ${waiting.joinToString { it.name }} to cash out or play another hand.")
            }
            if (fundedPlayerCount(s) < 2) return err("Game over: at least 2 players need chips to play another hand.")
            return startHand(s, rotateDealer = true)
        }
        if (isGameOver(s)) {
            val champ = s.players.firstOrNull { it.chipStack > 0 }
            return err("Game over${champ?.let { " — ${it.name} has all the chips" } ?: ""}.")
        }
        return startHand(s, rotateDealer = true)
    }

    /**
     * "Play another hand" after the game is over. The winner keeps their whole stack (winnings carry over);
     * a busted player buys back in for one more starting stack.
     */
    fun playOn(s: TableState, playerId: String): EngineResult {
        if (s.stage != GameStage.HAND_COMPLETE || !s.gameOver) return err("There's no game-over choice to make right now.")
        val i = s.players.indexOfFirst { it.id == playerId }
        if (i < 0) return err("Unknown player.")
        if (playerId in s.readyIds) return err("You're already in for the next hand.")
        val players = s.players.toMutableList()
        val p = players[i]
        val line = if (p.chipStack <= 0) {
            players[i] = p.copy(chipStack = s.config.startingChips, status = PlayerStatus.ACTIVE)
            "${p.name} buys back in for ${s.config.startingChips} and plays another hand."
        } else {
            "${p.name} plays another hand with ${p.chipStack}."
        }
        return ok(s.copy(players = players, readyIds = s.readyIds + playerId, log = s.log + line))
    }

    /**
     * "Cash out": the player leaves the table between hands and takes their chips' value (see [CashOut]).
     * Their seat is removed and the dealer button stays fair for the others. If that leaves fewer than two
     * players with chips, the game is over for whoever is left.
     */
    fun cashOut(s: TableState, playerId: String): EngineResult {
        if (s.stage != GameStage.HAND_COMPLETE) return err("You can only cash out between hands.")
        val i = s.players.indexOfFirst { it.id == playerId }
        if (i < 0) return err("Unknown player.")
        val leaving = s.players[i]
        val players = s.players.toMutableList().also { it.removeAt(i) }
        // dealerIndex points at the previous dealer; keep it pointing at the same seat (or the one before it).
        val dealer = when {
            players.isEmpty() -> 0
            i < s.dealerIndex -> s.dealerIndex - 1
            i == s.dealerIndex -> (i - 1 + players.size) % players.size
            else -> s.dealerIndex
        }
        val amount = CashOut.format(CashOut.cents(leaving.chipStack, s.config))
        val nowOver = s.gameOver || (players.isNotEmpty() && players.count { it.chipStack > 0 } <= 1)
        val lines = buildList {
            add("${leaving.name} cashed out $amount.")
            if (nowOver && !s.gameOver) add("Game over: not enough players with chips to keep playing.")
        }
        return ok(
            s.copy(
                players = players,
                dealerIndex = dealer,
                readyIds = s.readyIds - playerId,
                gameOver = nowOver,
                log = s.log + lines
            )
        )
    }

    /** Busted (or any) player buys back in. Only allowed between hands. */
    fun rebuy(s: TableState, playerId: String): EngineResult {
        if (s.stage != GameStage.LOBBY && s.stage != GameStage.HAND_COMPLETE) {
            return err("You can only rebuy between hands.")
        }
        val i = s.players.indexOfFirst { it.id == playerId }
        if (i < 0) return err("Unknown player.")
        val players = s.players.toMutableList()
        val p = players[i]
        players[i] = p.copy(chipStack = p.chipStack + s.config.startingChips, status = PlayerStatus.ACTIVE)
        return ok(s.copy(players = players, log = s.log + "${p.name} rebuys for ${s.config.startingChips}."))
    }
}
