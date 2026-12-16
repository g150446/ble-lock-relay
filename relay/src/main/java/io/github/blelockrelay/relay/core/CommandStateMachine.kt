package io.github.blelockrelay.relay.core

/** What can happen to a lock or unlock command once it is handed to the SDK. */
sealed interface CommandEvent {
    /** The SDK refused before sending (not logged in, Bluetooth off, no permission). */
    data class NotSent(val reason: NotSentReason) : CommandEvent

    /** The lock answered success. This only means the command was accepted. */
    data object Accepted : CommandEvent

    /** The lock answered with an error code. */
    data class Rejected(val resultCode: Int?) : CommandEvent

    /** A status from the lock (from `deviceStatus` / `mechStatus`). */
    data class StateObserved(val state: LockState) : CommandEvent

    /** The BLE connection dropped. */
    data object Disconnected : CommandEvent

    /** The overall time limit passed. */
    data object TimedOut : CommandEvent
}

/**
 * Turns events into a result for one command.
 *
 * - Success needs both the lock's acceptance and the target state observed. Acceptance alone is not success.
 * - A drop or a timeout after the command may have been sent gives [CommandOutcome.Unknown], never a retry.
 * - Once finished, later events are ignored.
 */
class CommandStateMachine(val command: LockCommand, initialState: LockState) {

    enum class Phase { SENDING, ACCEPTED, FINISHED }

    var phase: Phase = Phase.SENDING
        private set
    var lastState: LockState = initialState
        private set
    var outcome: CommandOutcome? = null
        private set

    fun onEvent(event: CommandEvent): CommandOutcome? {
        if (phase == Phase.FINISHED) return outcome
        when (event) {
            is CommandEvent.NotSent ->
                if (phase == Phase.SENDING) finish(CommandOutcome.NotSent(event.reason))

            CommandEvent.Accepted ->
                if (phase == Phase.SENDING) {
                    phase = Phase.ACCEPTED
                    if (lastState == command.target) finish(CommandOutcome.Confirmed(lastState))
                }

            is CommandEvent.Rejected ->
                if (phase == Phase.SENDING) finish(CommandOutcome.Rejected(event.resultCode, lastState))

            is CommandEvent.StateObserved -> {
                lastState = event.state
                if (phase == Phase.ACCEPTED && lastState == command.target) {
                    finish(CommandOutcome.Confirmed(lastState))
                }
            }

            CommandEvent.Disconnected ->
                finish(CommandOutcome.Unknown(UnknownReason.DISCONNECTED, LockState.UNKNOWN))

            CommandEvent.TimedOut -> finish(
                CommandOutcome.Unknown(
                    if (phase == Phase.ACCEPTED) UnknownReason.NOT_CONFIRMED else UnknownReason.NO_RESPONSE,
                    lastState,
                ),
            )
        }
        return outcome
    }

    private fun finish(result: CommandOutcome) {
        outcome = result
        phase = Phase.FINISHED
    }

    companion object {
        /** How long to wait for acceptance and the target state together. */
        const val TIMEOUT_MILLIS = 10_000L
    }
}
