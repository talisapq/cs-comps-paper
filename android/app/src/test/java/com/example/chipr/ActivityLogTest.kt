package com.example.chipr

import com.example.chipr.engine.*
import org.junit.Assert.*
import org.junit.Test

class ActivityLogTest {

    private fun lines(from: Int, to: Int) = (from until to).map { "line $it" }

    // ---------------------------------------------------------------- merging history

    @Test fun hostOrFullCopyJustUsesTheLog() {
        assertEquals(lines(0, 5), mergeActivityLog(emptyList(), lines(0, 5), offset = 0))
    }

    @Test fun guestBuildsUpTheFullHistoryOverSeveralUpdates() {
        val host = lines(0, 100)
        var mine = emptyList<String>()
        for (size in 1..100) {                                     // host log grows one line at a time
            val tail = host.subList(0, size).takeLast(30)
            mine = mergeActivityLog(mine, tail, offset = size - tail.size)
        }
        assertEquals(host, mine)                                   // all 100 lines, not just the last 30
    }

    @Test fun undoRemovesTheUndoneLinesEverywhere() {
        val host = lines(0, 100)
        val mine = host
        val afterUndo = host.subList(0, 97)                        // Undo took back 3 lines
        val tail = afterUndo.takeLast(30)
        assertEquals(afterUndo, mergeActivityLog(mine, tail, offset = afterUndo.size - tail.size))
    }

    @Test fun missedUpdatesLeaveAnAlignedGapInsteadOfCorruptingLaterMerges() {
        val host = lines(0, 100)
        // this phone only knows the first 10 lines, then receives an update for a 100-line log
        val merged = mergeActivityLog(host.subList(0, 10), host.takeLast(30), offset = 70)
        assertEquals(100, merged.size)
        assertEquals(host.takeLast(30), merged.takeLast(30))
        assertEquals(host.subList(0, 10), merged.subList(0, 10))
        assertTrue(merged.subList(10, 70).all { it == ACTIVITY_GAP })
        // the next update still lines up
        val host2 = host + "line 100"
        val merged2 = mergeActivityLog(merged, host2.takeLast(30), offset = 71)
        assertEquals(host2.takeLast(31), merged2.takeLast(31))
        assertEquals(101, merged2.size)
    }

    @Test fun gapsAreShownAsOneFriendlyNote() {
        val shown = readableActivity(listOf("a", ACTIVITY_GAP, ACTIVITY_GAP, ACTIVITY_GAP, "b"))
        assertEquals(listOf("a", ACTIVITY_GAP_MESSAGE, "b"), shown)
    }

    // ---------------------------------------------------------------- banner

    @Test fun bannerShowsOnlyWhatIsNew() {
        assertEquals(listOf("line 5"), newActivityLines(5, lines(0, 6)))
        assertEquals(emptyList<String>(), newActivityLines(6, lines(0, 6)))        // nothing new
    }

    @Test fun nothingNewAfterAnUndo() {
        assertEquals(emptyList<String>(), newActivityLines(10, lines(0, 8)))
    }

    @Test fun aBusyUpdateShowsAtMostTheNewestThreeLines() {
        assertEquals(lines(7, 10), newActivityLines(2, lines(0, 10)))
        assertEquals(lines(8, 10), newActivityLines(8, lines(0, 10)))               // two new lines: both shown
    }

    @Test fun missingLinesNeverReachTheBanner() {
        assertEquals(listOf("real"), newActivityLines(0, listOf(ACTIVITY_GAP, ACTIVITY_GAP, "real")))
    }
}
