package io.github.blelockrelay.controller

import io.github.blelockrelay.protocol.PairingInfo

/** The app connects only to an IPv4 literal in 100.64.0.0/10, the range Tailscale assigns. */
object HostPolicy {
    fun isTailscaleAddress(host: String): Boolean {
        if (!PairingInfo.isIpv4Literal(host)) return false
        val parts = host.split('.').map(String::toInt)
        return parts[0] == 100 && parts[1] in 64..127
    }
}
