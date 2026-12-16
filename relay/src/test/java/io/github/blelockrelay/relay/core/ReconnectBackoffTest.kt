package io.github.blelockrelay.relay.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReconnectBackoffTest {

    private fun noJitter() = ReconnectBackoff(random = { 0.5 })

    @Test
    fun `grows exponentially up to the cap`() {
        val b = noJitter()
        assertEquals(listOf(2_000L, 4_000L, 8_000L, 16_000L, 32_000L, 60_000L, 60_000L), List(7) { b.nextDelayMillis() })
        assertEquals(7, b.attempts)
    }

    @Test
    fun `reset starts over`() {
        val b = noJitter()
        repeat(5) { b.nextDelayMillis() }
        b.reset()
        assertEquals(0, b.attempts)
        assertEquals(2_000L, b.nextDelayMillis())
    }

    @Test
    fun `jitter stays within its ratio`() {
        val low = ReconnectBackoff(random = { 0.0 })
        val high = ReconnectBackoff(random = { 1.0 })
        assertEquals(1_600L, low.nextDelayMillis())
        assertEquals(2_400L, high.nextDelayMillis())
        repeat(20) { low.nextDelayMillis(); high.nextDelayMillis() }
        assertEquals(48_000L, low.nextDelayMillis())
        assertEquals(72_000L, high.nextDelayMillis())
    }

    @Test
    fun `random jitter is always positive and bounded`() {
        val b = ReconnectBackoff()
        repeat(100) {
            val d = b.nextDelayMillis()
            assertTrue(d in 1L..72_000L)
        }
    }

    @Test
    fun `many attempts do not overflow`() {
        val b = noJitter()
        repeat(10_000) { b.nextDelayMillis() }
        assertEquals(60_000L, b.nextDelayMillis())
    }

    @Test(expected = IllegalArgumentException::class)
    fun `rejects a cap below the start`() {
        ReconnectBackoff(initialMillis = 10, maxMillis = 5)
    }
}
