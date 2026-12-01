package com.compileerezacheng.trainus.domain

internal fun isValidNick(nick: String): Boolean =
    nick.length in 1..40 && nick.none { it.isWhitespace() || it in "\u0085\u200B\uFEFF" }
