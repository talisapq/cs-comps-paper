package com.example.chipr.model

/**
 * The letter shown on a player's seat: the first character of their name, upper-cased.
 * Works with names that start with an accent ("émile" -> "É") or an emoji, and falls back to "?" for a blank name.
 */
fun playerInitial(name: String): String {
    val trimmed = name.trim()
    if (trimmed.isEmpty()) return "?"
    val first = String(Character.toChars(trimmed.codePointAt(0)))   // a whole character, never half an emoji
    val upper = first.uppercase()                                   // "ß" becomes "SS", so take one character again
    return String(Character.toChars(upper.codePointAt(0)))
}
