package com.example.chipr.engine

import com.example.chipr.model.GameConfig

/**
 * Turns chips into real money for the "Cash out" button.
 *
 * One starting stack is worth one buy-in, so with a $100 buy-in and 1000 starting chips every chip is
 * worth 10 cents. A rebuy adds one more starting stack (and one more buy-in), so the money always adds up.
 */
object CashOut {

    /** Value of [chips] in cents, rounded to the nearest cent. */
    fun cents(chips: Int, config: GameConfig): Long {
        if (chips <= 0 || config.startingChips <= 0 || config.buyInAmount <= 0) return 0L
        val numerator = chips.toLong() * config.buyInAmount * 100
        return (numerator + config.startingChips / 2) / config.startingChips
    }

    /** 10000 -> "$100", 10050 -> "$100.50", 0 -> "$0". */
    fun format(cents: Long): String {
        val dollars = cents / 100
        val rest = cents % 100
        return if (rest == 0L) "$$dollars" else "$$dollars.${rest.toString().padStart(2, '0')}"
    }

    /** Text for the button, e.g. "Cash out $400". */
    fun buttonLabel(chips: Int, config: GameConfig): String = "Cash out ${format(cents(chips, config))}"
}
