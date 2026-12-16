package io.github.blelockrelay.relay

import android.app.Application
import co.candyhouse.sesame.ble.CHBleManager
import co.candyhouse.sesame.ble.CHBleSupport
import io.github.blelockrelay.relay.lock.NoCloudBleHost
import io.github.blelockrelay.relay.lock.RefusingKeyPersistence

class RelayApp : Application() {
    lateinit var runtime: RelayRuntime
        private set

    override fun onCreate() {
        super.onCreate()
        // No server: see NoCloudBleHost. The gateway tenant is only used by Hub/WiFi modules, which this app does not use.
        CHBleSupport.initialize(NoCloudBleHost, RefusingKeyPersistence, "")
        CHBleManager(applicationContext)
        runtime = RelayRuntime(this)
    }
}
