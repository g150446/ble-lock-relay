package io.github.blelockrelay.relay.storage

import android.content.Context
import android.util.AtomicFile
import io.github.blelockrelay.protocol.ControllerRecord
import io.github.blelockrelay.protocol.ControllerStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException

/**
 * Paired controllers: ids, names and public keys only. A JSON file in `noBackupFilesDir`, written atomically
 * before a change is reported, so a restart never forgets a revocation.
 */
class ControllerRegistry(context: Context) : ControllerStore {

    private val file = AtomicFile(File(context.noBackupFilesDir, "controllers.json"))
    private val records = LinkedHashMap<String, ControllerRecord>()
    private val _list = MutableStateFlow<List<ControllerRecord>>(emptyList())
    val list: StateFlow<List<ControllerRecord>> = _list.asStateFlow()

    /** True if the file existed but could not be read. Nothing is accepted from an unreadable registry. */
    var unreadable = false
        private set

    init {
        load()
    }

    @Synchronized override fun find(id: String): ControllerRecord? = records[id]

    @Synchronized override fun all(): List<ControllerRecord> = records.values.toList()

    @Synchronized override fun add(record: ControllerRecord): Boolean {
        if (unreadable || records.containsKey(record.id)) return false
        records[record.id] = record
        if (!save()) {
            records.remove(record.id)
            return false
        }
        return true
    }

    @Synchronized override fun revoke(id: String): Boolean {
        val r = records[id] ?: return false
        records[id] = r.copy(revoked = true)
        if (!save()) {
            records[id] = r
            return false
        }
        return true
    }

    private fun load() {
        if (!file.baseFile.exists()) return
        try {
            val array = JSONArray(String(file.readFully(), Charsets.UTF_8))
            for (i in 0 until array.length()) {
                val o = array.getJSONObject(i)
                val r = ControllerRecord(
                    id = o.getString("id"),
                    name = o.getString("name"),
                    statusKey = o.getString("statusKey"),
                    unlockKey = if (o.isNull("unlockKey")) null else o.getString("unlockKey"),
                    pairedAtEpochMillis = o.getLong("pairedAt"),
                    revoked = o.getBoolean("revoked"),
                )
                records[r.id] = r
            }
        } catch (_: IOException) {
            markUnreadable()
        } catch (_: JSONException) {
            markUnreadable()
        }
        _list.value = records.values.toList()
    }

    private fun markUnreadable() {
        records.clear()
        unreadable = true
    }

    private fun save(): Boolean {
        val array = JSONArray()
        for (r in records.values) {
            array.put(
                JSONObject()
                    .put("id", r.id)
                    .put("name", r.name)
                    .put("statusKey", r.statusKey)
                    .put("unlockKey", r.unlockKey ?: JSONObject.NULL)
                    .put("pairedAt", r.pairedAtEpochMillis)
                    .put("revoked", r.revoked),
            )
        }
        val out = try {
            file.startWrite()
        } catch (_: IOException) {
            return false
        }
        return try {
            out.write(array.toString().toByteArray(Charsets.UTF_8))
            file.finishWrite(out)
            _list.value = records.values.toList()
            true
        } catch (_: IOException) {
            file.failWrite(out)
            false
        }
    }
}
