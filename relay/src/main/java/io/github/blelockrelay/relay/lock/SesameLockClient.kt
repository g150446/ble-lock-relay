package io.github.blelockrelay.relay.lock

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
import co.candyhouse.sesame.ble.CHBleManager
import co.candyhouse.sesame.ble.CHDevice
import co.candyhouse.sesame.ble.CHDeviceStatus
import co.candyhouse.sesame.ble.CHDeviceStatusDelegate
import co.candyhouse.sesame.ble.CHDevices
import co.candyhouse.sesame.ble.CHProductModel
import co.candyhouse.sesame.ble.CHScanStatus
import co.candyhouse.sesame.ble.os3.sesame5.CHSesame5
import co.candyhouse.sesame.utils.CHEmpty
import co.candyhouse.sesame.utils.CHResultState
import io.github.blelockrelay.relay.core.BatteryEstimate
import io.github.blelockrelay.relay.core.CommandEvent
import io.github.blelockrelay.relay.core.CommandOutcome
import io.github.blelockrelay.relay.core.CommandStateMachine
import io.github.blelockrelay.relay.core.ConnectionState
import io.github.blelockrelay.relay.core.EventKind
import io.github.blelockrelay.relay.core.EventSink
import io.github.blelockrelay.relay.core.LockCommand
import io.github.blelockrelay.relay.core.LockSnapshot
import io.github.blelockrelay.relay.core.LockState
import io.github.blelockrelay.relay.core.NotSentReason
import io.github.blelockrelay.relay.core.ReconnectBackoff
import io.github.blelockrelay.relay.core.SdkMapping
import io.github.blelockrelay.relay.core.SesameKey
import io.github.blelockrelay.relay.core.safeErrorText
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * [LockClient] on the CANDY HOUSE SDK, for one SESAME 6 Pro.
 *
 * What the SDK does and does not do (v3.0.266-968), and how this class makes up for it:
 * - `connect()` succeeding only means the attempt started. READY is when `deviceStatus` is Locked/Unlocked/Moved.
 * - No automatic reconnection: on `ReceivedAdV`, [tick] calls `connect()` again, spaced by [ReconnectBackoff].
 * - `connect()` returns without any callback if the SDK thinks a connection is already open, and
 *   a command's callback is dropped when the link goes down. Every command therefore has its own time limit.
 * - `lock`/`unlock` success only means the lock accepted it; [CommandStateMachine] waits for the state.
 *
 * All mutable state is touched on [serial] only.
 */
@SuppressLint("MissingPermission")
class SesameLockClient(
    context: Context,
    private val events: EventSink,
    private val unlockAllowed: () -> Boolean,
    private val wallClock: () -> Long = System::currentTimeMillis,
    private val elapsed: () -> Long = SystemClock::elapsedRealtime,
) : LockClient {

    private val appContext = context.applicationContext

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val serial = Dispatchers.Default.limitedParallelism(1)
    private val post = CoroutineScope(SupervisorJob() + serial)
    private val commandMutex = Mutex()

    private val _snapshot = MutableStateFlow(LockSnapshot.STOPPED)
    override val snapshot: StateFlow<LockSnapshot> = _snapshot.asStateFlow()

    // ---- state below: serial only ----
    private var running = false
    private var loopJob: Job? = null
    private var device: CHSesame5? = null
    private var sdkStatus: String? = null
    private var sdkStatusSince = 0L
    private var connection = ConnectionState.STOPPED
    private var lockState = LockState.UNKNOWN
    private var batteryPercent: Int? = null
    private var batteryVoltage: Double? = null
    private var lastUpdatedAt: Long? = null
    private var ready = false
    private var bluetoothOn = true
    private var permissionsOk = true
    private val backoff = ReconnectBackoff()
    private var nextConnectAt = 0L
    private var lastScanRequestAt = Long.MIN_VALUE / 2
    private var noSignalSince = 0L
    private var lastScanRestartAt = 0L
    private var active: ActiveCommand? = null

    private class ActiveCommand(val machine: CommandStateMachine, val done: CompletableDeferred<CommandOutcome>)

    private val statusDelegate = object : CHDeviceStatusDelegate {
        override fun onBleDeviceStatusChanged(device: CHDevices, status: CHDeviceStatus) {
            val name = status.name
            post.launch { onSdkStatus(name) }
        }

        override fun onMechStatus(device: CHDevices) {
            val data = device.mechStatus?.data?.copyOf()
            post.launch { onMechStatus(data) }
        }
    }

    private val bluetoothReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != BluetoothAdapter.ACTION_STATE_CHANGED) return
            val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
            post.launch { onBluetoothState(state) }
        }
    }

    override fun start(key: SesameKey) {
        // The SDK wants hex strings. They cannot be wiped afterwards; they live as long as the SDK's device object.
        val chDevice = CHDevice(
            deviceUUID = key.deviceUuid.toString(),
            deviceModel = CHProductModel.SS6Pro.deviceModel(),
            historyTag = null,
            keyIndex = key.keyIndexHex(),
            secretKey = key.secretKeyHex(),
            sesame2PublicKey = key.publicKeyHex(),
        )
        post.launch {
            if (running) return@launch
            running = true
            events.record(EventKind.RELAY_STARTED, "")
            ContextCompat.registerReceiver(
                appContext,
                bluetoothReceiver,
                IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            bluetoothOn = isBluetoothEnabled()
            val restored = CHBleManager.restoreDevice(chDevice) as? CHSesame5
            if (restored == null) {
                events.record(EventKind.SERVICE_ERROR, "restoreDevice failed")
                connection = ConnectionState.UNEXPECTED
                publish()
                return@launch
            }
            restored.delegate = statusDelegate
            device = restored
            backoff.reset()
            nextConnectAt = 0L
            onSdkStatus(restored.deviceStatus.name)
            loopJob = post.launch {
                while (isActive) {
                    tick()
                    delay(TICK_MILLIS)
                }
            }
        }
    }

    override fun stop() {
        post.launch {
            if (!running) return@launch
            running = false
            loopJob?.cancel()
            loopJob = null
            active?.let { feed(it, CommandEvent.Disconnected) }
            device?.let { dev ->
                dev.delegate = null
                dev.disconnect { }
            }
            device = null
            CHBleManager.disableScan { }
            try {
                appContext.unregisterReceiver(bluetoothReceiver)
            } catch (_: IllegalArgumentException) {
                // Was not registered.
            }
            ready = false
            sdkStatus = null
            events.record(EventKind.RELAY_STOPPED, "")
            connection = ConnectionState.STOPPED
            lockState = LockState.UNKNOWN
            _snapshot.value = LockSnapshot.STOPPED
        }
    }

    override suspend fun execute(command: LockCommand, source: CommandSource): CommandOutcome {
        if (command == LockCommand.UNLOCK && !unlockAllowed()) {
            return notSent(command, source, NotSentReason.UNLOCK_DISABLED)
        }
        if (!commandMutex.tryLock()) return notSent(command, source, NotSentReason.BUSY)
        try {
            val started = withContext(serial) { begin(command, source) }
            val act = when (started) {
                is Started.Refused -> return notSent(command, source, started.reason)
                is Started.Sent -> started.active
            }
            val outcome = withTimeoutOrNull(CommandStateMachine.TIMEOUT_MILLIS) { act.done.await() }
                ?: withContext(serial) {
                    feed(act, CommandEvent.TimedOut)
                    act.done.await()
                }
            events.record(EventKind.COMMAND_RESULT, "${command.name} ${describe(outcome)}")
            return outcome
        } finally {
            commandMutex.unlock()
        }
    }

    private sealed interface Started {
        data class Refused(val reason: NotSentReason) : Started
        data class Sent(val active: ActiveCommand) : Started
    }

    private fun begin(command: LockCommand, source: CommandSource): Started {
        val dev = device
        if (!running || dev == null) return Started.Refused(NotSentReason.NOT_RUNNING)
        if (!bluetoothOn) return Started.Refused(NotSentReason.BLUETOOTH_OFF)
        if (!permissionsOk) return Started.Refused(NotSentReason.NO_PERMISSION)
        if (!ready) return Started.Refused(NotSentReason.NOT_CONNECTED)
        // Checked again here, on the lowest layer, right before sending.
        if (command == LockCommand.UNLOCK && !unlockAllowed()) return Started.Refused(NotSentReason.UNLOCK_DISABLED)

        val act = ActiveCommand(CommandStateMachine(command, lockState), CompletableDeferred())
        active = act
        events.record(EventKind.COMMAND_SENT, "${command.name} from ${source.name}")
        val callback: (Result<CHResultState<CHEmpty>>) -> Unit = { result ->
            val event = result.fold(
                onSuccess = { CommandEvent.Accepted },
                onFailure = { e ->
                    SdkMapping.notSentReason(e.message)?.let { CommandEvent.NotSent(it) }
                        ?: CommandEvent.Rejected(SdkMapping.resultCode(e.message))
                },
            )
            post.launch { feed(act, event) }
        }
        when (command) {
            LockCommand.LOCK -> dev.lock(HISTORY_TAG, callback)
            LockCommand.UNLOCK -> dev.unlock(HISTORY_TAG, callback)
        }
        return Started.Sent(act)
    }

    private fun feed(act: ActiveCommand, event: CommandEvent) {
        val outcome = act.machine.onEvent(event) ?: return
        act.done.complete(outcome)
        if (active === act) active = null
    }

    private fun notSent(command: LockCommand, source: CommandSource, reason: NotSentReason): CommandOutcome {
        events.record(EventKind.COMMAND_RESULT, "${command.name} from ${source.name} not sent: ${reason.name}")
        return CommandOutcome.NotSent(reason)
    }

    // ---- SDK events (serial) ----

    private fun onSdkStatus(name: String) {
        if (!running) return
        val now = elapsed()
        val changed = name != sdkStatus
        if (changed) {
            sdkStatus = name
            sdkStatusSince = now
        }
        val mapped = SdkMapping.status(name)
        val previousLock = lockState
        mapped.lockState?.let { lockState = it }

        if (mapped.connection == ConnectionState.READY) {
            if (!ready) {
                ready = true
                backoff.reset()
                events.record(EventKind.LOGGED_IN, "")
            }
            if (changed) lastUpdatedAt = wallClock()
            if (lockState != previousLock) events.record(EventKind.LOCK_STATE, lockState.name)
            active?.let { feed(it, CommandEvent.StateObserved(lockState)) }
        } else {
            if (ready) {
                ready = false
                events.record(EventKind.DISCONNECTED, name)
                active?.let { feed(it, CommandEvent.Disconnected) }
            }
            if (changed) {
                when (mapped.connection) {
                    ConnectionState.NO_SIGNAL -> noSignalSince = now
                    ConnectionState.UNEXPECTED -> events.record(EventKind.UNEXPECTED_STATE, name)
                    else -> Unit
                }
            }
        }
        connection = mapped.connection
        publish()
        if (mapped.connection == ConnectionState.FOUND) maybeConnect()
    }

    private fun onMechStatus(data: ByteArray?) {
        if (!running || data == null) return
        BatteryEstimate.voltage(data)?.let { volts ->
            batteryVoltage = volts
            batteryPercent = BatteryEstimate.percent(volts)
        }
        lastUpdatedAt = wallClock()
        publish()
    }

    private fun onBluetoothState(state: Int) {
        if (!running) return
        when (state) {
            BluetoothAdapter.STATE_OFF -> {
                bluetoothOn = false
                events.record(EventKind.BLUETOOTH_OFF, "")
                if (ready) {
                    ready = false
                    events.record(EventKind.DISCONNECTED, "bluetooth off")
                }
                active?.let { feed(it, CommandEvent.Disconnected) }
            }

            BluetoothAdapter.STATE_ON -> {
                bluetoothOn = true
                events.record(EventKind.BLUETOOTH_ON, "")
                backoff.reset()
                nextConnectAt = 0L
                // The SDK restarts its own scan on STATE_ON; tick() checks it did.
            }
        }
        publish()
    }

    // ---- supervision (serial) ----

    private fun tick() {
        val dev = device ?: return
        val now = elapsed()
        bluetoothOn = isBluetoothEnabled()
        val hadPermissions = permissionsOk
        permissionsOk = hasBlePermissions()
        if (!permissionsOk) {
            if (hadPermissions) events.record(EventKind.PERMISSION_MISSING, "")
            publish()
            return
        }
        if (!bluetoothOn) {
            publish()
            return
        }

        if (CHBleManager.mScanning != CHScanStatus.Enable) ensureScan(now)

        // Callbacks can be missed; re-read the status the SDK holds.
        onSdkStatus(dev.deviceStatus.name)

        val status = sdkStatus
        if (status in CONNECTING_STATES && now - sdkStatusSince > STUCK_MILLIS) {
            events.record(EventKind.CONNECTION_STUCK, status ?: "")
            sdkStatusSince = now
            dev.disconnect { }
        }

        if (connection == ConnectionState.NO_SIGNAL &&
            now - noSignalSince > SCAN_RESTART_MILLIS &&
            now - lastScanRestartAt > SCAN_RESTART_MILLIS
        ) {
            lastScanRestartAt = now
            events.record(EventKind.SCAN_RESTARTED, "")
            CHBleManager.disableScan { }
            lastScanRequestAt = Long.MIN_VALUE / 2
            ensureScan(now)
        }
    }

    private fun ensureScan(now: Long) {
        if (now - lastScanRequestAt < SCAN_REQUEST_MIN_INTERVAL_MILLIS) return
        lastScanRequestAt = now
        CHBleManager.enableScan(false) { result ->
            result.onSuccess { post.launch { events.record(EventKind.SCAN_STARTED, "") } }
            result.onFailure { e -> post.launch { events.record(EventKind.SCAN_FAILED, safeErrorText(e)) } }
        }
    }

    private fun maybeConnect() {
        val dev = device ?: return
        if (!bluetoothOn || !permissionsOk) return
        val now = elapsed()
        if (now < nextConnectAt) return
        nextConnectAt = now + backoff.nextDelayMillis()
        events.record(EventKind.CONNECTING, "attempt ${backoff.attempts}")
        dev.connect { result ->
            result.onFailure { e -> post.launch { events.record(EventKind.CONNECT_FAILED, safeErrorText(e)) } }
        }
    }

    private fun publish() {
        val shown = when {
            !running -> ConnectionState.STOPPED
            !permissionsOk -> ConnectionState.NO_PERMISSION
            !bluetoothOn -> ConnectionState.BLUETOOTH_OFF
            else -> connection
        }
        _snapshot.value = LockSnapshot(
            connection = shown,
            lockState = if (shown == ConnectionState.READY) lockState else LockState.UNKNOWN,
            batteryPercent = batteryPercent,
            batteryVoltage = batteryVoltage,
            lastUpdatedAtMillis = lastUpdatedAt,
        )
    }

    private fun isBluetoothEnabled(): Boolean =
        appContext.getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled == true

    private fun hasBlePermissions(): Boolean = REQUIRED_PERMISSIONS.all {
        ContextCompat.checkSelfPermission(appContext, it) == PackageManager.PERMISSION_GRANTED
    }

    companion object {
        /** Shown in the lock's history as the operator. ASCII, at most 18 bytes. */
        private val HISTORY_TAG = "ble-lock-relay".toByteArray(Charsets.US_ASCII)

        private const val TICK_MILLIS = 2_000L
        private const val STUCK_MILLIS = 45_000L
        private const val SCAN_RESTART_MILLIS = 10 * 60_000L
        private const val SCAN_REQUEST_MIN_INTERVAL_MILLIS = 30_000L
        private val CONNECTING_STATES = setOf("BleConnecting", "WaitingGatt", "DiscoverServices", "BleLogining")

        /** What `CHBleManager.enableScan` checks on Android 12+. */
        val REQUIRED_PERMISSIONS = listOf(
            Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.BLUETOOTH_CONNECT,
            Manifest.permission.ACCESS_FINE_LOCATION,
        )

        fun describe(outcome: CommandOutcome): String = when (outcome) {
            is CommandOutcome.Confirmed -> "confirmed ${outcome.state.name}"
            is CommandOutcome.Rejected -> "rejected code ${outcome.resultCode} state ${outcome.lastState.name}"
            is CommandOutcome.NotSent -> "not sent: ${outcome.reason.name}"
            is CommandOutcome.Unknown -> "UNKNOWN: ${outcome.reason.name} last ${outcome.lastState.name}"
        }
    }
}
