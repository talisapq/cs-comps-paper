package com.example.chipr.model

/** Chip values from largest to smallest, like real casino chips. */
private val CHIP_VALUES = listOf(100_000, 50_000, 10_000, 5_000, 1_000, 500, 100, 25, 5, 1)

/**
 * The chips to draw in the middle of the table for a pot of [pot], biggest first.
 * Breaks the pot into real chip values, so the pile grows as the pot grows:
 *   pot 0 -> no chips, pot 5 -> [5], pot 32 -> [25, 5, 1, 1], pot 3000 -> [1000, 1000, 1000].
 * Never returns more than [maxChips] chips (for a huge pot it keeps the biggest ones).
 * When it isn't capped the chips add up to exactly the pot.
 */
fun potChips(pot: Int, maxChips: Int = 12): List<Int> {
    if (pot <= 0 || maxChips <= 0) return emptyList()
    var remaining = pot
    val chips = mutableListOf<Int>()
    for (value in CHIP_VALUES) {
        while (remaining >= value && chips.size < maxChips) {
            chips += value
            remaining -= value
        }
    }
    return chips
}
