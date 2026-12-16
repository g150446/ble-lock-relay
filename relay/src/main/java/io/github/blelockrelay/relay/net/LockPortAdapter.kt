package io.github.blelockrelay.relay.net

import io.github.blelockrelay.protocol.CommandResult
import io.github.blelockrelay.protocol.ExecutionResult
import io.github.blelockrelay.protocol.LockPort
import io.github.blelockrelay.protocol.LockStatus
import io.github.blelockrelay.protocol.RemoteCommand
import io.github.blelockrelay.relay.core.CommandOutcome
import io.github.blelockrelay.relay.core.LockCommand
import io.github.blelockrelay.relay.core.LockState
import io.github.blelockrelay.relay.lock.CommandSource
import io.github.blelockrelay.relay.lock.LockClient

/** The [LockClient] as the protocol endpoint sees it. One command at a time: the lock client's own mutex. */
class LockPortAdapter(
    private val lockClient: LockClient,
    private val unlockAllowed: () -> Boolean,
) : LockPort {

    override fun status(): LockStatus {
        val s = lockClient.snapshot.value
        return LockStatus(s.lockState.name, s.connection.name, s.batteryPercent)
    }

    override fun unlockEnabled(): Boolean = unlockAllowed()

    override suspend fun execute(command: RemoteCommand): ExecutionResult {
        val lockCommand = when (command) {
            RemoteCommand.LOCK -> LockCommand.LOCK
            RemoteCommand.UNLOCK -> LockCommand.UNLOCK
            RemoteCommand.STATUS -> throw IllegalArgumentException("status is not a lock command")
        }
        return map(lockClient.execute(lockCommand, CommandSource.REMOTE))
    }

    companion object {
        fun map(outcome: CommandOutcome): ExecutionResult = when (outcome) {
            is CommandOutcome.Confirmed -> when (outcome.state) {
                LockState.LOCKED -> ExecutionResult(CommandResult.LOCKED)
                LockState.UNLOCKED -> ExecutionResult(CommandResult.UNLOCKED)
                // A confirmation is only ever for a command's target; anything else is not a confirmation.
                else -> ExecutionResult(CommandResult.UNKNOWN, "NOT_CONFIRMED")
            }
            is CommandOutcome.Rejected -> ExecutionResult(CommandResult.REJECTED, "CODE_${outcome.resultCode ?: "NONE"}")
            is CommandOutcome.NotSent -> ExecutionResult(CommandResult.NOT_SENT, outcome.reason.name)
            is CommandOutcome.Unknown -> ExecutionResult(CommandResult.UNKNOWN, outcome.reason.name)
        }
    }
}
