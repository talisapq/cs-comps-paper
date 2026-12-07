package com.example.chipr

import com.example.chipr.engine.CashOut
import com.example.chipr.model.GameConfig
import org.junit.Assert.*
import org.junit.Test

class CashOutTest {
    private val config = GameConfig(buyInAmount = 100, startingChips = 1000)

    @Test fun startingStackIsWorthOneBuyIn() {
        assertEquals("Cash out $100", CashOut.buttonLabel(1000, config))
    }

    @Test fun winnerOfAFourPlayerGameGetsEveryonesBuyIn() {
        assertEquals("Cash out $400", CashOut.buttonLabel(4000, config))
    }

    @Test fun bustedPlayerGetsNothing() {
        assertEquals("Cash out $0", CashOut.buttonLabel(0, config))
    }

    @Test fun centsAreShownOnlyWhenNeeded() {
        assertEquals("$100.50", CashOut.format(CashOut.cents(1005, config)))
        assertEquals("$0.10", CashOut.format(CashOut.cents(1, config)))
        assertEquals("$100", CashOut.format(CashOut.cents(1000, config)))
    }

    @Test fun rebuysKeepTheMoneyBalanced() {
        // 3 players, one rebuys once -> 4 buy-ins = $400 in the game. Final chips must add up to 4000.
        val chips = listOf(2500, 1500, 0)
        assertEquals(40000L, chips.sumOf { CashOut.cents(it, config) })
    }

    @Test fun oddConfigsDontCrash() {
        assertEquals(0L, CashOut.cents(500, GameConfig(buyInAmount = 100, startingChips = 0)))
        assertEquals(0L, CashOut.cents(-5, config))
        assertEquals(333L, CashOut.cents(1000, GameConfig(buyInAmount = 10, startingChips = 3000)))   // $3.33
    }
}
