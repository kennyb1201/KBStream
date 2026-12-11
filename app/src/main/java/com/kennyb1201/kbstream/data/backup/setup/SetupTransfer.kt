package com.kennyb1201.kbstream.data.backup.setup

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.util.Log
import com.kennyb1201.kbstream.data.backup.BackupDocument
import com.kennyb1201.kbstream.data.backup.BackupManager
import com.kennyb1201.kbstream.data.settings.prefs.Prefs
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.UUID
import javax.crypto.spec.SecretKeySpec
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
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray

/**
 * The QR setup transfer's Android half (spec 2026-12-08; wire v2 and the
 * receiver gate from spec 2026-12-11).
 *
 * Two roles, one package:
 *
 *  - the NEW device shows a QR and runs [SetupHost]: it completes the v2
 *    handshake, decrypts exactly one payload, asks the person holding it to
 *    confirm what is about to be replaced, and only then imports;
 *  - the SET-UP device reads that QR ([SetupTransfer.offerLink]), shows the
 *    fingerprint and the device's self-supplied name, and sends nothing until
 *    the viewer approves AND affirms the fingerprint.
 *
 * The rules live in [SetupPairingRules] and [SetupWire] and are tested on the
 * JVM. What is left here is transport and state, and the four constraints that
 * shaped it:
 *
 *  - the code never crosses the wire; both ends prove they know it;
 *  - nothing transfers before the sender approves, and nothing is imported
 *    before the receiver confirms - the person holding the TV is the final gate;
 *  - one session, one generation: [consume] is a CAS on the session, so two
 *    racing pushes cannot both restore, and a stale handler cannot clobber a
 *    regenerated one;
 *  - every failure is named ([SetupPairingRules.Failure]) and says whether
 *    anything changed.
 *
 * Nothing here binds a cloud relay; the payload crosses the LAN the two devices
 * already share.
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

    /** How long the new device waits for its person to accept or decline. */
    private const val CONFIRM_TIMEOUT_MS = 60_000L

    /** How long the sender waits for the import, which follows a confirmation. */
    private const val FINAL_REPLY_TIMEOUT_MS = 120_000

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // ── the new device ─────────────────────────────────────────────────────

    private val registry = SetupSessionRegistry()

    /** The code on screen, or null when the sheet is closed. */
    val session: StateFlow<SetupSession?> = registry.session

    private class Pending(
        val generation: String,
        val answer: CompletableDeferred<Boolean>
    )

    private val pendingLock = Any()
    private var pending: Pending? = null

    /**
     * Starts (or restarts) the displayed attempt on the new device.
     *
     * Regenerating is the same call: a fresh code and a fresh generation
     * invalidate the old one by replacement, which is the only way a dead code
     * comes back to life - it never does.
     */
    fun begin(context: Context, nowMs: Long = System.currentTimeMillis()): SetupSession {
        val app = context.applicationContext
        val deviceId = deviceId(app)
        synchronized(pendingLock) {
            pending?.answer?.complete(false)
            pending = null
        }
        val fresh = registry.begin(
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
                phase = SetupSession.Phase.FAILED,
                failure = SetupPairingRules.Failure.NO_NETWORK
            ).also { registry.replace(it) }
        }
        Log.i(TAG, "setup code shown for $deviceId")
        return shown
    }

    /** The sheet closed, or the code was abandoned: stop listening. */
    fun end(context: Context) {
        synchronized(pendingLock) {
            pending?.answer?.complete(false)
            pending = null
        }
        SetupHost.stop(context)
        registry.end()
    }

    /** The same device id across the sheet, the QR and the sealed envelope. */
    fun deviceId(context: Context): String {
        val store = Prefs.file(context.applicationContext, PREFS)
        store.getString(KEY_DEVICE_ID, null)?.takeIf { it.isNotBlank() }?.let { return it }
        val fresh = "kb-" + UUID.randomUUID().toString().replace("-", "").take(8)
        runCatching { store.edit().putString(KEY_DEVICE_ID, fresh).apply() }
        return fresh
    }

    /** What the approval screen names: the device's own model. */
    fun deviceName(): String {
        val clean = Build.MODEL?.trim()?.replace(Regex("\\s+"), " ").orEmpty()
        return clean.ifEmpty { "KBStream device" }
    }

    /**
     * Claims the live code for [offered] on [deviceId] and [generation].
     *
     * A CAS on the session: WAITING -> CLAIMED succeeds for exactly one caller;
     * every loser is REFUSED. Called the moment the sender proves it knows the
     * code, so the code is spent BEFORE the payload is read and an import is
     * never doubled by a second push.
     */
    internal fun consume(
        deviceId: String,
        generation: String,
        offeredCode: String?,
        nowMs: Long = System.currentTimeMillis()
    ): SetupPairingRules.Failure? =
        registry.consume(deviceId, generation, offeredCode, nowMs)

    /**
     * Counts a failed proof for this session and burns the code on the fifth.
     *
     * Returns the new count, so the socket can answer TOO_MANY_ATTEMPTS instead
     * of a plain refusal once the code is dead.
     */
    internal fun recordFailedProof(deviceId: String, generation: String): Int =
        registry.recordFailedProof(deviceId, generation)

    /** The import finished: what landed, and what this device still owes. */
    internal fun landed(deviceId: String, generation: String, summary: String) =
        registry.landed(deviceId, generation, summary)

    /** The import refused the payload, or the socket failed after consuming. */
    internal fun failed(
        deviceId: String,
        generation: String,
        failure: SetupPairingRules.Failure
    ) = registry.failed(deviceId, generation, failure)

    // ── the receiver's confirmation gate ───────────────────────────────────

    /** The person holding the new device accepted: import, once. */
    fun confirmImport() {
        val answer = synchronized(pendingLock) { pending }
        val current = registry.current() ?: return
        if (answer == null || answer.generation != current.generation) return
        if (current.phase != SetupSession.Phase.CONFIRM) return
        synchronized(pendingLock) { pending = null }
        answer.answer.complete(true)
    }

    /** The person holding the new device declined: nothing is imported, the code dies. */
    fun denyImport() {
        val answer = synchronized(pendingLock) { pending }
        val current = registry.current() ?: return
        if (answer == null || answer.generation != current.generation) return
        synchronized(pendingLock) { pending = null }
        answer.answer.complete(false)
    }

    /**
     * Publishes the confirmation and waits for an answer, or (after 60 s) a
     * denial. A denial burns the code - the session is FAILED, not WAITING.
     */
    private suspend fun awaitConfirmation(
        deviceId: String,
        generation: String,
        confirm: SetupConfirm
    ): Boolean {
        val answer = CompletableDeferred<Boolean>()
        synchronized(pendingLock) {
            pending?.answer?.complete(false)
            pending = Pending(generation, answer)
        }
        if (!registry.markConfirm(deviceId, generation, confirm)) return false
        val accepted = withTimeoutOrNull(CONFIRM_TIMEOUT_MS) { answer.await() } ?: false
        synchronized(pendingLock) {
            if (pending?.answer === answer) pending = null
        }
        return accepted
    }

    // ── the set-up device ──────────────────────────────────────────────────

    /**
     * A scanned code and the device it names, once that device has answered.
     *
     * [host] and [port] are NOT in the QR: they are resolved over NSD at
     * approval time, so a QR photographed on one network is a dead code rather
     * than an address to probe.
     */
    data class Approval(
        val code: String,
        val deviceId: String,
        val deviceName: String,
        val host: String,
        val port: Int,
        val phase: Phase = Phase.READY,
        val fingerprint: String = "",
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

    /** The negotiated half of a transfer, held between approval and send. */
    private class Ready(
        val socket: Socket,
        val key: SecretKeySpec,
        val fingerprint: String
    )

    private val readyLock = Any()
    private var ready: Ready? = null

    private fun closeReady() {
        synchronized(readyLock) {
            runCatching { ready?.socket?.close() }
            ready = null
        }
    }

    /**
     * Takes a `kbstream://setup?code=…&device=…` link (a scanned QR) and starts
     * looking for the device it names.
     *
     * Returns false for anything that is not this protocol. The found device
     * is published through [approval] once the v2 handshake has verified both
     * proofs; nothing is sent until [approve] runs.
     */
    fun offerLink(context: Context, link: String?): Boolean {
        val request = SetupPairingRules.parse(link) ?: return false
        val app = context.applicationContext
        closeReady()
        if (request.deviceId == deviceId(app)) {
            // Scanning your own QR is not a transfer.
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
            port = found.port
        )
        val handshake = runCatching { openHandshake(request, found) }.getOrElse { error ->
            val named = if (error is SetupFailure) {
                error.failure
            } else {
                SetupPairingRules.Failure.WRONG_NETWORK
            }
            _approval.value = current.copy(
                deviceName = found.name.ifBlank { "the new device" },
                host = found.host,
                port = found.port,
                phase = Approval.Phase.FAILED,
                failure = named
            )
            null
        } ?: return
        synchronized(readyLock) {
            ready = handshake
        }
        val latest = _approval.value
        if (latest == null || latest.code != request.code) {
            closeReady()
            return
        }
        _approval.value = latest.copy(
            deviceName = found.name.ifBlank { "the new device" },
            host = found.host,
            port = found.port,
            phase = Approval.Phase.READY,
            fingerprint = handshake.fingerprint
        )
        Log.i(TAG, "handshake verified with ${request.deviceId}")
    }

    /**
     * Connects and completes the handshake, and stops there.
     *
     * The socket stays open while the viewer reads the fingerprint; that is
     * what makes the comparison meaningful (the transcript it names is this
     * connection) and what lets [approve] send without a second race.
     */
    private fun openHandshake(
        request: SetupPairingRules.Request,
        found: Found
    ): Ready {
        if (!SetupPairingRules.isLanHost(found.host)) {
            throw SetupFailure(SetupPairingRules.Failure.WRONG_NETWORK)
        }
        val socket = Socket()
        try {
            socket.connect(java.net.InetSocketAddress(found.host, found.port), CONNECT_TIMEOUT_MS)
            socket.soTimeout = SOCKET_TIMEOUT_MS
            val reader = socket.getInputStream().bufferedReader(Charsets.UTF_8)
            val writer = socket.getOutputStream()

            val hello = readLineBounded(reader)
                ?: throw SetupFailure(SetupPairingRules.Failure.REFUSED)
            val receiver = when (val line = SetupWire.parse(hello, expectReceiverHello = true)) {
                is SetupWire.Line.ReceiverHello -> line
                is SetupWire.Line.WrongVersion ->
                    throw SetupFailure(SetupPairingRules.Failure.UPDATE_NEEDED)
                else -> throw SetupFailure(SetupPairingRules.Failure.REFUSED)
            }
            if (receiver.deviceId != request.deviceId) {
                throw SetupFailure(SetupPairingRules.Failure.REFUSED)
            }
            val peerKey = SetupWire.parsePublicKey(receiver.publicKey)
                ?: throw SetupFailure(SetupPairingRules.Failure.UNREADABLE)

            val pair = SetupWire.newKeyPair()
            val nonce = SetupWire.newNonce()
            val publicKey = SetupWire.publicKeyText(pair.public)
            val transcript = SetupWire.transcript(
                deviceId = request.deviceId,
                nonceReceiver = receiver.nonce,
                nonceSender = nonce,
                publicReceiver = receiver.publicKey,
                publicSender = publicKey
            )
            val codeKey = SetupWire.codeKey(request.code, request.deviceId)
            writeLine(
                writer,
                SetupWire.senderHello(
                    nonce = nonce,
                    publicKey = publicKey,
                    name = deviceName(),
                    proof = SetupWire.proof(codeKey, transcript)
                )
            )

            val proofLine = readLineBounded(reader)
                ?: throw SetupFailure(SetupPairingRules.Failure.REFUSED)
            val hostProof = when (val line = SetupWire.parse(proofLine, expectReceiverHello = false)) {
                is SetupWire.Line.Proof -> line.proof
                is SetupWire.Line.WrongVersion ->
                    throw SetupFailure(SetupPairingRules.Failure.UPDATE_NEEDED)
                else -> throw SetupFailure(SetupPairingRules.Failure.UNREADABLE)
            }
            if (!SetupWire.matches(SetupWire.proof(codeKey, transcript), hostProof)) {
                // A host that cannot prove the code is not the TV the QR named.
                throw SetupFailure(SetupPairingRules.Failure.UNREADABLE)
            }
            val secret = SetupWire.sharedSecret(pair.private, peerKey)
                ?: throw SetupFailure(SetupPairingRules.Failure.UNREADABLE)
            val key = SetupWire.sessionKey(secret, transcript)
            socket.soTimeout = FINAL_REPLY_TIMEOUT_MS
            return Ready(socket, key, SetupWire.fingerprint(transcript))
        } catch (timeout: SocketTimeoutException) {
            runCatching { socket.close() }
            throw SetupFailure(SetupPairingRules.Failure.WRONG_NETWORK)
        } catch (failure: SetupFailure) {
            runCatching { socket.close() }
            throw failure
        } catch (_: Exception) {
            runCatching { socket.close() }
            throw SetupFailure(SetupPairingRules.Failure.WRONG_NETWORK)
        }
    }

    /** The viewer said no: forget the request, send nothing. */
    fun deny() {
        closeReady()
        _approval.value = null
    }

    /** The sheet was closed after a result: forget it (a later link starts over). */
    fun dismissApproval() {
        closeReady()
        _approval.value = null
    }

    /**
     * The viewer approved (and affirmed the fingerprint): export, seal, post,
     * then wait for the new device's person to accept.
     */
    suspend fun approve(context: Context): String {
        val current = _approval.value ?: throw SetupFailure(SetupPairingRules.Failure.REFUSED)
        if (current.phase != Approval.Phase.READY) {
            throw SetupFailure(current.failure ?: SetupPairingRules.Failure.REFUSED)
        }
        val negotiated = synchronized(readyLock) { ready }
            ?: throw SetupFailure(SetupPairingRules.Failure.WRONG_NETWORK)
        val app = context.applicationContext
        _approval.value = current.copy(phase = Approval.Phase.SENDING)
        return try {
            // The export reads Room and the post writes a socket: neither may
            // run on the caller's thread, which is the dialog's Main scope.
            withContext(Dispatchers.IO) { sendNow(app, current, negotiated) }
        } catch (failure: SetupFailure) {
            closeReady()
            _approval.value = current.copy(phase = Approval.Phase.FAILED, failure = failure.failure)
            throw failure
        } catch (_: Exception) {
            val named = SetupPairingRules.Failure.WRONG_NETWORK
            closeReady()
            _approval.value = current.copy(phase = Approval.Phase.FAILED, failure = named)
            throw SetupFailure(named)
        }
    }

    private suspend fun sendNow(context: Context, current: Approval, negotiated: Ready): String {
        val payload = BackupManager.exportJson(context)
        if (payload.length > SetupPairingRules.MAX_PAYLOAD_CHARS) {
            throw SetupFailure(SetupPairingRules.Failure.TOO_LARGE)
        }
        val sealed = SetupWire.seal(payload, negotiated.key)
        val socket = negotiated.socket
        try {
            val writer = socket.getOutputStream()
            val bytes = sealed.toByteArray(Charsets.UTF_8)
            val wrote = runCatching {
                writeLine(writer, SetupWire.payloadHeader(bytes.size))
                writer.write(bytes)
                writer.flush()
            }.isSuccess
            // A refusal may arrive before the body is written; either way the
            // answer is what the host wrote, not whether our write succeeded.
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
            }.also { summary ->
                _approval.value = current.copy(phase = Approval.Phase.DONE, summary = summary)
                Log.i(TAG, "setup sent to ${current.deviceId}")
            }
        } catch (timeout: SocketTimeoutException) {
            throw SetupFailure(SetupPairingRules.Failure.WRONG_NETWORK)
        } finally {
            closeReady()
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
     * The advertised `name` attribute is a LABEL, not an identity: any device
     * can claim any name, so the approval screen presents it as "a device
     * calling itself X". Identity is the proof and the fingerprint.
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
                                        name = name,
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
            manager.discoverServices(
                SetupPairingRules.SERVICE_TYPE,
                NsdManager.PROTOCOL_DNS_SD,
                listener
            )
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

    /**
     * Validates the whole document, asks the person holding this device, and
     * applies it only on an explicit yes.
     */
    internal suspend fun pay(
        context: Context,
        deviceId: String,
        generation: String,
        payload: String,
        senderName: String,
        fingerprint: String
    ): String {
        val plan = try {
            BackupManager.plan(context, payload)
        } catch (error: Exception) {
            failed(deviceId, generation, SetupPairingRules.Failure.UNREADABLE)
            throw SetupFailure(SetupPairingRules.Failure.UNREADABLE)
        }
        val confirm = SetupConfirm(
            senderName = senderName.ifBlank { "the other device" },
            fingerprint = fingerprint,
            profileName = plan.parsed.profile.name,
            profileKids = plan.parsed.profile.kids,
            scope = plan.parsed.scope,
            counts = plan.counts,
            mismatch = plan.mismatch
        )
        if (!awaitConfirmation(deviceId, generation, confirm)) {
            failed(deviceId, generation, SetupPairingRules.Failure.DENIED_BY_RECEIVER)
            throw SetupFailure(SetupPairingRules.Failure.DENIED_BY_RECEIVER)
        }
        val summary = try {
            BackupManager.apply(context, plan)
        } catch (error: Exception) {
            Log.w(TAG, "import refused the payload: ${error.javaClass.simpleName}")
            failed(deviceId, generation, SetupPairingRules.Failure.UNREADABLE)
            throw SetupFailure(SetupPairingRules.Failure.UNREADABLE)
        }
        landed(deviceId, generation, summary)
        return summary
    }

    /** Counts for a summary, read from the backup document itself. */
    internal fun countsOf(payload: String): SetupPairingRules.Counts? = runCatching {
        val parsed = BackupDocument.parse(payload)
        SetupPairingRules.Counts(
            addons = parsed.addonsJson.orEmpty().let { raw ->
                if (raw.isBlank()) 0 else runCatching { JSONArray(raw).length() }.getOrDefault(0)
            },
            settings = (parsed.playerPrefs?.length() ?: 0) + parsed.sections.size,
            titles = parsed.historyRows.size,
            markers = parsed.watchedRows.size
        )
    }.getOrNull()
}

/**
 * The LAN listener the NEW device runs while a setup code is on screen.
 *
 * Deliberately its own socket and its own NSD type rather than a route on the
 * remote channel: that server authenticates phones for a D-pad, and borrowing
 * its token model would let a remote pairing move a household's setup. Here the
 * only thing that authorises a payload is a PROOF of the code on screen, once.
 *
 * Bound to the device's own LAN address, never `0.0.0.0`. Handlers are capped so
 * a LAN flood cannot spawn unbounded work, and every line is length-capped.
 */
internal object SetupHost {

    private const val TAG = "SetupHost"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val handlers = Semaphore(4)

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
                if (!handlers.tryAcquire()) {
                    runCatching { client.close() }
                    continue
                }
                scope.launch {
                    try {
                        handle(context, deviceId, client)
                    } catch (_: Exception) {
                        // One malformed connection must not stop the listener.
                    } finally {
                        handlers.release()
                        runCatching { client.close() }
                    }
                }
            }
        } catch (_: Exception) {
            // Closed by stop().
        }
    }

    /**
     * One connection: hello, proof, counter-proof, payload, confirmation.
     *
     * The order matters. The host proves nothing until the sender has proved
     * the code, and the code is spent before the payload is read. A v1 sender
     * (which writes its header immediately, in the clear) is refused with the
     * update copy rather than downgraded.
     */
    private suspend fun handle(context: Context, deviceId: String, client: Socket) {
        client.soTimeout = 8_000
        if (!SetupPairingRules.isLanHost(client.inetAddress?.hostAddress)) {
            Log.w(TAG, "refusing a peer that is not on the LAN")
            return
        }
        val session = SetupTransfer.session.value
        if (session == null || session.deviceId != deviceId ||
            session.phase != SetupSession.Phase.WAITING
        ) {
            reply(client, refuse(SetupPairingRules.Failure.REFUSED))
            return
        }
        val generation = session.generation
        if (SetupPairingRules.isExpired(session.issuedAtMs, System.currentTimeMillis())) {
            reply(client, refuse(SetupPairingRules.Failure.EXPIRED))
            return
        }

        val reader = client.getInputStream().bufferedReader(Charsets.UTF_8)
        val writer = client.getOutputStream()
        val pair = SetupWire.newKeyPair()
        val nonce = SetupWire.newNonce()
        val publicKey = SetupWire.publicKeyText(pair.public)
        writeLine(
            writer,
            SetupWire.receiverHello(
                deviceId = deviceId,
                nonce = nonce,
                publicKey = publicKey,
                name = SetupTransfer.deviceName()
            )
        )

        val answer = readLineBounded(reader)
        if (answer == null) {
            reply(client, refuse(SetupPairingRules.Failure.REFUSED))
            return
        }
        val hello = when (val line = SetupWire.parse(answer, expectReceiverHello = false)) {
            is SetupWire.Line.SenderHello -> line
            is SetupWire.Line.WrongVersion -> {
                reply(client, refuse(SetupPairingRules.Failure.UPDATE_NEEDED))
                return
            }
            else -> {
                reply(client, refuse(SetupPairingRules.Failure.REFUSED))
                return
            }
        }
        val peerKey = SetupWire.parsePublicKey(hello.publicKey)
        if (peerKey == null) {
            reply(client, refuse(SetupPairingRules.Failure.REFUSED))
            return
        }
        val transcript = SetupWire.transcript(
            deviceId = deviceId,
            nonceReceiver = nonce,
            nonceSender = hello.nonce,
            publicReceiver = publicKey,
            publicSender = hello.publicKey
        )
        val codeKey = SetupWire.codeKey(session.code, deviceId)
        if (!SetupWire.matches(SetupWire.proof(codeKey, transcript), hello.proof)) {
            val attempts = SetupTransfer.recordFailedProof(deviceId, generation)
            val failure = if (attempts >= SetupWire.MAX_PROOF_FAILURES) {
                SetupPairingRules.Failure.TOO_MANY_ATTEMPTS
            } else {
                SetupPairingRules.Failure.REFUSED
            }
            Log.w(TAG, "setup proof refused (attempt $attempts)")
            reply(client, refuse(failure))
            return
        }

        // The code is spent here, before a payload byte is read: two racing
        // senders cannot both restore.
        val claimed = SetupTransfer.consume(deviceId, generation, session.code)
        if (claimed != null) {
            reply(client, refuse(claimed))
            return
        }
        writeLine(writer, SetupWire.receiverProof(SetupWire.proof(codeKey, transcript)))
        // The viewer on the sending device may read the fingerprint for a
        // while before approving; the payload read must not time out first.
        client.soTimeout = 120_000

        val frame = readLineBounded(reader)
        val payloadBytes = frame?.let { line ->
            when (val parsed = SetupWire.parse(line, expectReceiverHello = false)) {
                is SetupWire.Line.Payload -> parsed.bytes
                else -> null
            }
        }
        if (payloadBytes == null || payloadBytes > SetupPairingRules.MAX_PAYLOAD_CHARS) {
            SetupTransfer.failed(deviceId, generation, SetupPairingRules.Failure.REFUSED)
            reply(client, refuse(SetupPairingRules.Failure.REFUSED))
            return
        }
        val sealed = readExactly(reader, payloadBytes)
        if (sealed == null) {
            SetupTransfer.failed(deviceId, generation, SetupPairingRules.Failure.REFUSED)
            reply(client, refuse(SetupPairingRules.Failure.REFUSED))
            return
        }
        val secret = SetupWire.sharedSecret(pair.private, peerKey)
        val payload = secret
            ?.let { SetupWire.open(sealed, SetupWire.sessionKey(it, transcript)) }
        if (payload == null) {
            SetupTransfer.failed(deviceId, generation, SetupPairingRules.Failure.UNREADABLE)
            reply(client, refuse(SetupPairingRules.Failure.UNREADABLE))
            return
        }

        val summary = try {
            SetupTransfer.pay(
                context = context,
                deviceId = deviceId,
                generation = generation,
                payload = payload,
                senderName = hello.name,
                fingerprint = SetupWire.fingerprint(transcript)
            )
        } catch (failure: SetupTransfer.SetupFailure) {
            reply(client, refuse(failure.failure))
            return
        }
        reply(client, "OK\n$summary\n")
    }

    /** One line, so the sender's `firstLine` carries the reason and not just "ERR". */
    private fun refuse(failure: SetupPairingRules.Failure): String = "ERR ${failure.name}\n"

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
            // A label the viewer reads, never an identity: any advertiser can
            // claim any name, so the approval screen says "a device calling
            // itself X" and trusts only the proof and the fingerprint.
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

/**
 * One bounded line (a header, never a body). An over-long line is null, which
 * every caller already treats as a refusal - the point is not to allocate for
 * it in the first place.
 */
private fun readLineBounded(reader: java.io.Reader): String? {
    val builder = StringBuilder()
    while (true) {
        val next = reader.read()
        if (next < 0) return if (builder.isEmpty()) null else builder.toString()
        val char = next.toChar()
        if (char == '\n') return builder.toString().trimEnd('\r')
        if (builder.length >= SetupWire.MAX_LINE) return null
        builder.append(char)
    }
}

/** Exactly [bytes] characters, or null if the peer closed early. */
private fun readExactly(reader: java.io.Reader, bytes: Int): String? {
    if (bytes <= 0) return null
    val buffer = CharArray(bytes)
    var read = 0
    while (read < bytes) {
        val count = reader.read(buffer, read, bytes - read)
        if (count < 0) return null
        read += count
    }
    return String(buffer, 0, read)
}

private fun writeLine(writer: java.io.OutputStream, text: String) {
    writer.write((text + "\n").toByteArray(Charsets.UTF_8))
    writer.flush()
}
