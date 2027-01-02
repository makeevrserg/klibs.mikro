package ru.astrainteractive.klibs.mikro.core.coroutines

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlin.random.Random
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * Exponential [BackOff] bounded by [maxInterval] with optional symmetric jitter.
 *
 * Invalid parameters are coerced into valid bounds instead of throwing: negative intervals clamp
 * to [Duration.ZERO], [maxInterval] clamps to at least [initialInterval], [multiplier] clamps to
 * at least `1.0` (or [DEFAULT_MULTIPLIER] if non-finite), and [randomizationFactor] clamps to
 * `0.0..1.0` (`0.0` if non-finite). Safe to call concurrently via lock-free state updates.
 *
 * @param randomizationFactor fraction in `0.0..1.0` applied symmetrically as `±(current * randomizationFactor)`
 */
class CappedBackOff(
    initialInterval: Duration = DEFAULT_INITIAL_INTERVAL,
    maxInterval: Duration = DEFAULT_MAX_INTERVAL,
    multiplier: Double = DEFAULT_MULTIPLIER,
    randomizationFactor: Double = DEFAULT_RANDOMIZATION_FACTOR,
    private val random: Random = Random.Default
) : BackOff {
    private val safeInitial: Duration = initialInterval.coerceAtLeast(Duration.ZERO)
    private val safeMax: Duration = maxInterval.coerceAtLeast(safeInitial)
    private val safeMultiplier: Double = if (multiplier.isFinite()) {
        multiplier.coerceAtLeast(MIN_MULTIPLIER)
    } else {
        DEFAULT_MULTIPLIER
    }
    private val safeRandomizationFactor: Double = if (randomizationFactor.isFinite()) {
        randomizationFactor.coerceIn(MIN_RANDOMIZATION_FACTOR, MAX_RANDOMIZATION_FACTOR)
    } else {
        MIN_RANDOMIZATION_FACTOR
    }
    private val currentIntervalFlow = MutableStateFlow(safeInitial)

    override fun nextDelay(): Duration {
        val current = currentIntervalFlow.getAndUpdate { previous ->
            (previous * safeMultiplier).coerceAtMost(safeMax)
        }
        val skipJitter = safeRandomizationFactor <= MIN_RANDOMIZATION_FACTOR ||
            current <= Duration.ZERO ||
            current.isInfinite()
        if (skipJitter) return current
        val delta = current * safeRandomizationFactor
        val min = (current - delta).coerceAtLeast(Duration.ZERO)
        val max = current + delta
        if (max.isInfinite()) return current
        return min + (max - min) * random.nextDouble()
    }

    override fun reset() {
        currentIntervalFlow.value = safeInitial
    }

    companion object {
        val DEFAULT_INITIAL_INTERVAL: Duration = 1.seconds
        val DEFAULT_MAX_INTERVAL: Duration = 1.minutes
        const val DEFAULT_MULTIPLIER: Double = 1.5
        const val DEFAULT_RANDOMIZATION_FACTOR: Double = 0.5
        private const val MIN_MULTIPLIER: Double = 1.0
        private const val MIN_RANDOMIZATION_FACTOR: Double = 0.0
        private const val MAX_RANDOMIZATION_FACTOR: Double = 1.0
    }
}
