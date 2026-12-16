package io.github.blelockrelay.controller

import android.content.Context
import android.util.AtomicFile
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException

/** Which relay this phone is paired with. Public information only: the private keys stay in Keystore. */
data class Pairing(
    val host: String,
    val port: Int,
    val relayPublicKey: String,
    val relayId: String,
    val controllerId: String,
    val name: String,
) {
    override fun toString(): String = "Pairing(host=<redacted>, port=$port)"
}

class PairingStore(context: Context) {
    private val file = AtomicFile(File(context.noBackupFilesDir, "pairing.json"))

    fun load(): Pairing? {
        if (!file.baseFile.exists()) return null
        return try {
            val o = JSONObject(String(file.readFully(), Charsets.UTF_8))
            Pairing(
                host = o.getString("host"),
                port = o.getInt("port"),
                relayPublicKey = o.getString("relayPublicKey"),
                relayId = o.getString("relayId"),
                controllerId = o.getString("controllerId"),
                name = o.getString("name"),
            )
        } catch (_: IOException) {
            null
        } catch (_: JSONException) {
            null
        }
    }

    fun save(p: Pairing) {
        val o = JSONObject()
            .put("host", p.host)
            .put("port", p.port)
            .put("relayPublicKey", p.relayPublicKey)
            .put("relayId", p.relayId)
            .put("controllerId", p.controllerId)
            .put("name", p.name)
        val out = file.startWrite()
        try {
            out.write(o.toString().toByteArray(Charsets.UTF_8))
            file.finishWrite(out)
        } catch (e: IOException) {
            file.failWrite(out)
            throw e
        }
    }

    fun delete() {
        file.delete()
    }
}
