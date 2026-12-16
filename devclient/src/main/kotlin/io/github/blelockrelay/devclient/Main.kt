package io.github.blelockrelay.devclient

import io.github.blelockrelay.protocol.B64
import io.github.blelockrelay.protocol.ChallengeRequest
import io.github.blelockrelay.protocol.ChallengeResponse
import io.github.blelockrelay.protocol.CommandRequest
import io.github.blelockrelay.protocol.CommandResponse
import io.github.blelockrelay.protocol.ControllerSide
import io.github.blelockrelay.protocol.Crypto
import io.github.blelockrelay.protocol.PROTOCOL_VERSION
import io.github.blelockrelay.protocol.PairRequest
import io.github.blelockrelay.protocol.PairResponse
import io.github.blelockrelay.protocol.PairingInfo
import io.github.blelockrelay.protocol.ProtocolJson
import io.github.blelockrelay.protocol.RemoteCommand
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import java.security.KeyFactory
import java.security.PrivateKey
import java.security.spec.PKCS8EncodedKeySpec
import java.time.Duration
import java.util.Properties
import kotlin.system.exitProcess

/*
 * Development client for the Mac. Pairs through adb (debug relay builds only) and then talks to the relay over
 * Tailscale. It can read the status and lock. It cannot unlock: it pairs without an unlock key, and there is
 * no unlock command. Never prints the relay's address or any key.
 */

private const val USAGE = """usage: devclient <command>
  pair [name]   pair with the relay through adb (ANDROID_SERIAL must name the relay phone)
  status        show the lock's state
  lock          lock the door
  probe <kind>  send a request that the relay must refuse; kinds: tamper, replay, expired, unlock, browser
  forget        delete this client's key and pairing"""

private val configDir: Path = Path.of(System.getProperty("user.home"), ".config", "ble-lock-relay-dev")
private val configFile: Path = configDir.resolve("controller.properties")
private val http: HttpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build()

fun main(args: Array<String>) {
    val code = try {
        when (args.firstOrNull()) {
            "pair" -> pair(args.getOrNull(1) ?: "devclient")
            "status" -> command(RemoteCommand.STATUS)
            "lock" -> command(RemoteCommand.LOCK)
            "probe" -> probe(args.getOrNull(1) ?: "")
            "forget" -> forget()
            else -> {
                System.err.println(USAGE)
                2
            }
        }
    } catch (e: DevClientException) {
        System.err.println("error: ${e.message}")
        1
    } catch (e: java.io.IOException) {
        System.err.println("error: network (${e.javaClass.simpleName})")
        1
    }
    exitProcess(code)
}

private class DevClientException(message: String) : Exception(message)

private class Config(
    val host: String,
    val port: Int,
    val relayPublicKey: String,
    val controllerId: String,
    val statusKey: PrivateKey,
) {
    val relayId: String get() = Crypto.idOf(relayPublicKey)
}

// --- pairing -------------------------------------------------------------------------------------------------

private fun pair(name: String): Int {
    if (Files.exists(configFile)) throw DevClientException("already paired; run 'forget' first")
    val serial = System.getenv("ANDROID_SERIAL")
    if (serial.isNullOrBlank()) throw DevClientException("set ANDROID_SERIAL to the relay phone, so no other device is touched")
    val info = PairingInfo.parse(pairingUriFromAdb()) ?: throw DevClientException("the relay's answer is not a pairing URI")

    val statusKey = Crypto.newKeyPair()
    // No unlock key: this client must never be able to unlock.
    val req = ControllerSide.pairRequest(info, name, statusKey, unlockKey = null)
    val (status, body) = post(info.host, info.port, "/v1/pair", ProtocolJson.encodeToString(PairRequest.serializer(), req))
    if (status != 200) throw DevClientException("pairing refused (HTTP $status ${errorCode(body)})")
    val resp = ProtocolJson.decodeFromString(PairResponse.serializer(), body)
    if (!ControllerSide.checkPairResponse(info, req, resp)) throw DevClientException("the relay's answer is not signed by the relay in the QR")

    save(Config(info.host, info.port, info.relayPublicKey, resp.controllerId, statusKey.private))
    println("paired: controller ${Crypto.shortId(resp.controllerId)} with relay ${Crypto.shortId(info.relayId)} (status and lock only)")
    return 0
}

private fun pairingUriFromAdb(): String {
    val p = ProcessBuilder(
        "adb", "shell", "am", "broadcast",
        "-n", "io.github.blelockrelay.relay/.debug.DebugCommandReceiver",
        "-a", "io.github.blelockrelay.relay.debug.PAIRING_URI",
    ).redirectErrorStream(true).start()
    val out = p.inputStream.bufferedReader().readText()
    if (p.waitFor() != 0) throw DevClientException("adb failed")
    // "Broadcast completed: result=0, data="blr://pair?...""
    val m = Regex("""result=(-?\d+), data="([^"]*)"""").find(out) ?: throw DevClientException("no answer from the relay app (debug build installed?)")
    if (m.groupValues[1] != "0") throw DevClientException("relay: ${m.groupValues[2].take(60)}")
    return m.groupValues[2]
}

// --- commands ------------------------------------------------------------------------------------------------

private fun command(command: RemoteCommand): Int {
    val cfg = load()
    val req = ControllerSide.commandRequest(cfg.relayId, cfg.controllerId, command, challenge(cfg), cfg.statusKey)
    val (status, body) = post(cfg.host, cfg.port, "/v1/command", ProtocolJson.encodeToString(CommandRequest.serializer(), req))
    if (status != 200) throw DevClientException("refused (HTTP $status ${errorCode(body)})")
    val resp = ProtocolJson.decodeFromString(CommandResponse.serializer(), body)
    if (!ControllerSide.checkCommandResponse(cfg.relayPublicKey, req, resp)) {
        throw DevClientException("answer failed the signature check: not trusted")
    }
    val battery = if (resp.batteryPercent >= 0) "${resp.batteryPercent}%" else "-"
    println("${resp.command}: ${resp.result}${if (resp.reason.isNotEmpty()) " (${resp.reason})" else ""}  lock=${resp.lockState} connection=${resp.connection} battery=$battery  [signature ok]")
    return if (resp.result == "ok" || resp.result == "locked") 0 else 3
}

private fun challenge(cfg: Config): String {
    val (status, body) = post(cfg.host, cfg.port, "/v1/challenge", ProtocolJson.encodeToString(ChallengeRequest.serializer(), ChallengeRequest(PROTOCOL_VERSION, cfg.relayId, cfg.controllerId)))
    if (status != 200) throw DevClientException("challenge refused (HTTP $status ${errorCode(body)})")
    return ProtocolJson.decodeFromString(ChallengeResponse.serializer(), body).challenge
}

/** Requests the relay must refuse. Each uses STATUS (or an unlock that cannot be authorized), so nothing moves. */
private fun probe(kind: String): Int {
    val cfg = load()
    fun send(req: CommandRequest, headers: Map<String, String> = emptyMap()) =
        post(cfg.host, cfg.port, "/v1/command", ProtocolJson.encodeToString(CommandRequest.serializer(), req), headers)

    fun status() = ControllerSide.commandRequest(cfg.relayId, cfg.controllerId, RemoteCommand.STATUS, challenge(cfg), cfg.statusKey)

    val (code, body) = when (kind) {
        "tamper" -> {
            val req = status()
            val sig = B64.decode(req.sig)!!
            sig[sig.size - 1] = (sig[sig.size - 1].toInt() xor 1).toByte()
            send(req.copy(sig = B64.encode(sig)))
        }
        "replay" -> {
            val req = status()
            val first = send(req)
            if (first.first != 200) throw DevClientException("the first (valid) request already failed: HTTP ${first.first}")
            send(req)
        }
        "expired" -> {
            val req = status()
            println("waiting 35 s for the challenge to expire…")
            Thread.sleep(35_000)
            send(req)
        }
        // Signed with the status key: this client has no unlock key, and the relay must refuse.
        "unlock" -> send(ControllerSide.commandRequest(cfg.relayId, cfg.controllerId, RemoteCommand.UNLOCK, challenge(cfg), cfg.statusKey))
        "browser" -> send(status(), mapOf("Origin" to "http://example.invalid"))
        else -> {
            System.err.println(USAGE)
            return 2
        }
    }
    val refused = code in 400..499
    println("probe $kind: HTTP $code ${errorCode(body)} -> ${if (refused) "refused (PASS)" else "ACCEPTED (FAIL)"}")
    return if (refused) 0 else 4
}

private fun forget(): Int {
    Files.deleteIfExists(configFile)
    println("forgotten. Revoke this client on the relay's screen too.")
    return 0
}

// --- plumbing ------------------------------------------------------------------------------------------------

private fun post(host: String, port: Int, path: String, json: String, headers: Map<String, String> = emptyMap()): Pair<Int, String> {
    val builder = HttpRequest.newBuilder(URI("http", null, host, port, path, null, null))
        .timeout(Duration.ofSeconds(25))
        .header("Content-Type", "application/json")
        .POST(HttpRequest.BodyPublishers.ofString(json))
    headers.forEach { (k, v) -> builder.header(k, v) }
    val resp = try {
        http.send(builder.build(), HttpResponse.BodyHandlers.ofString())
    } catch (e: java.net.ConnectException) {
        throw DevClientException("cannot reach the relay (is Tailscale up on both, and the relay running?)")
    } catch (e: java.net.http.HttpTimeoutException) {
        throw DevClientException("the relay did not answer in time")
    }
    return resp.statusCode() to resp.body()
}

private fun errorCode(body: String): String = Regex(""""error":"([a-z_]+)"""").find(body)?.groupValues?.get(1) ?: ""

private fun save(cfg: Config) {
    Files.createDirectories(configDir)
    Files.setPosixFilePermissions(configDir, PosixFilePermissions.fromString("rwx------"))
    val props = Properties().apply {
        setProperty("host", cfg.host)
        setProperty("port", cfg.port.toString())
        setProperty("relayPublicKey", cfg.relayPublicKey)
        setProperty("controllerId", cfg.controllerId)
        setProperty("statusKey", B64.encode(cfg.statusKey.encoded))
    }
    val tmp = configDir.resolve("controller.properties.tmp")
    Files.deleteIfExists(tmp)
    Files.createFile(tmp, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")))
    Files.newOutputStream(tmp).use { props.store(it, "ble-lock-relay dev client: private key, keep this file private") }
    Files.move(tmp, configFile, java.nio.file.StandardCopyOption.ATOMIC_MOVE, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
}

private fun load(): Config {
    if (!Files.exists(configFile)) throw DevClientException("not paired; run 'pair' first")
    val props = Properties().apply { Files.newInputStream(configFile).use { load(it) } }
    fun get(k: String) = props.getProperty(k) ?: throw DevClientException("config is missing $k; run 'forget' and pair again")
    val keyBytes = B64.decode(get("statusKey")) ?: throw DevClientException("config key is damaged")
    val key = KeyFactory.getInstance("EC").generatePrivate(PKCS8EncodedKeySpec(keyBytes))
    return Config(get("host"), get("port").toInt(), get("relayPublicKey"), get("controllerId"), key)
}

