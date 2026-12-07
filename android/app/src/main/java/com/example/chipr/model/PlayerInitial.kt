package com.example.chipr.model

fun playerInitial(name: String): String {
    val trimmed = name.trim()
    if (trimmed.isEmpty()) return "?"
    val first = String(Character.toChars(trimmed.codePointAt(0)))
    val upper = first.uppercase()
    return String(Character.toChars(upper.codePointAt(0)))
}
