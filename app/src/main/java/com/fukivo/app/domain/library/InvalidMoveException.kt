package com.fukivo.app.domain.library

/**
 * Bir klasörün kendi altına (veya kendi içine) taşınmaya çalışıldığını belirtir.
 */
class InvalidMoveException(
    message: String = "Klasör kendi altına taşınamaz",
) : IllegalArgumentException(message)
