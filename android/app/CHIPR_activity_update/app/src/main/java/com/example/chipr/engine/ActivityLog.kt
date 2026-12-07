package com.example.chipr.engine

/**
 * Helpers for the "Live Activity" banner and history.
 *
 * Guests only receive the last few log lines with every update (to keep messages small), together with
 * [TableState.logOffset], the number of earlier lines left out. Each phone rebuilds the full history
 * from that, so the history list is complete on every phone.
 */

/** Stands in for a line this phone never saw (for example, it was disconnected for a while). */
const val ACTIVITY_GAP = "⋯"

const val ACTIVITY_GAP_MESSAGE = "Earlier activity isn't available on this phone."

/**
 * Combines what this phone already has ([previous]) with the newest lines from the host ([tail]).
 * [offset] is how many lines come before [tail] in the host's full log. Because the host's log can also get
 * shorter (Undo), everything from [offset] on is replaced by [tail] rather than just appended.
 */
fun mergeActivityLog(previous: List<String>, tail: List<String>, offset: Int): List<String> {
    if (offset <= 0) return tail
    val head = if (previous.size >= offset) previous.subList(0, offset)
    else previous + List(offset - previous.size) { ACTIVITY_GAP }   // keep positions lined up for the next merge
    return head + tail
}

/** For the banner: the lines added since the log had [previousSize] lines (at most [max], newest last). */
fun newActivityLines(previousSize: Int, log: List<String>, max: Int = 3): List<String> {
    if (log.size <= previousSize) return emptyList()          // nothing new (or something was undone)
    return log.drop(previousSize.coerceAtLeast(0)).filter { it != ACTIVITY_GAP }.takeLast(max)
}

/** For the history list: runs of unknown lines become one readable note. */
fun readableActivity(log: List<String>): List<String> {
    val out = mutableListOf<String>()
    for (line in log) {
        if (line == ACTIVITY_GAP) {
            if (out.lastOrNull() != ACTIVITY_GAP_MESSAGE) out += ACTIVITY_GAP_MESSAGE
        } else {
            out += line
        }
    }
    return out
}
