package com.kennyb1201.kbstream.data.network

import java.io.File
import java.net.InetAddress
import java.net.Socket
import javax.net.SocketFactory

/**
 * The playback stack's TCP receive window (F1, spec 2026-12-08).
 *
 * A distant CDN is limited by how much data this box can have in flight, and
 * Android's default receive buffer is small next to a 4K remux: the fork that
 * inspired this measured 28 -> 86 Mbit/s on a far server after asking for a
 * larger window, with nearby servers unchanged.
 *
 * The gate is the whole point of this file. Asking for a big SO_RCVBUF turns
 * OFF the kernel's receive-window autotuning for that socket, so a socket that
 * cannot actually be granted more than the kernel's own ceiling ends up worse
 * than the default - it is stuck at a fixed window the kernel would otherwise
 * have grown on a fast link. The request is therefore only made when a probe
 * proves the box grants MORE than its autotuning ceiling
 * (`/proc/sys/net/ipv4/tcp_rmem`'s last value).
 *
 * Probe once per process, on a throwaway socket: ask for the window, read back
 * what the kernel granted, compare. `null` ceiling (an unreadable procfs entry,
 * which some locked-down kernels do) falls back to the only rule that cannot
 * hurt: ask only when the grant is the full request.
 *
 * Playback only. The API/tracker clients send small documents and are left
 * alone deliberately, and libmpv does its own networking, so an MPV session
 * never passes through here.
 */
object PlaybackSocketTuning {

    /** What a 4K remux wants in flight; the kernel may grant less. */
    internal const val REQUESTED_RX_BYTES = 8 * 1024 * 1024

    /**
     * One decision, made once per process, named for the paste.
     *
     * [ceiling] is the kernel's autotuning maximum (`tcp_rmem`'s third value),
     * or null when procfs could not be read. [granted] is what the probe's
     * `setsockopt` read back, which is the kernel's answer rather than ours.
     */
    data class Decision(
        val requested: Int,
        val granted: Int,
        val ceiling: Int?,
        val used: Boolean
    ) {
        /** The COPY DIAGNOSTICS line: one line, no URL, no headers. */
        val line: String
            get() = "PLAYBACK: socket rx requested=$requested granted=$granted " +
                "ceiling=${ceiling ?: "?"} used=$used"
    }

    /**
     * The rule, as a function so it can be pinned without a socket.
     *
     * Ask only when the grant beats the ceiling: at or below it, asking has
     * bought nothing and has cost autotuning. With no ceiling to compare
     * against, ask only for a full grant.
     */
    internal fun decide(requested: Int, granted: Int, ceiling: Int?): Boolean =
        if (ceiling == null) granted >= requested else granted > ceiling

    /** The process's decision, probed on first use and then cached. */
    val decision: Decision by lazy { probe() }

    /**
     * Playback sockets: TCP_NODELAY always, the larger receive window only when
     * [decision] says the box can use one.
     *
     * OkHttp creates the raw socket here before it connects, which is the only
     * moment SO_RCVBUF can be asked for, so the option lives in the factory.
     */
    val socketFactory: SocketFactory by lazy { TunedSocketFactory(decision.used) }

    private fun probe(): Decision {
        val ceiling = readCeiling()
        val granted = probeGrant(REQUESTED_RX_BYTES)
        // A probe that could not even set the option (an old kernel refusing a
        // window this size) reports nothing granted; asking again would only
        // repeat the failure on every socket.
        val usable = granted > 0 && decide(REQUESTED_RX_BYTES, granted, ceiling)
        return Decision(REQUESTED_RX_BYTES, granted, ceiling, usable)
    }

    /**
     * The kernel's autotuning maximum, from the last field of `tcp_rmem`
     * ("min default max"). A host may not expose it; that is not an error.
     */
    private fun readCeiling(): Int? = runCatching {
        val text = File("/proc/sys/net/ipv4/tcp_rmem").readText().trim()
        text.split(Regex("\\s+")).lastOrNull()?.toIntOrNull()?.takeIf { it > 0 }
    }.getOrNull()

    /**
     * Ask a throwaway socket for [bytes] and report what it got.
     *
     * The kernel doubles what `setsockopt` stores (bookkeeping overhead), so the
     * readable value is halved to compare like with like against `tcp_rmem`.
     */
    private fun probeGrant(bytes: Int): Int = runCatching {
        val probe = SocketFactory.getDefault().createSocket()
        try {
            probe.receiveBufferSize = bytes
            probe.receiveBufferSize / 2
        } finally {
            runCatching { probe.close() }
        }
    }.getOrDefault(0)

    private class TunedSocketFactory(private val largeWindow: Boolean) : SocketFactory() {

        private val delegate: SocketFactory = SocketFactory.getDefault()

        override fun createSocket(): Socket = delegate.createSocket().tuned()

        override fun createSocket(host: String, port: Int): Socket =
            delegate.createSocket(host, port).tuned()

        override fun createSocket(
            host: String,
            port: Int,
            localHost: InetAddress,
            localPort: Int
        ): Socket = delegate.createSocket(host, port, localHost, localPort).tuned()

        override fun createSocket(host: InetAddress, port: Int): Socket =
            delegate.createSocket(host, port).tuned()

        override fun createSocket(
            address: InetAddress,
            port: Int,
            localAddress: InetAddress,
            localPort: Int
        ): Socket = delegate.createSocket(address, port, localAddress, localPort).tuned()

        private fun Socket.tuned(): Socket = apply {
            // Never fatal: a box that refuses either option still plays, with
            // the default Nagle/window behaviour it had before this file.
            runCatching { tcpNoDelay = true }
            if (largeWindow) runCatching { receiveBufferSize = REQUESTED_RX_BYTES }
        }
    }
}
