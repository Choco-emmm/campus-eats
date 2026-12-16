package com.campuseats.ui.eat

internal fun deckBackLayerCount(candidateCount: Int): Int {
    return when {
        candidateCount <= 1 -> 0
        candidateCount == 2 -> 1
        else -> 2
    }
}
