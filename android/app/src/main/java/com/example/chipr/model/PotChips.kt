package com.example.chipr.model

private val CHIP_VALUES = listOf(100_000, 50_000, 10_000, 5_000, 1_000, 500, 100, 25, 5, 1)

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
