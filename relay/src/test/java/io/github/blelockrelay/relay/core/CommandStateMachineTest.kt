package io.github.blelockrelay.relay.core

import io.github.blelockrelay.relay.core.CommandEvent.Accepted
import io.github.blelockrelay.relay.core.CommandEvent.Disconnected
import io.github.blelockrelay.relay.core.CommandEvent.NotSent
import io.github.blelockrelay.relay.core.CommandEvent.Rejected
import io.github.blelockrelay.relay.core.CommandEvent.StateObserved
import io.github.blelockrelay.relay.core.CommandEvent.TimedOut
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CommandStateMachineTest {

    @Test
    fun `lock is confirmed after acceptance and the locked state`() {
        val m = CommandStateMachine(LockCommand.LOCK, LockState.UNLOCKED)
        assertNull(m.onEvent(Accepted))
        assertEquals(CommandStateMachine.Phase.ACCEPTED, m.phase)
        assertEquals(CommandOutcome.Confirmed(LockState.LOCKED), m.onEvent(StateObserved(LockState.LOCKED)))
    }

    @Test
    fun `acceptance alone is not success`() {
        val m = CommandStateMachine(LockCommand.UNLOCK, LockState.LOCKED)
        m.onEvent(Accepted)
        assertEquals(
            CommandOutcome.Unknown(UnknownReason.NOT_CONFIRMED, LockState.LOCKED),
            m.onEvent(TimedOut),
        )
    }

    @Test
    fun `the target state alone is not success`() {
        val m = CommandStateMachine(LockCommand.LOCK, LockState.UNLOCKED)
        assertNull(m.onEvent(StateObserved(LockState.LOCKED)))
        assertEquals(CommandStateMachine.Phase.SENDING, m.phase)
        // ...but once accepted, the already observed state confirms it.
        assertEquals(CommandOutcome.Confirmed(LockState.LOCKED), m.onEvent(Accepted))
    }

    @Test
    fun `already in the target state is confirmed on acceptance`() {
        val m = CommandStateMachine(LockCommand.LOCK, LockState.LOCKED)
        assertEquals(CommandOutcome.Confirmed(LockState.LOCKED), m.onEvent(Accepted))
    }

    @Test
    fun `other states while waiting do not confirm`() {
        val m = CommandStateMachine(LockCommand.LOCK, LockState.UNLOCKED)
        m.onEvent(Accepted)
        assertNull(m.onEvent(StateObserved(LockState.MOVED)))
        assertNull(m.onEvent(StateObserved(LockState.UNLOCKED)))
        assertEquals(CommandOutcome.Unknown(UnknownReason.NOT_CONFIRMED, LockState.UNLOCKED), m.onEvent(TimedOut))
    }

    @Test
    fun `no answer at all is unknown`() {
        val m = CommandStateMachine(LockCommand.UNLOCK, LockState.LOCKED)
        assertEquals(CommandOutcome.Unknown(UnknownReason.NO_RESPONSE, LockState.LOCKED), m.onEvent(TimedOut))
    }

    @Test
    fun `a drop before or after acceptance is unknown`() {
        val before = CommandStateMachine(LockCommand.UNLOCK, LockState.LOCKED)
        assertEquals(CommandOutcome.Unknown(UnknownReason.DISCONNECTED, LockState.UNKNOWN), before.onEvent(Disconnected))

        val after = CommandStateMachine(LockCommand.UNLOCK, LockState.LOCKED)
        after.onEvent(Accepted)
        assertEquals(CommandOutcome.Unknown(UnknownReason.DISCONNECTED, LockState.UNKNOWN), after.onEvent(Disconnected))
    }

    @Test
    fun `rejection keeps the last state`() {
        val m = CommandStateMachine(LockCommand.LOCK, LockState.UNLOCKED)
        assertEquals(CommandOutcome.Rejected(5, LockState.UNLOCKED), m.onEvent(Rejected(5)))
    }

    @Test
    fun `not sent`() {
        val m = CommandStateMachine(LockCommand.LOCK, LockState.UNLOCKED)
        assertEquals(CommandOutcome.NotSent(NotSentReason.NOT_CONNECTED), m.onEvent(NotSent(NotSentReason.NOT_CONNECTED)))
    }

    @Test
    fun `not sent or rejected after acceptance are ignored`() {
        val m = CommandStateMachine(LockCommand.LOCK, LockState.UNLOCKED)
        m.onEvent(Accepted)
        assertNull(m.onEvent(NotSent(NotSentReason.NOT_CONNECTED)))
        assertNull(m.onEvent(Rejected(1)))
        assertEquals(CommandStateMachine.Phase.ACCEPTED, m.phase)
    }

    @Test
    fun `events after the end change nothing`() {
        val m = CommandStateMachine(LockCommand.LOCK, LockState.UNLOCKED)
        m.onEvent(Accepted)
        val done = m.onEvent(StateObserved(LockState.LOCKED))
        assertEquals(done, m.onEvent(Disconnected))
        assertEquals(done, m.onEvent(TimedOut))
        assertEquals(done, m.onEvent(StateObserved(LockState.UNLOCKED)))
        assertEquals(CommandStateMachine.Phase.FINISHED, m.phase)
    }

    @Test
    fun `unlock is confirmed only by the unlocked state`() {
        val m = CommandStateMachine(LockCommand.UNLOCK, LockState.LOCKED)
        m.onEvent(Accepted)
        assertNull(m.onEvent(StateObserved(LockState.LOCKED)))
        assertEquals(CommandOutcome.Confirmed(LockState.UNLOCKED), m.onEvent(StateObserved(LockState.UNLOCKED)))
    }
}
