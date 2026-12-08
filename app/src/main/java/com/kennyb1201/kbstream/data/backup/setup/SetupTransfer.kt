package com.kennyb1201.kbstream.data.backup.setup

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.util.Log
import com.kennyb1201.kbstream.data.backup.BackupManager
import com.kennyb1201.kbstream.data.settings.prefs.Prefs
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/**
 * The QR setup transfer's Android half (spec 2026-12-08, F-QR).
 *
 * Two roles, one package:
 *
 *  - the NEW device shows a QR and runs [SetupHost]: it advertises a service
 *    named after its own device id and accepts exactly one framed payload,
 *    after which the code is dead;
 *  - the SET-UP device reads that QR ([SetupTransfer.offerLink]) and, once the
 *    viewer approves, runs [SetupTransfer.approve]: it exports the existing
 *    backup document, seals it under the code and the device id, and posts it.
 *
 * The rules live in [SetupPairingRules] and are tested on the JVM. What is left
 * here is transport and state, and the two constraints that shaped it:
 *
 *  - nothing transfers before approval, and approval happens on the set-up
 *    device, so a link arriving in a notification cannot move a household's
 *    setup without a person saying yes;
 *  - every failure is named ([SetupPairingRules.Failure]) and says whether
 *    anything changed. A socket that times out is "not answering on this
 *    network", not a spinner.
 *
 * Nothing here binds a cloud relay. The payload crosses the LAN the two devices
 * already share, which is why an off-network attempt is a message rather than a
 * queue: a transfer that cannot reach the peer has nothing to fall back on yet.
 */
internal object SetupTransfer {

    private const val TAG = "SetupTransfer"
    private const val PREFS = "kbstream_setup"
    private const val KEY_DEVICE_ID = "device_id"

    /** How long one framed read/write may take before it is a failed transfer. */
    private const val SOCKET_TIMEOUT_MS = 8_000

    /** Connecting to a device NSD just resolved; a sleeping box never answers. */
    private const val CONNECT_TIMEOUT_MS = 5_000

    /** How long a scan may look for the device before it says "not on this network". */
    private const val DISCOVERY_WINDOW_MS = 12_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // ── the new device ─────────────────────────────────────────────────────

    /**
     * One displayed code and how far the transfer got.
     *
     * [phase] is the screen's whole state machine: WAITING draws the QR and the
     * countdown, DONE replaces both with the summary, FAILED keeps the code
     * usable so REGENERATE is a retry rather than a restart.
     */
    data class Session(
        val code: String,
        val deviceId: String,
        val issuedAtMs: Long,
        val phase: Phase = Phase.WAITING,
        val summary: String = "",
        val failure: SetupPairingRules.Failure? = null
    ) {
        enum class Phase { WAITING, DONE, FAILED }

        /** True while the code may still be used (the QR is worth showing). */
        fun isLive(nowMs: Long): Boolean =
            phase == Phase.WAITING && !SetupPairingRules.isExpired(issuedAtMs, nowMs)
    }

    private val _session = MutableStateFlow<Session?>(null)

    /** The code on screen, or null when the sheet is closed. */
    val session: StateFlow<Session?> = _session.asStateFlow()

    /**
     * Starts (or restarts) the displayed attempt on the new device.
     *
     * Regenerating is the same call: a fresh code invalidates the old one by
     * replacement, which is the only way a dead code comes back to life - it
     * never does.
     */
    fun begin(context: Context, nowMs: Long = System.currentTimeMillis()): Session {
        val app = context.applicationContext
        val deviceId = deviceId(app)
        val fresh = Session(
            code = SetupPairingRules.newCode(),
            deviceId = deviceId,
            issuedAtMs = nowMs
        )
        SetupHost.start(app, deviceId)
        // A code on a device with no LAN is a QR that cannot be honoured, so it
        // says so on the sheet instead of waiting five minutes for nothing.
        val shown = if (SetupHost.isListening()) {
            fresh
        } else {
            fresh.copy(
                phase = Session.Phase.FAILED,
                failure = SetupPairingRules.Failure.NO_NETWORK
            )
        }
        _session.value = shown
        Log.i(TAG, "setup code shown for $deviceId")
        return shown
    }

    /** The sheet closed, or the code was abandoned: stop listening. */
    fun end(context: Context) {
        SetupHost.stop(context)
        _session.value = null
    }

    /** The same device id across the sheet, the QR and the sealed envelope. */
    fun deviceId(context: Context): String {
        val store = Prefs.file(context.applicationContext, PREFS)
        store.getString(KEY_DEVICE_ID, null)?.takeIf { it.isNotBlank() }?.let { return it }
        val fresh = "kb-" + UUID.randomUUID().toString().replace("-", "").take(8)
        runCatching { store.edit().putString(KEY_DEVICE_ID, fresh).apply() }
        return fresh
    }

    /** What the approval screen names: the device's own model, which is what a viewer calls it. */
    fun deviceName(): String {
        val clean = Build.MODEL?.trim()?.replace(Regex("\\s+"), " ").orEmpty()
        return clean.ifEmpty { "KBStream device" }
    }

    /**
     * Consumes the live code for [offered] on [deviceId], or names why not.
     *
     * Called by the host the moment a payload opens, so the code is spent
     * BEFORE the import starts: a second push racing the first cannot restore
     * twice, and a failure after this point keeps the failure, not the code.
     */
    internal fun consume(
        deviceId: String,
        offeredCode: String?,
        nowMs: Long = System.currentTimeMillis()
    ): SetupPairingRules.Failure? {
        val current = _session.value ?: return SetupPairingRules.Failure.REFUSED
        if (current.deviceId != deviceId) return SetupPairingRules.Failure.REFUSED
        if (current.phase != Session.Phase.WAITING) return SetupPairingRules.Failure.REFUSED
        if (SetupPairingRules.isExpired(current.issuedAtMs, nowMs)) {
            _session.value = current.copy(failure = SetupPairingRules.Failure.EXPIRED)
            return SetupPairingRules.Failure.EXPIRED
        }
        if (!SetupPairingRules.codeAccepts(current.code, current.issuedAtMs, nowMs, offeredCode)) {
            return SetupPairingRules.Failure.REFUSED
        }
        _session.value = current.copy(phase = Session.Phase.DONE)
        return null
    }

    /** The import finished: what landed, and what this device still owes. */
    internal fun landed(deviceId: String, summary: String) {
        val current = _session.value ?: return
        if (current.deviceId != deviceId) return
        _session.value = current.copy(phase = Session.Phase.DONE, summary = summary)
    }

    /** The import refused the payload, or the socket failed after consuming. */
    internal fun failed(deviceId: String, failure: SetupPairingRules.Failure) {
        val current = _session.value ?: return
        if (current.deviceId != deviceId) return
        _session.value = current.copy(phase = Session.Phase.FAILED, failure = failure)
    }

    // ── the set-up device ──────────────────────────────────────────────────

    /**
     * A scanned code and the device it names, once that device has answered.
     *
     * [host] and [port] are NOT in the QR: they are resolved over NSD at
     * approval time, so a QR photographed on one network is a dead code rather
     * than an address to probe, and the link carries a code and a device id and
     * nothing else.
     */
    data class Approval(
        val code: String,
        val deviceId: String,
        val deviceName: String,
        val host: String,
        val port: Int,
        val phase: Phase = Phase.READY,
        val summary: String = "",
        val failure: SetupPairingRules.Failure? = null
    ) {
        enum class Phase { SEARCHING, READY, SENDING, DONE, FAILED }
    }

    private val _approval = MutableStateFlow<Approval?>(null)

    /** The request waiting for Approve/Deny, or null when there is none. */
    val approval: StateFlow<Approval?> = _approval.asStateFlow()

    /** A transfer that stopped for a named reason. */
    class SetupFailure(val failure: SetupPairingRules.Failure) : Exception(failure.message)

    /**
     * Takes a `kbstream://setup?code=…&device=…` link (a scanned QR) and starts
     * looking for the device it names.
     *
     * Returns false for anything that is not this protocol, so the caller can
     * leave a link it does not understand to whatever else routes it. The
     * found device is published through [approval]; nothing is sent until
     * [approve] runs.
     */
    fun offerLink(context: Context, link: String?): Boolean {
        val request = SetupPairingRules.parse(link) ?: return false
        val app = context.applicationContext
        if (request.deviceId == deviceId(app)) {
            // Scanning your own QR is not a transfer; naming it is kinder than
            // searching for a device this phone already is.
            _approval.value = Approval(
                code = request.code,
                deviceId = request.deviceId,
                deviceName = deviceName(),
                host = "",
                port = 0,
                phase = Approval.Phase.FAILED,
                failure = SetupPairingRules.Failure.REFUSED
            )
            return true
        }
        _approval.value = Approval(
            code = request.code,
            deviceId = request.deviceId,
            deviceName = "the new device",
            host = "",
            port = 0,
            phase = Approval.Phase.SEARCHING
        )
        scope.launch { search(app, request) }
        return true
    }

    private suspend fun search(context: Context, request: SetupPairingRules.Request) {
        val found = withTimeoutOrNull(DISCOVERY_WINDOW_MS) { discover(context, request.deviceId) }
        val current = _approval.value
        if (current == null || current.code != request.code) return
        if (found == null) {
            _approval.value = current.copy(
                phase = Approval.Phase.FAILED,
                failure = SetupPairingRules.Failure.WRONG_NETWORK
            )
            return
        }
        _approval.value = current.copy(
            deviceName = found.name.ifBlank { "the new device" },
            host = found.host,
            port = found.port,
            phase = Approval.Phase.READY
        )
    }

    /** The viewer said no: forget the request, send nothing. */
    fun deny() {
        _approval.value = null
    }

    /** The sheet was closed after a result: forget it (a later link starts over). */
    fun dismissApproval() {
        _approval.value = null
    }

    /**
     * The viewer approved: export, seal, post.
     *
     * The export is the SAME document the file path writes (see
     * [BackupManager.exportJson]); the seal is keyed by the code and the target
     * device id. Returns the new device's summary sentence on success and
     * throws [SetupFailure] with a named reason otherwise - every branch ends in
     * a message the screen can show, never in a spinner.
     */
    suspend fun approve(context: Context): String {
        val current = _approval.value ?: throw SetupFailure(SetupPairingRules.Failure.REFUSED)
        if (current.phase != Approval.Phase.READY) {
            throw SetupFailure(current.failure ?: SetupPairingRules.Failure.REFUSED)
        }
        val app = context.applicationContext
        _approval.value = current.copy(phase = Approval.Phase.SENDING)
        return try {
            // The export reads Room and the post writes a socket: neither may
            // run on the caller's thread, which is the dialog's Main scope.
            withContext(Dispatchers.IO) { sendNow(app, current) }
        } catch (failure: SetupFailure) {
            _approval.value = current.copy(phase = Approval.Phase.FAILED, failure = failure.failure)
            throw failure
        } catch (error: Exception) {
            val named = SetupPairingRules.Failure.WRONG_NETWORK
            _approval.value = current.copy(phase = Approval.Phase.FAILED, failure = named)
            throw SetupFailure(named)
        }
    }

    private suspend fun sendNow(context: Context, current: Approval): String {
        run {
            val payload = BackupManager.exportJson(context)
            if (payload.length > SetupPairingRules.MAX_PAYLOAD_CHARS) {
                throw SetupFailure(SetupPairingRules.Failure.TOO_LARGE)
            }
            val sealed = SetupPairingRules.seal(payload, current.code, current.deviceId)
            val reply = post(current.host, current.port, current.code, current.deviceId, sealed)
            _approval.value = current.copy(phase = Approval.Phase.DONE, summary = reply)
            Log.i(TAG, "setup sent to ${current.deviceId}")
            reply
        }
    }

    /**
     * One framed request, one framed reply.
     *
     * The frame is a single header line (`KBSTREAM-SETUP <version> <code>
     * <device> <bytes>`) followed by exactly that many Base64 characters, so
     * neither side has to parse a body: the length is the read.
     */
    private fun post(
        host: String,
        port: Int,
        code: String,
        deviceId: String,
        sealed: String
    ): String {
        if (!SetupPairingRules.isLanHost(host)) {
            throw SetupFailure(SetupPairingRules.Failure.WRONG_NETWORK)
        }
        val socket = Socket()
        try {
            socket.connect(java.net.InetSocketAddress(host, port), CONNECT_TIMEOUT_MS)
            socket.soTimeout = SOCKET_TIMEOUT_MS
            val bytes = sealed.toByteArray(Charsets.UTF_8)
            val header = "${SetupPairingRules.WIRE_HELLO} ${SetupPairingRules.WIRE_VERSION} " +
                "$code $deviceId ${bytes.size}\n"
            // A refusal arrives BEFORE the body is finished, and the host then
            // closes: the write failing is not the answer, the answer is what
            // it already wrote - so the reply is read either way.
            val wrote = runCatching {
                val writer = socket.getOutputStream()
                writer.write(header.toByteArray(Charsets.UTF_8))
                writer.write(bytes)
                writer.flush()
            }.isSuccess
            val reply = runCatching { readAll(socket) }.getOrElse { "" }
            if (reply.isBlank()) {
                throw SetupFailure(
                    if (wrote) {
                        SetupPairingRules.Failure.UNREADABLE
                    } else {
                        SetupPairingRules.Failure.REFUSED
                    }
                )
            }
            val firstLine = reply.lineSequence().firstOrNull().orEmpty()
            return when {
                firstLine.startsWith("OK") ->
                    reply.substringAfter('\n', "").trim().ifEmpty {
                        SetupPairingRules.summary(SetupPairingRules.Counts())
                    }
                firstLine.startsWith("ERR") ->
                    throw SetupFailure(
                        SetupPairingRules.failureNamed(firstLine.removePrefix("ERR").trim())
                    )
                else -> throw SetupFailure(SetupPairingRules.Failure.UNREADABLE)
            }
        } catch (timeout: SocketTimeoutException) {
            throw SetupFailure(SetupPairingRules.Failure.WRONG_NETWORK)
        } finally {
            runCatching { socket.close() }
        }
    }

    /** Reads until the peer closes, which is how this protocol ends a reply. */
    private fun readAll(socket: Socket): String {
        val builder = StringBuilder()
        socket.getInputStream().bufferedReader(Charsets.UTF_8).use { reader ->
            val buffer = CharArray(4 * 1024)
            while (true) {
                val read = reader.read(buffer)
                if (read < 0) break
                builder.append(buffer, 0, read)
                if (builder.length > SetupPairingRules.MAX_PAYLOAD_CHARS) break
            }
        }
        return builder.toString()
    }

    // ── NSD: finding the device the QR named ───────────────────────────────

    internal data class Found(val name: String, val host: String, val port: Int)

    /**
     * Resolves the one service whose name carries [deviceId].
     *
     * Deliberately resolves a single, named device rather than listing whatever
     * is advertising: the QR named a device, and a household may have two TVs
     * offering a setup. A resolution that names a public address is discarded
     * ([SetupPairingRules.isLanHost]) rather than trusted.
     */
    @Suppress("DEPRECATION")
    private suspend fun discover(context: Context, deviceId: String): Found? {
        val manager = context.getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return null
        val found = CompletableDeferred<Found?>()
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) = Unit

            override fun onServiceFound(info: NsdServiceInfo) {
                if (!info.serviceType.startsWith(SetupPairingRules.SERVICE_TYPE)) return
                if (SetupPairingRules.deviceIdFromServiceName(info.serviceName) != deviceId) return
                runCatching {
                    manager.resolveService(
                        info,
                        object : NsdManager.ResolveListener {
                            override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                                Log.w(TAG, "resolve failed: $errorCode")
                            }

                            override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                                val host = serviceInfo.host?.hostAddress ?: return
                                if (!SetupPairingRules.isLanHost(host)) return
                                val name = runCatching {
                                    serviceInfo.attributes?.get("name")
                                        ?.toString(Charsets.UTF_8)
                                        ?.trim()
                                }.getOrNull().orEmpty()
                                found.complete(
                                    Found(
                                        name = name.ifEmpty { "the new device" },
                                        host = host,
                                        port = serviceInfo.port
                                    )
                                )
                            }
                        }
                    )
                }.onFailure { error ->
                    Log.w(TAG, "resolve threw: ${error.javaClass.simpleName}")
                }
            }

            override fun onServiceLost(info: NsdServiceInfo) = Unit
            override fun onDiscoveryStopped(serviceType: String) = Unit
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                Log.w(TAG, "discovery did not start: $errorCode")
                found.complete(null)
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
        }
        runCatching {
            manager.discoverServices(SetupPairingRules.SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        }.onFailure { error ->
            Log.w(TAG, "discovery failed: ${error.javaClass.simpleName}")
            return null
        }
        return try {
            found.await()
        } finally {
            runCatching { manager.stopServiceDiscovery(listener) }
        }
    }

    // ── the listener the new device runs (see [SetupHost]) ─────────────────

    internal suspend fun pay(
        context: Context,
        code: String,
        deviceId: String,
        sealed: String
    ): String {
        val failure = consume(deviceId, code)
        if (failure != null) throw SetupFailure(failure)
        val payload = SetupPairingRules.open(sealed, code, deviceId)
            ?: run {
                failed(deviceId, SetupPairingRules.Failure.UNREADABLE)
                throw SetupFailure(SetupPairingRules.Failure.UNREADABLE)
            }
        val counts = countsOf(payload) ?: run {
            failed(deviceId, SetupPairingRules.Failure.UNREADABLE)
            throw SetupFailure(SetupPairingRules.Failure.UNREADABLE)
        }
        val imported = try {
            // The existing restore, unchanged: same validation, same tables,
            // same single transaction as Import Backup (spec: this adds a
            // transport, not a format).
            BackupManager.importJson(context, payload)
        } catch (error: Exception) {
            Log.w(TAG, "import refused the payload: ${error.javaClass.simpleName}")
            failed(deviceId, SetupPairingRules.Failure.UNREADABLE)
            throw SetupFailure(SetupPairingRules.Failure.UNREADABLE)
        }
        val sentence = SetupPairingRules.summary(counts)
        // A restore that dropped unreadable rows says so; a clean one would
        // only repeat the counts above it.
        val reply = if (imported.contains("unreadable")) "$sentence ($imported)" else sentence
        landed(deviceId, reply)
        return reply
    }

    /**
     * Counts for the summary, read from the backup document itself.
     *
     * The transfer cannot report what it did not parse: a payload that is not
     * the export shape is refused before anything is written, and the counts
     * are what the viewer sees land.
     */
    internal fun countsOf(payload: String): SetupPairingRules.Counts? = runCatching {
        val json = JSONObject(payload)
        if (json.optString("app") != "kbstream") return null
        val prefs = json.optJSONObject("prefs")
        val addons = prefs?.optString("addons").orEmpty().let { raw ->
            if (raw.isBlank()) 0 else runCatching { org.json.JSONArray(raw).length() }.getOrDefault(0)
        }
        val settings = prefs?.optJSONObject("player")?.length() ?: 0
        SetupPairingRules.Counts(
            addons = addons,
            settings = settings,
            titles = json.optJSONArray("watchHistory")?.length() ?: 0,
            markers = json.optJSONArray("watchedStatus")?.length() ?: 0
        )
    }.getOrNull()
}

/**
 * The LAN listener the NEW device runs while a setup code is on screen.
 *
 * Deliberately its own socket and its own NSD type rather than a route on the
 * remote channel: that server authenticates phones for a D-pad, and borrowing
 * its token model would let a remote pairing move a household's setup. Here the
 * only thing that authorises a payload is the code on screen, once.
 *
 * Bound to the device's own LAN address, never `0.0.0.0` - the same rule the
 * remote server states, for the same reason: no port should exist off the LAN.
 */
internal object SetupHost {

    private const val TAG = "SetupHost"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var server: ServerSocket? = null
    private var acceptJob: Job? = null
    private var registration: NsdManager.RegistrationListener? = null
    private var advertisedDevice: String = ""

    fun start(context: Context, deviceId: String) {
        if (server != null && advertisedDevice == deviceId) return
        stop(context)
        val address = lanAddress()
        if (address == null) {
            Log.i(TAG, "no LAN address; the setup link stays off")
            return
        }
        val socket = runCatching {
            ServerSocket(0, 4, InetAddress.getByName(address))
        }.getOrElse { error ->
            Log.w(TAG, "listener did not start: ${error.javaClass.simpleName}")
            return
        }
        server = socket
        advertisedDevice = deviceId
        acceptJob = scope.launch { acceptLoop(context.applicationContext, deviceId, socket) }
        advertise(context.applicationContext, deviceId, socket.localPort)
        Log.i(TAG, "listening on $address:${socket.localPort}")
    }

    fun stop(context: Context) {
        acceptJob?.cancel()
        acceptJob = null
        runCatching { server?.close() }
        server = null
        advertisedDevice = ""
        val listener = registration ?: return
        registration = null
        runCatching {
            val manager = context.applicationContext
                .getSystemService(Context.NSD_SERVICE) as? NsdManager
            manager?.unregisterService(listener)
        }
    }

    private suspend fun acceptLoop(context: Context, deviceId: String, socket: ServerSocket) {
        try {
            socket.soTimeout = 1_000
            while (scope.isActive) {
                val client = try {
                    socket.accept()
                } catch (_: SocketTimeoutException) {
                    continue
                } catch (_: Exception) {
                    break
                }
                scope.launch {
                    try {
                        handle(context, deviceId, client)
                    } catch (_: Exception) {
                        // One malformed connection must not stop the listener.
                    } finally {
                        runCatching { client.close() }
                    }
                }
            }
        } catch (_: Exception) {
            // Closed by stop().
        }
    }

    private suspend fun handle(context: Context, deviceId: String, client: Socket) {
        client.soTimeout = 8_000
        if (!SetupPairingRules.isLanHost(client.inetAddress?.hostAddress)) {
            Log.w(TAG, "refusing a peer that is not on the LAN")
            return
        }
        val reader = client.getInputStream().bufferedReader(Charsets.UTF_8)
        val header = reader.readLine()?.trim() ?: return
        val parts = header.split(" ")
        if (parts.size != 5 || parts[0] != SetupPairingRules.WIRE_HELLO) {
            reply(client, refuse(SetupPairingRules.Failure.REFUSED))
            return
        }
        val version = parts[1].toIntOrNull()
        if (version != SetupPairingRules.WIRE_VERSION) {
            reply(client, refuse(SetupPairingRules.Failure.REFUSED))
            return
        }
        val code = parts[2]
        val peer = parts[3]
        val bytes = parts[4].toIntOrNull() ?: -1
        if (peer != deviceId) {
            reply(client, refuse(SetupPairingRules.Failure.REFUSED))
            return
        }
        if (bytes <= 0 || bytes > SetupPairingRules.MAX_PAYLOAD_CHARS) {
            reply(client, refuse(SetupPairingRules.Failure.TOO_LARGE))
            return
        }
        val sealed = CharArray(bytes)
        var read = 0
        while (read < bytes) {
            val count = reader.read(sealed, read, bytes - read)
            if (count < 0) break
            read += count
        }
        if (read < bytes) {
            reply(client, refuse(SetupPairingRules.Failure.REFUSED))
            return
        }
        val answer = try {
            val summary = SetupTransfer.pay(context, code, deviceId, String(sealed, 0, read))
            "OK\n$summary\n"
        } catch (failure: SetupTransfer.SetupFailure) {
            refuse(failure.failure)
        }
        reply(client, answer)
    }

    private fun refuse(failure: SetupPairingRules.Failure): String = "ERR\n${failure.name}\n"

    private fun reply(client: Socket, text: String) {
        runCatching {
            val out = client.getOutputStream()
            out.write(text.toByteArray(Charsets.UTF_8))
            out.flush()
        }
    }

    private fun advertise(context: Context, deviceId: String, port: Int) {
        val manager = context.getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return
        val info = NsdServiceInfo().apply {
            serviceName = SetupPairingRules.serviceNameFor(deviceId)
            serviceType = SetupPairingRules.SERVICE_TYPE
            setPort(port)
            // The name the approval screen reads. The code and the id stay in
            // the QR; nothing here is a secret either.
            runCatching { setAttribute("name", SetupTransfer.deviceName()) }
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) {
                Log.i(TAG, "advertising ${info.serviceName}")
            }

            override fun onRegistrationFailed(info: NsdServiceInfo, errorCode: Int) {
                Log.w(TAG, "advertisement failed: $errorCode")
                registration = null
            }

            override fun onServiceUnregistered(info: NsdServiceInfo) = Unit
            override fun onUnregistrationFailed(info: NsdServiceInfo, errorCode: Int) = Unit
        }
        runCatching {
            manager.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
            registration = listener
        }.onFailure { error ->
            Log.w(TAG, "could not advertise: ${error.javaClass.simpleName}")
        }
    }

    /**
     * The device's own LAN address.
     *
     * Wi-Fi first, then any other private IPv4: a box on an Ethernet cable is on
     * the same household network and refusing to serve there would make the
     * feature look broken.
     */
    private fun lanAddress(): String? = runCatching {
        val candidates = ArrayList<Pair<String, String>>()
        NetworkInterface.getNetworkInterfaces()?.toList().orEmpty().forEach { nif ->
            if (!nif.isUp || nif.isLoopback) return@forEach
            nif.inetAddresses.toList().orEmpty().forEach { address ->
                if (address is Inet4Address && !address.isLoopbackAddress &&
                    address.hostAddress?.let(SetupPairingRules::isLanHost) == true
                ) {
                    candidates += nif.name.orEmpty() to address.hostAddress.orEmpty()
                }
            }
        }
        candidates.firstOrNull { it.first.startsWith("wlan") }?.second
            ?: candidates.firstOrNull()?.second
    }.getOrNull()

    /** Exposed for the sheet: whether a listener is up (the QR is worth showing). */
    fun isListening(): Boolean = server != null
}
