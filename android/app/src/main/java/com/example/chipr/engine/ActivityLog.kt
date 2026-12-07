package com.example.chipr.engine

const val ACTIVITY_GAP = "⋯"

const val ACTIVITY_GAP_MESSAGE = "Earlier activity isn't available on this phone."

fun mergeActivityLog(previous: List<String>, tail: List<String>, offset: Int): List<String> {
    if (offset <= 0) return tail
    val head = if (previous.size >= offset) previous.subList(0, offset)
    else previous + List(offset - previous.size) { ACTIVITY_GAP }
    return head + tail
}

fun newActivityLines(previousSize: Int, log: List<String>, max: Int = 3): List<String> {
    if (log.size <= previousSize) return emptyList()
    return log.drop(previousSize.coerceAtLeast(0)).filter { it != ACTIVITY_GAP }.takeLast(max)
}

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
