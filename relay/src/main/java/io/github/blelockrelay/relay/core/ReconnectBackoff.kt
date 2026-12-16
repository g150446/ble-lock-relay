package io.github.blelockrelay.relay.core

import kotlin.math.min
import kotlin.math.roundToLong

/**
 * Delay between reconnection attempts: grows from [initialMillis] by [multiplier] up to [maxMillis],
 * each with up to ±[jitterRatio] of random spread. [reset] after a successful login.
 *
 * Only for connecting. Commands are never retried.
 */
class ReconnectBackoff(
    private val initialMillis: Long = 2_000,
    private val maxMillis: Long = 60_000,
    private val multiplier: Double = 2.0,
    private val jitterRatio: Double = 0.2,
    private val random: () -> Double = { Math.random() },
) {
    init {
        require(initialMillis > 0) { "initialMillis must be positive" }
        require(maxMillis >= initialMillis) { "maxMillis must be at least initialMillis" }
        require(multiplier >= 1.0) { "multiplier must be at least 1" }
        require(jitterRatio in 0.0..1.0) { "jitterRatio must be within 0..1" }
    }

    var attempts: Int = 0
        private set

    /** The delay to wait before the next attempt; counts that attempt. */
    fun nextDelayMillis(): Long {
        var base = initialMillis.toDouble()
        repeat(min(attempts, 30)) { base = min(base * multiplier, maxMillis.toDouble()) }
        attempts++
        val spread = base * jitterRatio * (random() * 2.0 - 1.0)
        return (base + spread).roundToLong().coerceIn(1L, (maxMillis * (1.0 + jitterRatio)).roundToLong())
    }

    fun reset() {
        attempts = 0
    }
}
