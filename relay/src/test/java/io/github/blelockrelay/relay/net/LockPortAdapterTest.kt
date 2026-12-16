package io.github.blelockrelay.relay.net

import io.github.blelockrelay.protocol.CommandResult
import io.github.blelockrelay.relay.core.CommandOutcome
import io.github.blelockrelay.relay.core.LockState
import io.github.blelockrelay.relay.core.NotSentReason
import io.github.blelockrelay.relay.core.UnknownReason
import org.junit.Assert.assertEquals
import org.junit.Test

class LockPortAdapterTest {
    @Test fun confirmedTargetStates() {
        assertEquals(CommandResult.LOCKED, LockPortAdapter.map(CommandOutcome.Confirmed(LockState.LOCKED)).result)
        assertEquals(CommandResult.UNLOCKED, LockPortAdapter.map(CommandOutcome.Confirmed(LockState.UNLOCKED)).result)
    }

    @Test fun anythingElseIsNeverReportedAsSuccess() {
        assertEquals(CommandResult.UNKNOWN, LockPortAdapter.map(CommandOutcome.Confirmed(LockState.MOVED)).result)
        assertEquals(CommandResult.UNKNOWN, LockPortAdapter.map(CommandOutcome.Confirmed(LockState.UNKNOWN)).result)
        val unknown = LockPortAdapter.map(CommandOutcome.Unknown(UnknownReason.DISCONNECTED, LockState.LOCKED))
        assertEquals(CommandResult.UNKNOWN, unknown.result)
        assertEquals("DISCONNECTED", unknown.reason)
        val notSent = LockPortAdapter.map(CommandOutcome.NotSent(NotSentReason.UNLOCK_DISABLED))
        assertEquals(CommandResult.NOT_SENT, notSent.result)
        assertEquals("UNLOCK_DISABLED", notSent.reason)
        assertEquals("CODE_7", LockPortAdapter.map(CommandOutcome.Rejected(7, LockState.LOCKED)).reason)
    }
}
