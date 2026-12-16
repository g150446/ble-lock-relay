package io.github.blelockrelay.relay

import android.content.Context
import android.os.SystemClock
import io.github.blelockrelay.protocol.ControllerRecord
import io.github.blelockrelay.protocol.Crypto
import io.github.blelockrelay.protocol.EndpointEvent
import io.github.blelockrelay.protocol.PairingInfo
import io.github.blelockrelay.protocol.RelayEndpoint
import io.github.blelockrelay.relay.core.EventKind
import io.github.blelockrelay.relay.core.KeyLevel
import io.github.blelockrelay.relay.core.SesameKey
import io.github.blelockrelay.relay.lock.LockClient
import io.github.blelockrelay.relay.lock.SesameLockClient
import io.github.blelockrelay.relay.net.CommandTransport
import io.github.blelockrelay.relay.net.LockPortAdapter
import io.github.blelockrelay.relay.net.RelayHttpServer
import io.github.blelockrelay.relay.net.TailscaleAddressMonitor
import io.github.blelockrelay.relay.net.TransportState
import io.github.blelockrelay.relay.storage.ControllerRegistry
import io.github.blelockrelay.relay.storage.EventLogStore
import io.github.blelockrelay.relay.storage.KeyVault
import io.github.blelockrelay.relay.storage.KeyVaultException
import io.github.blelockrelay.relay.storage.RelayIdentity
import io.github.blelockrelay.relay.storage.RelaySettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What the screen may show about the stored key: no secret, no identifier. */
data class KeyInfo(val name: String?, val level: KeyLevel)

/** Holds the app's single instances. Created once in [RelayApp]. */
class RelayRuntime(context: Context) {
    val events = EventLogStore(context)
    val settings = RelaySettings(context)
    private val vault = KeyVault(context)
    val lockClient: LockClient = SesameLockClient(context, events, unlockAllowed = { settings.unlockEnabled.value })
    val controllers = ControllerRegistry(context)
    private val identity = RelayIdentity()
    val endpoint = RelayEndpoint(
        signer = identity,
        controllers = controllers,
        lock = LockPortAdapter(lockClient, unlockAllowed = { settings.unlockEnabled.value }),
        monotonicMillis = SystemClock::elapsedRealtime,
        onEvent = { event, detail -> events.record(eventKind(event), detail) },
    )
    val transport: CommandTransport = RelayHttpServer(endpoint, TailscaleAddressMonitor(context), events)

    /** Short form of this relay's id, for the screen. Public information. */
    val relayShortId: String get() = Crypto.shortId(endpoint.relayId)

    private val _keyInfo = MutableStateFlow<KeyInfo?>(null)
    val keyInfo: StateFlow<KeyInfo?> = _keyInfo.asStateFlow()

    /** True when a key file exists but could not be read. */
    private val _keyUnreadable = MutableStateFlow(false)
    val keyUnreadable: StateFlow<Boolean> = _keyUnreadable.asStateFlow()

    private val _relayRunning = MutableStateFlow(false)
    val relayRunning: StateFlow<Boolean> = _relayRunning.asStateFlow()

    init {
        readKey()?.let { key ->
            _keyInfo.value = KeyInfo(key.name, key.level)
            key.wipe()
        }
    }

    fun importKey(key: SesameKey) {
        vault.save(key)
        _keyInfo.value = KeyInfo(key.name, key.level)
        _keyUnreadable.value = false
        events.record(EventKind.KEY_IMPORTED, "level ${key.level.name}")
    }

    /** Deletes this app's copy of the key. The lock and the official app are not touched. Stop the relay first. */
    fun deleteKey() {
        vault.delete()
        _keyInfo.value = null
        _keyUnreadable.value = false
        events.record(EventKind.KEY_DELETED, "")
    }

    fun setUnlockEnabled(enabled: Boolean) {
        settings.setUnlockEnabled(enabled)
        events.record(EventKind.UNLOCK_SETTING, if (enabled) "enabled" else "disabled")
    }

    /** Called by RelayService. Returns false if there is no usable key. */
    fun startRelay(): Boolean {
        val key = readKey() ?: return false
        try {
            lockClient.start(key)
        } finally {
            key.wipe()
        }
        transport.start()
        _relayRunning.value = true
        return true
    }

    fun stopRelay() {
        transport.stop()
        lockClient.stop()
        _relayRunning.value = false
    }

    /**
     * Opens a five-minute pairing window and returns what the QR shows, or null if the relay is not listening
     * on Tailscale. Holds the one-time secret: show it, never record it.
     */
    fun startPairing(): PairingInfo? {
        val listening = transport.state.value as? TransportState.Listening ?: return null
        if (controllers.unreadable) return null
        val info = endpoint.startPairing(listening.host, listening.port)
        events.record(EventKind.PAIRING_STARTED, "")
        return info
    }

    fun cancelPairing() = endpoint.cancelPairing()

    fun revokeController(record: ControllerRecord) {
        if (controllers.revoke(record.id)) events.record(EventKind.CONTROLLER_REVOKED, Crypto.shortId(record.id))
    }

    private fun eventKind(event: EndpointEvent): EventKind = when (event) {
        EndpointEvent.PAIRED -> EventKind.PAIRED
        EndpointEvent.PAIRING_REJECTED -> EventKind.PAIRING_REJECTED
        EndpointEvent.REQUEST_REJECTED -> EventKind.REQUEST_REJECTED
        EndpointEvent.COMMAND_RECEIVED -> EventKind.REMOTE_COMMAND
    }

    private fun readKey(): SesameKey? = try {
        vault.load().also { _keyUnreadable.value = false }
    } catch (e: KeyVaultException) {
        _keyUnreadable.value = true
        events.record(EventKind.KEY_LOAD_FAILED, e.message ?: "")
        null
    }
}
