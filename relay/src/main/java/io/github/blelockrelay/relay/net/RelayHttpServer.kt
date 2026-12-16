package io.github.blelockrelay.relay.net

import io.github.blelockrelay.protocol.ErrorCodes
import io.github.blelockrelay.protocol.ErrorResponse
import io.github.blelockrelay.protocol.ProtocolJson
import io.github.blelockrelay.protocol.RelayEndpoint
import io.github.blelockrelay.protocol.Reply
import io.github.blelockrelay.relay.core.EventKind
import io.github.blelockrelay.relay.core.EventSink
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.request.contentType
import io.ktor.server.request.receiveChannel
import io.ktor.server.response.header
import io.ktor.server.response.respondText
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * HTTP on the Tailscale address only, fixed port [PORT]. Three POST routes, JSON bodies of at most
 * [RelayEndpoint.MAX_BODY_CHARS] bytes; browser requests (any Origin header) are refused. No TLS: the tailnet
 * encrypts, and every command is signed and checked by [RelayEndpoint] whatever the network.
 */
class RelayHttpServer(
    private val endpoint: RelayEndpoint,
    private val addresses: TailscaleAddressMonitor,
    private val events: EventSink,
) : CommandTransport {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private val _state = MutableStateFlow<TransportState>(TransportState.Stopped)
    override val state: StateFlow<TransportState> = _state.asStateFlow()

    private var watcher: Job? = null
    private var server: EmbeddedServer<*, *>? = null

    override fun start() {
        scope.launch {
            if (watcher != null) return@launch
            addresses.start()
            _state.value = TransportState.NoTailnet
            watcher = scope.launch { addresses.address.collect(::rebind) }
        }
    }

    override fun stop() {
        scope.launch {
            watcher?.cancel()
            watcher = null
            addresses.stop()
            unbind()
            endpoint.cancelPairing()
            _state.value = TransportState.Stopped
        }
    }

    private fun rebind(host: String?) {
        unbind()
        if (host == null) {
            endpoint.cancelPairing()
            _state.value = TransportState.NoTailnet
            return
        }
        try {
            server = embeddedServer(CIO, port = PORT, host = host) {
                routing {
                    post("/v1/pair") { handle(call) { body, source -> endpoint.pair(body, source) } }
                    post("/v1/challenge") { handle(call) { body, source -> endpoint.challenge(body, source) } }
                    post("/v1/command") { handle(call) { body, source -> endpoint.command(body, source) } }
                }
            }.start(wait = false)
            _state.value = TransportState.Listening(host, PORT)
            events.record(EventKind.SERVER_LISTENING, "port $PORT")
        } catch (e: Exception) {
            unbind()
            _state.value = TransportState.Failed(e.javaClass.simpleName)
            events.record(EventKind.SERVER_FAILED, e.javaClass.simpleName)
        }
    }

    private fun unbind() {
        val s = server ?: return
        server = null
        try {
            s.stop(gracePeriodMillis = 500, timeoutMillis = 2_000)
        } catch (_: Exception) {
            // Already gone.
        }
        events.record(EventKind.SERVER_STOPPED, "")
    }

    private suspend fun handle(call: ApplicationCall, process: suspend (String, String) -> Reply) {
        call.response.header(HttpHeaders.CacheControl, "no-store")
        // A browser on the tailnet could otherwise be made to post here. Apps and the dev client send no Origin.
        if (call.request.headers[HttpHeaders.Origin] != null) return respond(call, 403, ErrorCodes.FORBIDDEN)
        if (call.request.contentType().withoutParameters() != ContentType.Application.Json) {
            return respond(call, 415, ErrorCodes.UNSUPPORTED_MEDIA_TYPE)
        }
        val declared = call.request.headers[HttpHeaders.ContentLength]?.toLongOrNull()
        if (declared != null && declared > RelayEndpoint.MAX_BODY_CHARS) return respond(call, 413, ErrorCodes.TOO_LARGE)
        val body = readLimited(call) ?: return respond(call, 413, ErrorCodes.TOO_LARGE)
        // The address is used for rate limiting in memory and is never recorded.
        val reply = process(body, call.request.local.remoteAddress)
        call.respondText(reply.body, ContentType.Application.Json, HttpStatusCode.fromValue(reply.status))
    }

    /** The body as UTF-8, or null if it is longer than the limit. */
    private suspend fun readLimited(call: ApplicationCall): String? {
        val channel = call.receiveChannel()
        val buf = ByteArray(RelayEndpoint.MAX_BODY_CHARS + 1)
        var n = 0
        while (n < buf.size) {
            val r = channel.readAvailable(buf, n, buf.size - n)
            if (r < 0) break
            n += r
        }
        if (n > RelayEndpoint.MAX_BODY_CHARS) return null
        return String(buf, 0, n, Charsets.UTF_8)
    }

    private suspend fun respond(call: ApplicationCall, status: Int, code: String) {
        call.respondText(
            ProtocolJson.encodeToString(ErrorResponse.serializer(), ErrorResponse(code)),
            ContentType.Application.Json,
            HttpStatusCode.fromValue(status),
        )
    }

    companion object {
        const val PORT = 48620
    }
}
