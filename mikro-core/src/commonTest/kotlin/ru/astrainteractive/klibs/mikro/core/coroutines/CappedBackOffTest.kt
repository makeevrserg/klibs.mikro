package ru.astrainteractive.klibs.mikro.core.coroutines

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class CappedBackOffTest {

    @Test
    fun GIVEN_zero_randomization_WHEN_nextDelay_called_repeatedly_THEN_grows_exponentially_and_caps_at_max() {
        val backOff = CappedBackOff(
            initialInterval = 1.seconds,
            maxInterval = 5.seconds,
            multiplier = 2.0,
            randomizationFactor = 0.0
        )

        assertEquals(1.seconds, backOff.nextDelay())
        assertEquals(2.seconds, backOff.nextDelay())
        assertEquals(4.seconds, backOff.nextDelay())
        assertEquals(5.seconds, backOff.nextDelay())
        assertEquals(5.seconds, backOff.nextDelay())
    }

    @Test
    fun GIVEN_advanced_backoff_WHEN_reset_called_THEN_restarts_from_initial_interval() {
        val backOff = CappedBackOff(
            initialInterval = 1.seconds,
            maxInterval = 10.seconds,
            multiplier = 2.0,
            randomizationFactor = 0.0
        )

        assertEquals(1.seconds, backOff.nextDelay())
        assertEquals(2.seconds, backOff.nextDelay())

        backOff.reset()

        assertEquals(1.seconds, backOff.nextDelay())
        assertEquals(2.seconds, backOff.nextDelay())
    }

    @Test
    fun GIVEN_seeded_random_and_jitter_WHEN_nextDelay_called_THEN_stays_within_symmetric_bounds() {
        val backOff = CappedBackOff(
            initialInterval = 10.seconds,
            maxInterval = 10.seconds,
            multiplier = 1.0,
            randomizationFactor = 0.5,
            random = Random(seed = 42)
        )

        val samples = List(50) { backOff.nextDelay() }

        assertTrue(samples.all { delay -> delay in 5.seconds..15.seconds })
        assertTrue(samples.toSet().size > 1)
    }

    @Test
    fun GIVEN_negative_and_inverted_intervals_WHEN_constructed_THEN_coerces_to_safe_bounds() {
        val negativeInitial = CappedBackOff(
            initialInterval = (-5).seconds,
            maxInterval = 2.seconds,
            multiplier = 2.0,
            randomizationFactor = 0.5
        )
        assertEquals(Duration.ZERO, negativeInitial.nextDelay())

        val invertedBounds = CappedBackOff(
            initialInterval = 5.seconds,
            maxInterval = 1.seconds,
            multiplier = 2.0,
            randomizationFactor = 0.0
        )
        assertEquals(5.seconds, invertedBounds.nextDelay())
        assertEquals(5.seconds, invertedBounds.nextDelay())
    }

    @Test
    fun GIVEN_non_finite_and_out_of_range_factors_WHEN_constructed_THEN_coerces_safely() {
        val nanFactors = CappedBackOff(
            initialInterval = 1000.milliseconds,
            maxInterval = 10.seconds,
            multiplier = Double.NaN,
            randomizationFactor = Double.NaN
        )
        assertEquals(1000.milliseconds, nanFactors.nextDelay())
        assertEquals(1500.milliseconds, nanFactors.nextDelay())

        val subUnitMultiplier = CappedBackOff(
            initialInterval = 2.seconds,
            maxInterval = 10.seconds,
            multiplier = 0.25,
            randomizationFactor = -1.0
        )
        assertEquals(2.seconds, subUnitMultiplier.nextDelay())
        assertEquals(2.seconds, subUnitMultiplier.nextDelay())

        val clampedHighJitter = CappedBackOff(
            initialInterval = 10.seconds,
            maxInterval = 10.seconds,
            multiplier = 1.0,
            randomizationFactor = 5.0,
            random = Random(seed = 7)
        )
        val samples = List(30) { clampedHighJitter.nextDelay() }
        assertTrue(samples.all { delay -> delay in Duration.ZERO..20.seconds })
    }

    @Test
    fun GIVEN_infinite_initial_interval_WHEN_nextDelay_called_with_jitter_THEN_returns_infinite_without_throwing() {
        val backOff = CappedBackOff(
            initialInterval = Duration.INFINITE,
            maxInterval = Duration.INFINITE,
            multiplier = 2.0,
            randomizationFactor = 0.5
        )

        assertEquals(Duration.INFINITE, backOff.nextDelay())
    }
}
