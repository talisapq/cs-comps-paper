package com.example.chipr

import com.example.chipr.model.potChips
import org.junit.Assert.*
import org.junit.Test

class PotChipsTest {
    @Test fun emptyPotHasNoChips() {
        assertEquals(emptyList<Int>(), potChips(0))
        assertEquals(emptyList<Int>(), potChips(-5))
    }

    @Test fun smallPotsUseRealChipValues() {
        assertEquals(listOf(1), potChips(1))
        assertEquals(listOf(5), potChips(5))
        assertEquals(listOf(25, 5, 1, 1), potChips(32))
        assertEquals(listOf(1000, 1000, 1000), potChips(3000))
        assertEquals(listOf(1000, 1000, 1000, 100, 100), potChips(3200))
    }

    @Test fun chipsAddUpToThePotWhenNotCapped() {
        for (pot in 1..5000) {
            val chips = potChips(pot, maxChips = 100)
            assertEquals("pot $pot", pot, chips.sum())
        }
    }

    @Test fun neverMoreThanTheCap_andKeepsTheBiggestChips() {
        for (pot in listOf(3999, 99_999, 1_000_000, Int.MAX_VALUE)) {
            val chips = potChips(pot)
            assertTrue("pot $pot", chips.size <= 12)
            assertEquals(chips.sortedDescending(), chips)
        }
        assertEquals(10, potChips(1_000_000).size)                       // exactly ten 100,000 chips
        assertEquals(List(12) { 100_000 }, potChips(5_000_000))          // too big to draw: capped at 12 of the biggest
    }

    @Test fun aBiggerPotNeverShowsLessMoney() {
        var last = 0
        for (pot in 0..6000) {
            val shown = potChips(pot).sum()
            assertTrue("pot $pot showed $shown after $last", shown >= last)
            last = shown
        }
    }

    @Test fun potOfTwoBlindsLooksLikeAHandfulNotAFixedEight() {
        assertEquals(1, potChips(25).size)
        assertTrue(potChips(32).size < potChips(99).size)
    }
}
