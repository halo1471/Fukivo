package com.example.panelceviri.domain.library

/**
 * Bir klasörün kendi altına (veya kendi içine) taşınmaya çalışıldığını belirtir.
 */
class InvalidMoveException(
    message: String = "Klasör kendi altına taşınamaz",
) : IllegalArgumentException(message)
