package io.github.blelockrelay.relay.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.blelockrelay.relay.RelayApp
import io.github.blelockrelay.relay.core.LockCommand
import io.github.blelockrelay.relay.lock.CommandSource
import io.github.blelockrelay.relay.lock.SesameLockClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Debug builds only, for testing with the screen off. Reachable from adb alone (DUMP permission).
 *
 *   adb shell am broadcast -n io.github.blelockrelay.relay/.debug.DebugCommandReceiver \
 *       -a io.github.blelockrelay.relay.debug.STATUS
 *   adb shell am broadcast -n io.github.blelockrelay.relay/.debug.DebugCommandReceiver \
 *       -a io.github.blelockrelay.relay.debug.LOCK
 *   adb shell am broadcast -n io.github.blelockrelay.relay/.debug.DebugCommandReceiver \
 *       -a io.github.blelockrelay.relay.debug.PAIRING_URI
 *
 * The answer is the broadcast's result data, which `am broadcast` prints. There is deliberately no unlock.
 * PAIRING_URI opens a pairing window, like the button on the screen, and answers with the QR's contents (which
 * include the one-time secret) so the dev client on a computer can pair without a camera.
 */
class DebugCommandReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val runtime = (context.applicationContext as RelayApp).runtime
        when (intent.action) {
            ACTION_STATUS -> {
                setResultCode(RESULT_OK)
                setResultData(status(runtime, runtime.lockClient.snapshot.value, runtime.relayRunning.value))
            }

            ACTION_LOCK -> {
                val pending = goAsync()
                CoroutineScope(Dispatchers.Default).launch {
                    try {
                        val outcome = runtime.lockClient.execute(LockCommand.LOCK, CommandSource.ADB_DEBUG)
                        pending.resultCode = RESULT_OK
                        pending.resultData = "lock: ${SesameLockClient.describe(outcome)} | " +
                            status(runtime, runtime.lockClient.snapshot.value, runtime.relayRunning.value)
                    } finally {
                        pending.finish()
                    }
                }
            }

            ACTION_PAIRING_URI -> {
                val info = runtime.startPairing()
                setResultCode(if (info != null) RESULT_OK else RESULT_UNSUPPORTED)
                setResultData(info?.toUri() ?: "not listening on Tailscale")
            }

            else -> {
                setResultCode(RESULT_UNSUPPORTED)
                setResultData("unsupported action")
            }
        }
    }

    // The address is left out on purpose: this output may end up in a terminal log.
    private fun serverState(runtime: io.github.blelockrelay.relay.RelayRuntime): String =
        when (val t = runtime.transport.state.value) {
            is io.github.blelockrelay.relay.net.TransportState.Listening -> "listening:${t.port}"
            is io.github.blelockrelay.relay.net.TransportState.Failed -> "failed"
            io.github.blelockrelay.relay.net.TransportState.NoTailnet -> "no-tailnet"
            io.github.blelockrelay.relay.net.TransportState.Stopped -> "stopped"
        }

    private fun status(runtime: io.github.blelockrelay.relay.RelayRuntime, s: io.github.blelockrelay.relay.core.LockSnapshot, running: Boolean): String =
        "relay=${if (running) "running" else "stopped"} unlock=${if (runtime.settings.unlockEnabled.value) "enabled" else "disabled"} " +
            "server=${serverState(runtime)} controllers=${runtime.controllers.all().count { !it.revoked }} connection=${s.connection.name} lock=${s.lockState.name} " +
            "battery=${s.batteryPercent ?: "-"}% voltage=${s.batteryVoltage ?: "-"} updatedAt=${s.lastUpdatedAtMillis ?: "-"}"

    private companion object {
        const val ACTION_STATUS = "io.github.blelockrelay.relay.debug.STATUS"
        const val ACTION_LOCK = "io.github.blelockrelay.relay.debug.LOCK"
        const val ACTION_PAIRING_URI = "io.github.blelockrelay.relay.debug.PAIRING_URI"
        const val RESULT_OK = 0
        const val RESULT_UNSUPPORTED = 1
    }
}
