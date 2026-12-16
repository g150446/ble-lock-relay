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
 *
 * The answer is the broadcast's result data, which `am broadcast` prints. There is deliberately no unlock.
 */
class DebugCommandReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val runtime = (context.applicationContext as RelayApp).runtime
        when (intent.action) {
            ACTION_STATUS -> {
                setResultCode(RESULT_OK)
                setResultData(status(runtime.lockClient.snapshot.value, runtime.relayRunning.value))
            }

            ACTION_LOCK -> {
                val pending = goAsync()
                CoroutineScope(Dispatchers.Default).launch {
                    try {
                        val outcome = runtime.lockClient.execute(LockCommand.LOCK, CommandSource.ADB_DEBUG)
                        pending.resultCode = RESULT_OK
                        pending.resultData = "lock: ${SesameLockClient.describe(outcome)} | " +
                            status(runtime.lockClient.snapshot.value, runtime.relayRunning.value)
                    } finally {
                        pending.finish()
                    }
                }
            }

            else -> {
                setResultCode(RESULT_UNSUPPORTED)
                setResultData("unsupported action")
            }
        }
    }

    private fun status(s: io.github.blelockrelay.relay.core.LockSnapshot, running: Boolean): String =
        "relay=${if (running) "running" else "stopped"} connection=${s.connection.name} lock=${s.lockState.name} " +
            "battery=${s.batteryPercent ?: "-"}% voltage=${s.batteryVoltage ?: "-"} updatedAt=${s.lastUpdatedAtMillis ?: "-"}"

    private companion object {
        const val ACTION_STATUS = "io.github.blelockrelay.relay.debug.STATUS"
        const val ACTION_LOCK = "io.github.blelockrelay.relay.debug.LOCK"
        const val RESULT_OK = 0
        const val RESULT_UNSUPPORTED = 1
    }
}
