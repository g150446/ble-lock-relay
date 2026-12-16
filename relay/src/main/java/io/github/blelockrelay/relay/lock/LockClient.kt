package io.github.blelockrelay.relay.lock

import io.github.blelockrelay.relay.core.CommandOutcome
import io.github.blelockrelay.relay.core.LockCommand
import io.github.blelockrelay.relay.core.LockSnapshot
import io.github.blelockrelay.relay.core.SesameKey
import kotlinx.coroutines.flow.StateFlow

/**
 * BLE control of one lock. The network side (`CommandTransport`, phase 2) talks only to this.
 *
 * There is no toggle: [execute] takes an explicit LOCK or UNLOCK. A command whose result is not
 * known returns [CommandOutcome.Unknown] and is never retried here.
 */
interface LockClient {
    val snapshot: StateFlow<LockSnapshot>

    /** Starts scanning and keeps a connection to the lock of [key]. */
    fun start(key: SesameKey)

    /** Disconnects and stops scanning. */
    fun stop()

    /** Sends one command and waits for the lock to reach its target state (at most about 10 seconds). */
    suspend fun execute(command: LockCommand, source: CommandSource): CommandOutcome
}

/** Where a command came from, for the event log. */
enum class CommandSource { SCREEN, ADB_DEBUG, REMOTE }
