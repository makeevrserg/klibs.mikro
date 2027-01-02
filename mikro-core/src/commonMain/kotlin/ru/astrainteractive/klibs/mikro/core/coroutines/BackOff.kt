package ru.astrainteractive.klibs.mikro.core.coroutines

import kotlin.time.Duration

/**
 * Computes successive retry delays and resets once an operation recovers.
 */
interface BackOff {
    /**
     * Returns the delay before the next retry attempt and advances internal state.
     */
    fun nextDelay(): Duration

    /**
     * Restores the backoff state to its initial delay after a successful attempt.
     */
    fun reset()
}
