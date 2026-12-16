package io.github.blelockrelay.relay.net

import kotlinx.coroutines.flow.StateFlow

/**
 * How commands reach the relay. Only the Tailscale HTTP transport exists; another (MQTT, say) would implement
 * this and hand requests to the same [io.github.blelockrelay.protocol.RelayEndpoint]. Authentication is the
 * endpoint's job, not the transport's.
 */
interface CommandTransport {
    val state: StateFlow<TransportState>

    fun start()

    fun stop()
}

sealed interface TransportState {
    data object Stopped : TransportState

    /** Running, but there is no Tailscale address to listen on. Nothing is reachable. */
    data object NoTailnet : TransportState

    /** [host] is the relay's Tailscale IPv4 address. Shown on the relay's own screen only, never recorded. */
    data class Listening(val host: String, val port: Int) : TransportState

    /** Could not bind; tried again when the address changes. */
    data class Failed(val reason: String) : TransportState
}
