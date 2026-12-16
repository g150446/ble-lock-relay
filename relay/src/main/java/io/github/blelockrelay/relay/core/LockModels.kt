package io.github.blelockrelay.relay.core

/** What the lock reports about its bolt. */
enum class LockState { LOCKED, UNLOCKED, MOVED, UNKNOWN }

/** Where the relay stands with the lock. */
enum class ConnectionState {
    /** The relay is not running. */
    STOPPED,

    /** No key has been imported. */
    NO_KEY,

    /** Bluetooth or location permission is missing. */
    NO_PERMISSION,

    /** Bluetooth is off. */
    BLUETOOTH_OFF,

    /** Scanning, but no advertisement from the lock yet. */
    NO_SIGNAL,

    /** The lock's advertisement was seen; a connection will be tried. */
    FOUND,

    /** GATT connection or service discovery in progress. */
    CONNECTING,

    /** Connected, BLE login in progress. */
    LOGGING_IN,

    /** Logged in: commands can be sent and the state is live. */
    READY,

    /** The SDK reports a state this app does not expect for a registered SESAME 6 Pro. */
    UNEXPECTED,
}

enum class LockCommand(val target: LockState) {
    LOCK(LockState.LOCKED),
    UNLOCK(LockState.UNLOCKED),
}

/** Why a command was not sent. The command certainly did not reach the lock. */
enum class NotSentReason {
    NOT_RUNNING,
    NOT_CONNECTED,
    BLUETOOTH_OFF,
    NO_PERMISSION,
    BUSY,
    UNLOCK_DISABLED,
}

/** Why the result of a command that may have been sent is unknown. */
enum class UnknownReason {
    /** The lock did not answer in time. */
    NO_RESPONSE,

    /** The lock accepted the command, but the expected state was not observed in time. */
    NOT_CONFIRMED,

    /** The connection dropped while the command was in flight. */
    DISCONNECTED,
}

sealed interface CommandOutcome {
    /** The lock accepted the command and now reports [state], the command's target. */
    data class Confirmed(val state: LockState) : CommandOutcome

    /** The lock answered with an error code. The state is whatever was last observed. */
    data class Rejected(val resultCode: Int?, val lastState: LockState) : CommandOutcome

    /** The command was not sent. */
    data class NotSent(val reason: NotSentReason) : CommandOutcome

    /** The command may or may not have run. Never retried automatically. */
    data class Unknown(val reason: UnknownReason, val lastState: LockState) : CommandOutcome
}

/** Everything the screen shows about the lock. No secret, no device identifier. */
data class LockSnapshot(
    val connection: ConnectionState,
    val lockState: LockState,
    val batteryPercent: Int?,
    val batteryVoltage: Double?,
    /** Wall-clock time of the last status received from the lock, or null. */
    val lastUpdatedAtMillis: Long?,
) {
    companion object {
        val STOPPED = LockSnapshot(ConnectionState.STOPPED, LockState.UNKNOWN, null, null, null)
    }
}
