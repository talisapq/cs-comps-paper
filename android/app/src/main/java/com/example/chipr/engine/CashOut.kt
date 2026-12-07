package com.example.chipr.engine

import com.example.chipr.model.GameConfig

object CashOut {
    fun cents(chips: Int, config: GameConfig): Long {
        if (chips <= 0 || config.startingChips <= 0 || config.buyInAmount <= 0) return 0L
        val numerator = chips.toLong() * config.buyInAmount * 100
        return (numerator + config.startingChips / 2) / config.startingChips
    }

    fun format(cents: Long): String {
        val dollars = cents / 100
        val rest = cents % 100
        return if (rest == 0L) "$$dollars" else "$$dollars.${rest.toString().padStart(2, '0')}"
    }

    fun buttonLabel(chips: Int, config: GameConfig): String = "Cash out ${format(cents(chips, config))}"
}
