package com.fukivo.app

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Keeps background startup work off the path to the first drawn frame.
 * Activities signal [firstFrameRendered] right after the splash frame is posted.
 */
object FukivoStartupGate {
    private val firstFrame = CompletableDeferred<Unit>()

    fun firstFrameRendered() {
        firstFrame.complete(Unit)
    }

    suspend fun awaitFirstFrame(timeoutMs: Long = 750L) {
        withTimeoutOrNull(timeoutMs) { firstFrame.await() }
    }
}
