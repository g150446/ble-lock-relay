package io.github.blelockrelay.relay.lock

import co.candyhouse.sesame.ble.CHBleHost
import co.candyhouse.sesame.ble.CHDevice
import co.candyhouse.sesame.ble.CHKeyPersistence
import co.candyhouse.sesame.ble.CHRegistrationResult
import co.candyhouse.sesame.utils.CHResult
import co.candyhouse.sesame.utils.HttpResponseCallback

/**
 * The SDK's backend, without any server. Everything that would register, sign, upload or change the
 * lock fails or does nothing.
 *
 * - `isNetworkAvailable` is false, so history is never uploaded and restricted keys never try a server.
 * - `registerOs2`/`registerOs3` fail, so a stray `register` cannot complete.
 * - Battery percentage is computed locally (BatteryEstimate), so `postBatteryData` fails.
 */
internal object NoCloudBleHost : CHBleHost {
    override fun isNetworkAvailable(): Boolean = false
    override fun shouldUploadHistory(deviceId: String): Boolean = false

    override fun signGuestKey(deviceId: String, token: String, secretKey: String, onResponse: CHResult<String>) =
        onResponse(Result.failure(UnsupportedOperationException("restricted keys are not supported")))

    override fun updateDeviceFirmwareVersion(deviceUUID: String, versionTag: String, onResponse: CHResult<Any>) =
        onResponse(Result.failure(UnsupportedOperationException("no backend")))

    override fun postSS2History(deviceID: String, hisHex: String, onResponse: CHResult<Any>) =
        onResponse(Result.failure(UnsupportedOperationException("no backend")))

    override fun postOS3History(deviceID: String, hisHex: String, onResponse: CHResult<Any>) =
        onResponse(Result.failure(UnsupportedOperationException("no backend")))

    override fun postBatteryData(deviceID: String, payloadString: String, onResponse: CHResult<Any>) =
        onResponse(Result.failure(UnsupportedOperationException("no backend")))

    override fun registerOs2(
        deviceId: String,
        appKey: String,
        nonce: String,
        registrationKey: String,
        productType: String,
        onResponse: CHResult<CHRegistrationResult>,
    ) = onResponse(Result.failure(UnsupportedOperationException("registration is disabled")))

    override fun registerOs3(deviceId: String, productType: String, publicKey: String, onResponse: CHResult<Any>) =
        onResponse(Result.failure(UnsupportedOperationException("registration is disabled")))
}

/**
 * The SDK calls this only from `register`, `setHistoryTag` and `dropKey`, none of which this app uses.
 * The key lives in KeyVault instead; both calls refuse.
 */
internal object RefusingKeyPersistence : CHKeyPersistence {
    override fun insert(device: CHDevice, onResponse: HttpResponseCallback<String>) =
        onResponse(Result.failure(UnsupportedOperationException("keys are stored by KeyVault")))

    override fun deleteByDeviceId(deviceId: String, onResponse: HttpResponseCallback<Int>) =
        onResponse(Result.failure(UnsupportedOperationException("keys are stored by KeyVault")))
}
