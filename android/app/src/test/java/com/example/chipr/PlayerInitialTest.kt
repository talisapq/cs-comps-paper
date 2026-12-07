package com.example.chipr

import com.example.chipr.model.playerInitial
import org.junit.Assert.*
import org.junit.Test

class PlayerInitialTest {
    @Test fun usesTheFirstLetterOfTheName() {
        assertEquals("G", playerInitial("Gus"))
        assertEquals("H", playerInitial("Host Name"))
        assertEquals("P", playerInitial("Player 2"))
    }

    @Test fun isUpperCaseAndIgnoresLeadingSpaces() {
        assertEquals("G", playerInitial("gus"))
        assertEquals("S", playerInitial("   sam"))
    }

    @Test fun blankNameFallsBackToAQuestionMark() {
        assertEquals("?", playerInitial(""))
        assertEquals("?", playerInitial("    "))
    }

    @Test fun handlesAccentsAndEmojiWithoutBreakingCharacters() {
        assertEquals("É", playerInitial("émile"))
        assertEquals("😀", playerInitial("😀 Bob"))
        assertEquals("S", playerInitial("ßob"))
    }

    @Test fun matchesEveryPlayerNameTheAppProducesSuchAsDuplicates() {
        assertEquals("S", playerInitial("sam (2)"))
    }
}
