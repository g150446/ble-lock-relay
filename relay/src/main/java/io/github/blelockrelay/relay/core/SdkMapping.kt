package io.github.blelockrelay.relay.core

/**
 * Maps SESAME SDK values to this app's model. Works on names and messages so it can be tested
 * without the SDK; the SDK types are converted in `lock/SesameLockClient`.
 *
 * Checked against SesameSDK v3.0.266-968 (`CHDeivceProtocols.kt`, `CHSesame2Device.kt`).
 */
object SdkMapping {

    data class Status(val connection: ConnectionState, val lockState: LockState?)

    /** [name] is a `CHDeviceStatus` name. A null lockState means "keep the last one". */
    fun status(name: String): Status = when (name) {
        "NoBleSignal" -> Status(ConnectionState.NO_SIGNAL, LockState.UNKNOWN)
        "ReceivedAdV" -> Status(ConnectionState.FOUND, LockState.UNKNOWN)
        "BleConnecting", "WaitingGatt", "DiscoverServices" -> Status(ConnectionState.CONNECTING, LockState.UNKNOWN)
        "BleLogining" -> Status(ConnectionState.LOGGING_IN, LockState.UNKNOWN)
        "Locked" -> Status(ConnectionState.READY, LockState.LOCKED)
        "Unlocked" -> Status(ConnectionState.READY, LockState.UNLOCKED)
        "Moved" -> Status(ConnectionState.READY, LockState.MOVED)
        // ReadyToRegister means the lock reports itself unregistered: never register from here.
        // WaitingForAuth is for restricted keys, which are refused at import.
        else -> Status(ConnectionState.UNEXPECTED, LockState.UNKNOWN)
    }

    /**
     * Messages of the errors `isBleAvailable` returns before anything is sent (`CHError` in the SDK).
     * Errors from the lock itself carry the numeric result code as their message instead.
     */
    fun notSentReason(errorMessage: String?): NotSentReason? = when (errorMessage) {
        "Sesame BLE unlogin" -> NotSentReason.NOT_CONNECTED
        "PoweredOff" -> NotSentReason.BLUETOOTH_OFF
        "Unauthorized" -> NotSentReason.NO_PERMISSION
        else -> null
    }

    /** The lock's result code when [errorMessage] is one, else null. */
    fun resultCode(errorMessage: String?): Int? = errorMessage?.toIntOrNull()
}
