package com.kennyb1201.kbstream.data.iptv

import android.util.Log
import com.kennyb1201.kbstream.data.iptv.db.EpgChannelEntity
import com.kennyb1201.kbstream.data.iptv.db.EpgProgramEntity
import com.kennyb1201.kbstream.data.iptv.db.IptvDao
import com.kennyb1201.kbstream.data.reporting.Redaction
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.io.SequenceInputStream
import java.nio.charset.Charset
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.GZIPInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import kotlinx.coroutines.currentCoroutineContext

/**
 * Storage reserve for the guide database volume.
 *
 * Measured on guide databases: live guide files reach hundreds of MB
 * (`EpgWindow` documents four profiles at ~982 MB total), and WAL can hold
 * the whole write transaction before checkpointing. 64 MiB leaves room for
 * SQLite to finish/checkpoint the live guide and for the rest of the app to
 * keep writing without touching a decompressed-download size ceiling.
 */
internal const val GUIDE_STORAGE_RESERVE_BYTES = 64L * 1024 * 1024

/** The typed guard a guide storage failure came from, named in the paste. */
enum class GuideStorageReason(val token: String) {
    DB_CEILING("db-ceiling"),
    RESERVE("reserve"),
    SQLITE_FULL("sqlite-full")
}

/**
 * Typed storage failure: low free space or SQLite disk-full while staging or
 * promoting a guide. It is deliberately not an HTTP/download-size error.
 *
 * `reason` and the two byte counts are recorded so diagnostics and the status
 * surface can name the guard without reading logcat. `dbBytes` is the main
 * database file only (WAL/SHM sidecars are excluded from any size report).
 */
class GuideStorageException(
    message: String,
    cause: Throwable? = null,
    val reason: GuideStorageReason = GuideStorageReason.SQLITE_FULL,
    val dbBytes: Long? = null,
    val freeBytes: Long? = null
) : Exception(message, cause) {
    val reasonToken: String get() = reason.token
}

/**
 * Batch B2: a guide body crossed the importer's decompressed-byte or row
 * ceiling. Deterministic for the same bytes, so it is never retried; the live
 * guide is untouched and the staged rows are swept.
 */
class GuideImportLimitException(message: String) : Exception(message)

/** The importer's own raw live counters, independent of any screen's pass state. */
internal data class GuideImportLiveCut(
    val phase: GuideImportPhase,
    val rowsParsed: Int,
    val bytesRead: Long
)

private class LiveCounters {
    @Volatile var phase: GuideImportPhase = GuideImportPhase.READING
    @Volatile var rowsParsed: Int = 0
    @Volatile var bytesRead: Long = 0L

    fun reset() {
        phase = GuideImportPhase.READING
        rowsParsed = 0
        bytesRead = 0L
    }

    fun cut(): GuideImportLiveCut = GuideImportLiveCut(phase, rowsParsed, bytesRead)
}

/**
 * XMLTV import that resolves its DAO per batch instead of pinning one.
 *
 * An import runs for minutes — a guide routinely runs to a few hundred megabytes decompressed, hundreds of
 * thousand-row batches, paused by [EpgWriteGate] while something plays — and
 * the profile-scoped [IptvDatabase] instance behind a DAO can be retired and
 * closed inside that window. A captured DAO then killed the whole import on its
 * next batch with
 *
 *   IllegalStateException: attempt to re-open an already-closed object:
 *     SQLiteDatabase: /data/.../<profile>.iptv_epg.db
 *
 * (and, while a replacement instance was opening on the same file, a
 * SQLITE_BUSY "database is locked"). Resolving through [daoProvider] per batch
 * follows whatever instance the database layer currently has open for that
 * profile, which is also the instance every read path uses.
 */
class XmltvImporter(
    /**
     * Resolves the DAO of the profile this import belongs to. [IptvRepository]
     * supplies this and pins the profile: it fails the import if the active
     * profile changed, so a guide can never be promoted into another profile's
     * database.
     */
    private val daoProvider: () -> IptvDao,

    /**
     * Keys of every channel the loaded playlist could match, from
     * [playlistEpgMatchKeys]. Programs whose channel is known to be
     * unreachable are skipped.
     *
     * The guide only ever reads programs for channels that matched a playlist
     * entry ([IptvRepository] queries them by matched channel id), so the rows a
     * large provider ships for its other few thousand channels are pure import
     * cost: the batched inserts, the staging -> live swap that re-keys every
     * row, and the size of the guide database. Skipping them cannot hide a
     * channel, because an unmatched guide channel is never displayed in the
     * first place.
     *
     * Empty means "no playlist known" and keeps everything, which is what the
     * background worker falls back to when no cached playlist can be read.
     */
    private val playlistMatchKeys: Set<String> = emptySet(),

    /**
     * Usable bytes on the guide database volume, or null when this importer was
     * constructed without a volume (pure JVM tests).
     */
    private val usableSpaceBytes: (() -> Long?)? = null,

    /** Reserve kept free before/after guide writes; see [GUIDE_STORAGE_RESERVE_BYTES]. */
    private val storageReserveBytes: Long = GUIDE_STORAGE_RESERVE_BYTES,

    /**
     * Diagnostic only: the live guide database's MAIN file size, or null when
     * the caller cannot measure it (pure JVM tests). Sidecars are excluded so
     * a staging WAL high-water mark is never mistaken for live guide size.
     *
     * There is deliberately no fixed DB-size import gate: the measured
     * legitimate guide is 519 MiB at rest on Kenny's 16,285-channel lineup,
     * and an import's staging peak can exceed that. The commissioned bound is
     * the free-space reserve below.
     */
    private val dbSizeBytes: (() -> Long?)? = null
) {

    private val dao: IptvDao get() = daoProvider()

    suspend fun import(sourceUrl: String, input: InputStream): GuideImportStats {
        val now = System.currentTimeMillis()
        return import(
            sourceUrl = sourceUrl,
            input = input,
            windowStartMs = now - DEFAULT_PAST_WINDOW_MS,
            windowEndMs = now + DEFAULT_FUTURE_WINDOW_MS
        )
    }

    /** Imports one guide source over a known window, starting from scratch. */
    suspend fun import(
        sourceUrl: String,
        input: InputStream,
        windowStartMs: Long,
        windowEndMs: Long
    ): GuideImportStats = import(
        sourceUrl = sourceUrl,
        input = input,
        windowStartMs = windowStartMs,
        windowEndMs = windowEndMs,
        resume = null,
        checkpoint = null
    )

    /**
     * The same import, with the resume checkpoint this module's repository wires.
     *
     * [resume] is a [GuideImportCheckpoint] the caller has ALREADY validated
     * (see [resumeCheckpoint]): the staged rows of a stopped attempt are kept and
     * this parse skips the rows they already hold. [checkpoint] is where the
     * attempt records what it has staged after every flush, so a stop leaves the
     * next attempt something to resume from. Both null is the fresh import
     * above, which behaves exactly as it always did - including sweeping a
     * failed attempt's leftovers.
     *
     * `internal` because a [GuideImportCheckpoint] is: the resume is an import
     * detail of this package, and the public surface stays "parse this stream
     * over this window".
     */
    internal suspend fun import(
        sourceUrl: String,
        input: InputStream,
        windowStartMs: Long,
        windowEndMs: Long,
        resume: GuideImportCheckpoint?,
        checkpoint: GuideImportCheckpointSink?
    ): GuideImportStats = withContext(Dispatchers.Default) {
        // Every import serializes on one process-wide mutex, but the stall
        // watchdog measures only the SHARED progress counters - so a manual
        // import queued behind a worker's import of another source published
        // no progress while merely WAITING, was aborted at three minutes,
        // retried onto the same mutex, and surfaced EpgStalledException for a
        // perfectly healthy provider. Publishing "waiting" lets the watchdog
        // suspend its clock until this import has actually begun reading.
        // I4: serialize only the same source, so one dead source never blocks
        // another source's import. Different sources can parse and promote in
        // parallel with independent staging keys and transactions.
        val sourceMutex = SOURCE_MUTEXES.getOrPut(sourceUrl.trim()) { Mutex() }
        GuideImportProgress.beginWaiting(sourceUrl)
        try {
            sourceMutex.lock()
        } finally {
            // Ends as soon as the lock is HELD: from here this import is the
            // one reading, and its own watchdog must run.
            GuideImportProgress.endWaiting(sourceUrl)
        }
        try {
            importInternal(sourceUrl, input, windowStartMs, windowEndMs, resume, checkpoint)
        } finally {
            sourceMutex.unlock()
        }
    }

    private suspend fun importInternal(
    sourceUrl: String,
    input: InputStream,
    windowStartMs: Long,
    windowEndMs: Long,
    resume: GuideImportCheckpoint?,
    checkpoint: GuideImportCheckpointSink?
): GuideImportStats {
    var xmlInput: InputStream? = null
    var counting: CountingInputStream? = null
    var truncatedFields = 0

    // Rows are parsed into a STAGING source key first and only promoted to
    // the real source URL once the whole document parsed successfully.
    // Previously the live guide was cleared BEFORE parsing, so a truncated
    // download / malformed XML mid-stream left the user with an EMPTY guide
    // until the next successful refresh.
    val stagingUrl = "$sourceUrl@importing"

    try {
        dateParseFailureLogsRemaining = MAX_DATE_PARSE_FAILURE_LOGS

        val startedAt = System.currentTimeMillis()
        val live = liveCountersFor(sourceUrl)
        live.reset()
        val cancellationJob = currentCoroutineContext()[Job]
        val ensureParseActive: () -> Unit = { cancellationJob?.ensureActive() }
        // Guide URLs are redacted like playlist URLs: an Xtream-style provider
        // puts the account username and password in the query string.
        Log.i(TAG, "IMPORT START source=${Redaction.url(sourceUrl)}")
        Log.i(TAG, "IMPORT WINDOW start=$windowStartMs end=$windowEndMs")

        // A resumed attempt KEEPS the rows the stopped one staged and skips them
        // as the document is re-walked ([resumeRows]); only a fresh attempt
        // sweeps, exactly as every attempt used to. The sweep stays unconditional
        // on that side because a failed attempt with no checkpoint leaves rows
        // nothing would ever claim.
        val resumeRows = GuideImportResumeRows(resume)
        if (!resumeRows.resumed) {
            dao.clearGuideBySource(stagingUrl)
        }
        // Remember whether the live guide still has rows at all (a first
        // import has nothing to protect).
        val hadLiveGuide = dao.hasChannelsForSource(sourceUrl)
        // The EMPTY-FEED guard's evidence, read before this import writes
        // anything: how many programs the live guide holds inside the very
        // window this import would replace. Read up front so the decision at
        // the swap is about the guide the viewer had, not about whatever the
        // staging writes left behind (they cannot touch live rows, but reading
        // once makes that explicit). See the guard before the swap below.
        val liveProgramsInWindow = dao.countProgramsForSourceInWindow(
            sourceUrl,
            windowStartMs,
            windowEndMs
        )
        // Every staged row carries this id instead of a copy of the URL (see
        // EpgSourceEntity). Resolved once per import, not once per row.
        val stagingSourceId = dao.ensureSourceId(stagingUrl)

        val bufferedInput = if (input is BufferedInputStream) input else BufferedInputStream(input)
        bufferedInput.mark(2)
        val b1 = bufferedInput.read()
        val b2 = bufferedInput.read()
        bufferedInput.reset()

        val decodedInput = if (b1 == GZIP_MAGIC_1 && b2 == GZIP_MAGIC_2) {
            GZIPInputStream(bufferedInput)
        } else {
            bufferedInput
        }
        // Counts what the parser pulls, so the setup screen can show the guide
        // arriving rather than merely claiming it is (see GuideImportProgress).
        // This is the single decompressed-byte counter: guide imports have NO
        // total decompressed-byte ceiling because guides are streamed, window-
        // filtered, staged and promoted. A legitimate guide routinely exceeds
        // 150 MiB decompressed (see GuideImportProgress); protection is on
        // single fields, stored rows/storage, time and stall instead.
        val byteCounter = CountingInputStream(
            delegate = decodedInput,
            maxBytes = MAX_GUIDE_DECOMPRESSED_BYTES
        ) { total -> live.bytesRead = total }
        counting = byteCounter
        xmlInput = byteCounter

        // I1: honour the XML declaration's encoding, not UTF-8 blindly. Probe
        // the first block, strip a BOM, then replay the prefix through the
        // sanitizing reader so the parser sees the same bytes as before.
        val probe = ByteArray(512)
        var probed = 0
        while (probed < probe.size) {
            val read = byteCounter.read(probe, probed, probe.size - probed)
            if (read < 0) break
            probed += read
        }
        val prefix = probe.copyOf(probed)
        val (declaredCharset, bomBytes) = detectXmltvCharset(prefix)
        val replay = if (bomBytes < prefix.size) {
            SequenceInputStream(
                ByteArrayInputStream(prefix, bomBytes, prefix.size - bomBytes),
                byteCounter
            )
        } else {
            byteCounter
        }

        val onTruncatedField: () -> Unit = { truncatedFields++ }
        val factory = XmlPullParserFactory.newInstance().apply {
            isNamespaceAware = false
        }
        val parser = factory.newPullParser().apply {
            // XmlPullParser throws on an unescaped '&' anywhere in the document
            // (routine in real description text), and that one exception fails
            // the whole import — the provider's guide then never updates, with
            // nothing on screen explaining why. Escape invalid entity
            // references as the stream is consumed instead; well-formed ones
            // pass through byte-for-byte.
            setInput(
                BoundedXmltvFieldReader(
                    delegate = XmltvEntitySanitizingReader(
                        InputStreamReader(replay, declaredCharset)
                    ),
                    caps = BOUNDED_FIELD_CAPS,
                    onTruncated = onTruncatedField
                )
            )
        }

        val channelBatch = ArrayList<EpgChannelEntity>(CHANNEL_BATCH_SIZE)
        val programBatch = ArrayList<EpgProgramEntity>(PROGRAM_BATCH_SIZE)

        // Whether any playlist channel can reach each guide channel, keyed the
        // way a <programme channel="..."> value is normalized
        // ([normalizeEpgChannelKey]). A channel missing from this map has not
        // been read yet, which fails open (see the program branch).
        val channelMatchability = HashMap<String, Boolean>(1024)

        var parsedChannels = 0
        var parsedPrograms = 0
        var keptPrograms = 0
        var skippedPrograms = 0
        var droppedPrograms = 0

        // How much is actually IN the staging table: the resumed attempt's rows
        // plus every batch this attempt has flushed. The checkpoint is written
        // from these, after each flush returns.
        var flushedChannels = resume?.stagedChannels ?: 0
        var flushedPrograms = resume?.stagedPrograms ?: 0
        // H5: FTS costs are paid inside the program staging inserts (the FTS
        // triggers fire per row), so timing the flush measures the real cost.
        var stagingMs = 0L

        fun recordCheckpoint() {
            checkpoint?.staged(flushedChannels, flushedPrograms, byteCounter.totalBytes)
        }

        /**
         * B3: stop before the next write when the guide volume is below its
         * reserve. The live guide is never touched. Staged rows for THIS source
         * are swept when free space is already below the reserve - retaining
         * them is exactly what keeps the volume there; the repository clears
         * this source's checkpoint for [GuideStorageException].
         */
        suspend fun checkStorageGuard(phase: String) {
            val dbBytes = runCatching { dbSizeBytes?.invoke() }.getOrNull()
            val freeBytes = runCatching { usableSpaceBytes?.invoke() }.getOrNull() ?: return
            if (freeBytes >= storageReserveBytes) return
            val swept = runCatching { dao.clearGuideBySource(stagingUrl) }.isSuccess
            Log.e(
                TAG,
                "IMPORT STORAGE GUARD source=${Redaction.url(sourceUrl)} phase=$phase " +
                    "reason=reserve dbBytes=${dbBytes ?: -1L} freeBytes=$freeBytes " +
                    "reserveBytes=$storageReserveBytes " +
                    "decompressedBytes=${byteCounter.totalBytes} truncatedFields=$truncatedFields " +
                    "sweptStaged=$swept"
            )
            throw GuideStorageException(
                "guide storage below reserve dbBytes=${dbBytes ?: -1L} " +
                    "freeBytes=$freeBytes reserveBytes=$storageReserveBytes",
                reason = GuideStorageReason.RESERVE,
                dbBytes = dbBytes,
                freeBytes = freeBytes
            )
        }

        suspend fun flushChannelBatch() {
            if (channelBatch.isNotEmpty()) checkStorageGuard("channel-flush")
            flushedChannels += flushChannels(channelBatch)
            recordCheckpoint()
        }

        suspend fun flushProgramBatch() {
            if (programBatch.isNotEmpty()) checkStorageGuard("program-flush")
            val flushStartedMs = System.currentTimeMillis()
            flushedPrograms += flushPrograms(programBatch)
            stagingMs += System.currentTimeMillis() - flushStartedMs
            // B1: rows move on every batch flush, not only every 10,000 parse
            // hits, so progress never looks frozen between log intervals.
            GuideImportProgress.rows(parsedPrograms)
            live.rowsParsed = parsedPrograms
            recordCheckpoint()
        }

        var eventType = parser.eventType
        while (eventType != XmlPullParser.END_DOCUMENT) {
            currentCoroutineContext().ensureActive()

            if (eventType == XmlPullParser.START_TAG) {
                when (parser.name) {
                    "channel" -> {
                        if (parsedChannels >= MAX_GUIDE_CHANNELS) {
                            throw GuideImportLimitException("guide channel row cap exceeded")
                        }
                        readChannel(
                            parser,
                            stagingSourceId,
                            onTruncatedField,
                            ensureParseActive
                        )?.let { channel ->
                            parsedChannels++
                            // Decided once per channel, from the ids and alias
                            // keys this file spells it with - the same two
                            // indexes the matcher will read later.
                            channelMatchability[normalizeEpgChannelKey(channel.id)] =
                                guideChannelCanMatch(
                                    channelId = channel.id,
                                    aliasKeys = channel.allDisplayNames.split('|'),
                                    playlistKeys = playlistMatchKeys
                                )
                            // Already staged by the attempt this one resumes: it
                            // is in the table, so re-inserting it is the work
                            // the resume exists to skip.
                            if (!resumeRows.channelAlreadyStaged()) {
                                channelBatch.add(channel)
                            }
                        }

                        if (channelBatch.size >= CHANNEL_BATCH_SIZE) {
                            flushChannelBatch()
                        }

                        if (parsedChannels > 0 && parsedChannels % CHANNEL_LOG_INTERVAL == 0) {
                            logProgress(
                                sourceUrl = sourceUrl,
                                parsedChannels = parsedChannels,
                                parsedPrograms = parsedPrograms,
                                keptPrograms = keptPrograms,
                                bytesRead = byteCounter.totalBytes,
                                truncatedFields = truncatedFields
                            )
                        }
                    }

                    "programme" -> {
                        if (parsedPrograms >= MAX_GUIDE_PROGRAMS) {
                            throw GuideImportLimitException("guide program row cap exceeded")
                        }
                        parsedPrograms++
                        live.rowsParsed = parsedPrograms

                        // A whole block for a channel the playlist can never
                        // reach is skipped before title/description/category
                        // are even read. A channel that has not been seen yet
                        // (a file that lists programs before channels) has
                        // no entry, and an unknown channel is KEPT: the filter
                        // may only ever drop rows it is sure about.
                        if (shouldSkipProgram(parser, channelMatchability, onTruncatedField)) {
                            skippedPrograms++
                            skip(parser, ensureParseActive)
                        } else {
                            readProgram(
                                parser = parser,
                                sourceId = stagingSourceId,
                                windowStartMs = windowStartMs,
                                windowEndMs = windowEndMs,
                                onTruncatedField = onTruncatedField,
                                ensureActive = ensureParseActive
                            )?.let { program ->
                                // Counted whether or not it is re-inserted: it is
                                // part of what this import ends up holding, and
                                // the empty-feed guard is about the document.
                                keptPrograms++
                                if (!resumeRows.programAlreadyStaged()) {
                                    programBatch.add(program)
                                }

                                if (programBatch.size >= PROGRAM_BATCH_SIZE) {
                                    flushProgramBatch()
                                }
                            }
                        }

                        if (parsedPrograms % PROGRAM_LOG_INTERVAL == 0) {
                            logProgress(
                                sourceUrl = sourceUrl,
                                parsedChannels = parsedChannels,
                                parsedPrograms = parsedPrograms,
                                keptPrograms = keptPrograms,
                                bytesRead = byteCounter.totalBytes,
                                truncatedFields = truncatedFields
                            )
                        }
                    }
                }
            }

            eventType = parser.next()
        }

        flushChannelBatch()
        flushProgramBatch()

        // I2: prune orphan programmes (their channel is not in this guide) and
        // collapse duplicate channel/start variants before the swap. The stats
        // then report what the staging table actually holds, not raw parse hits.
        EpgWriteGate.holdWhilePlaying()
        dao.deleteOrphanProgramsForSourceId(stagingSourceId)
        dao.dedupeProgramsForSourceId(stagingSourceId)
        val keptBeforeCleanup = keptPrograms
        keptPrograms = dao.countProgramsForSourceId(stagingSourceId)
        droppedPrograms = (keptBeforeCleanup - keptPrograms).coerceAtLeast(0)

        // Full document parsed: atomically swap the staged rows into the
        // live guide. @Transaction — the old guide is never briefly absent
        // while reads land between the delete and the re-key.
        //
        // A cancelled import must not promote anything: the whole point of the
        // staging key is that only the attempt that is still wanted can swap.
        // The watchdog's retry displaces the wedged attempt and cancels it
        // (see IptvRepository.importGuide), but an import unwedging in the same
        // instant could otherwise reach this line, delete the retry's finished
        // live guide and promote its own partial leftovers. Checked HERE as
        // well as at the batch flushes, because this write is the one that is
        // destructive rather than additive.
        currentCoroutineContext().ensureActive()
        ensureParseActive()
        checkStorageGuard("promotion")

        // ── the empty-feed guard ──────────────────────────────────────────
        // A parse that kept CHANNELS and zero programs is not an update: the
        // provider froze, or its generator returned an empty schedule. Swapping
        // it in replaced a guide that had programs with one that has none, and
        // the viewer got "No program data" on every channel with nothing
        // anywhere saying why. A zero-kept import is therefore REFUSED: the
        // live rows stay exactly as they are, the staged rows are discarded,
        // and the pass ends as `EMPTY_FEED_KEPT_LIVE` - explicitly NOT an
        // error, so no exception, no watchdog retry, no failure banner.
        //
        // UNCONDITIONALLY, and that is the blank-guide recurrence's fix. The
        // refusal used to also require `liveProgramsInWindow > 0` - a guide
        // that still held programs in THIS window, i.e. one worth protecting.
        // The state it was supposed to save the viewer from is exactly the
        // state that disarmed it: once the stored window had expired there was
        // nothing left in it to count, so an empty feed was PROMOTED (the live
        // rows deleted, zero rows re-keyed), the caller saw a successful import
        // and stamped the guide fresh, and every automatic retry stayed
        // suppressed for another 12h - so the blank guide could not recover on
        // its own. With an expired window there is nothing to lose by
        // refusing: the channels stay, the marker stays honest, and the next
        // cadence retries.
        //
        // A FIRST import that keeps no programs lands here too, and that is the
        // same case: there is nothing to promote and nothing to protect. The
        // pre-import state is what the screens already say for a guide that has
        // never landed ("Lineup not loaded", "No program data").
        //
        // The zero-yield case only: a healthy import that keeps fewer programs
        // than the one before it is a provider's business, not a refusal.
        //
        // Nothing is left to re-download: the RESPONSE was current (the caller
        // stores its validators as usual), it is the CONTENT that is empty, and
        // when the feed regenerates its validators change and the next refresh
        // fetches it in full.
        // I2 shrink guard: one programme, or a feed that collapsed to less than
        // a tenth of the live guide in this window, never replaces the full
        // guide. Keep the last good guide and surface the existing kept-live
        // status instead of calling a partial feed complete.
        val suspiciousShrink = liveProgramsInWindow > 1 && (
            keptPrograms <= 1 ||
                keptPrograms * SHRINK_GUARD_DENOMINATOR < liveProgramsInWindow
            )
        if (keptPrograms == 0 || suspiciousShrink) {
            // The staged rows go, exactly as a failed attempt's are swept at
            // the start of the next one - but now, so the discarded parse
            // cannot sit in the database waiting for that next import.
            dao.clearGuideBySource(stagingUrl)
            val refused = GuideImportStats(
                parsedChannels = parsedChannels,
                parsedPrograms = parsedPrograms,
                keptPrograms = keptPrograms,
                skippedPrograms = skippedPrograms,
                droppedPrograms = droppedPrograms,
                emptyFeedKeptLive = keptPrograms == 0,
                shrinkGuardKeptLive = suspiciousShrink,
                resumed = resumeRows.resumed,
                bytesRead = byteCounter.totalBytes,
                truncatedFields = truncatedFields,
                stagingMs = stagingMs
            )
            logImportEnd(
                sourceUrl = sourceUrl,
                stats = refused,
                promoted = false,
                hadLiveGuide = hadLiveGuide,
                liveProgramsInWindow = liveProgramsInWindow,
                elapsedMs = System.currentTimeMillis() - startedAt
            )
            // Both window facts are named so the two refusals are
            // distinguishable in a capture: an expired window
            // (`liveProgramsInWindow=0`) is the blank-guide case that used to be
            // promoted, a populated one is the frozen-feed case the guard was
            // built for.
            Log.w(
                TAG,
                "IMPORT GUARD refused source=${Redaction.url(sourceUrl)} " +
                    "reason=${if (suspiciousShrink) "shrink" else "empty"} " +
                    "keptPrograms=$keptPrograms liveProgramsInWindow=$liveProgramsInWindow " +
                    "hadLiveGuide=$hadLiveGuide"
            )
            return refused
        }

        // This is the single heaviest guide write (re-keying every imported
        // row), so it is the one most worth deferring past playback.
        EpgWriteGate.holdWhilePlaying()
        // The one write nothing can report from inside: it is a single
        // transaction, so on a large guide the screen would otherwise sit on
        // the last parse count for a minute or more.
        live.phase = GuideImportPhase.SAVING
        GuideImportProgress.phase(GuideImportPhase.SAVING)
        // Kept outside the try so the failure can be rethrown WITH the cause
        // (see the !swapped branch below).
        var swapFailure: Throwable? = null
        val swapped = try {
            dao.swapStagedGuideIntoLive(
                sourceUrl = sourceUrl,
                stagingUrl = stagingUrl
            )
            true
        } catch (cancellation: kotlinx.coroutines.CancellationException) {
            // Never swallow structured cancellation: rethrow so the caller's
            // scope teardown still cancels cleanly.
            throw cancellation
        } catch (swapError: Throwable) {
            Log.e(TAG, "IMPORT SWAP FAILED source=${Redaction.url(sourceUrl)}", Redaction.throwable(swapError))
            swapFailure = swapError
            false
        }

        val stats = GuideImportStats(
            parsedChannels = parsedChannels,
            parsedPrograms = parsedPrograms,
            keptPrograms = keptPrograms,
            skippedPrograms = skippedPrograms,
            droppedPrograms = droppedPrograms,
            resumed = resumeRows.resumed,
            bytesRead = byteCounter.totalBytes,
            truncatedFields = truncatedFields,
            stagingMs = stagingMs
        )
        logImportEnd(
            sourceUrl = sourceUrl,
            stats = stats,
            promoted = swapped,
            hadLiveGuide = hadLiveGuide,
            liveProgramsInWindow = liveProgramsInWindow,
            elapsedMs = System.currentTimeMillis() - startedAt
        )

        if (!swapped) {
            // Nothing was promoted; surface the failure so the caller's retry
            // logic still sees the import as unsuccessful. The cause is
            // attached deliberately: this write is the heaviest of the import
            // and the most likely to lose the profile-scoped database, and the
            // caller recognizes a swap by walking the cause chain
            // (data/db/DatabaseSwapRetry.kt). A bare message here would read as
            // a real failure and the guide would be left empty.
            throw IllegalStateException(
                "guide swap failed for source=${Redaction.url(sourceUrl)}",
                swapFailure
            )
        }

        // Handed back so the caller can TELL the viewer what landed instead of
        // returning to zero in silence: "Imported 128,400 programs" is the same
        // figure as the IMPORT END line just logged, which until now only
        // logcat ever saw.
        return stats
    } catch (error: Throwable) {
        // The staged rows may be half-written; they live under the staging
        // key and are swept at the start of the next attempt, so the live
        // guide (if any) is untouched by a failed import. A storage failure is
        // typed honestly and sweeps this source's staged rows (never live rows,
        // never another source) so retained staging does not keep the volume
        // below its reserve.
        val storageFailure =
            if (error is GuideStorageException) error
            else if (isStorageFull(error)) {
                val dbBytes = runCatching { dbSizeBytes?.invoke() }.getOrNull()
                val freeBytes = runCatching { usableSpaceBytes?.invoke() }.getOrNull()
                GuideStorageException(
                    "guide storage write failed dbBytes=${dbBytes ?: -1L} " +
                        "freeBytes=${freeBytes ?: -1L}",
                    error,
                    GuideStorageReason.SQLITE_FULL,
                    dbBytes,
                    freeBytes
                )
            } else null
        var limitFailure: GuideImportLimitException? = error as? GuideImportLimitException
        var cause: Throwable? = error.cause
        while (limitFailure == null && cause != null) {
            limitFailure = cause as? GuideImportLimitException
            cause = cause.cause
        }
        if (storageFailure != null || limitFailure != null) {
            runCatching { dao.clearGuideBySource("$sourceUrl@importing") }
        }
        val failure = storageFailure ?: limitFailure ?: error
        Log.e(
            TAG,
            "IMPORT FAILED source=${Redaction.url(sourceUrl)} " +
                "decompressedBytes=${counting?.totalBytes ?: 0L} " +
                "truncatedFields=$truncatedFields " +
                "reason=${if (storageFailure != null) "storage" else "failure"}",
            Redaction.throwable(failure)
        )
        throw failure
    } finally {
        runCatching { xmlInput?.close() ?: input.close() }
    }
}

    /**
     * `IMPORT END`, the one line every import leaves: what it parsed, how much
     * of that was kept, whether it was promoted, and - since the empty-feed
     * guard exists - what the live guide held in the window it would have
     * replaced.
     */
    private fun logImportEnd(
        sourceUrl: String,
        stats: GuideImportStats,
        promoted: Boolean,
        hadLiveGuide: Boolean,
        liveProgramsInWindow: Int,
        elapsedMs: Long
    ) {
        Log.i(
            TAG,
            "IMPORT END channels=${stats.parsedChannels} " +
                "parsedPrograms=${stats.parsedPrograms} " +
                "keptPrograms=${stats.keptPrograms} " +
                "skippedPrograms=${stats.skippedPrograms} " +
                "droppedPrograms=${stats.droppedPrograms} promoted=$promoted " +
                "hadLiveGuide=$hadLiveGuide liveProgramsInWindow=$liveProgramsInWindow " +
                "decompressedBytes=${stats.bytesRead} truncatedFields=${stats.truncatedFields} " +
                "stagingMs=${stats.stagingMs} elapsedMs=$elapsedMs source=${Redaction.url(sourceUrl)}"
        )
    }

    /** Inserts [batch] and answers how many rows it stored (0 for an empty batch). */
    private suspend fun flushChannels(batch: MutableList<EpgChannelEntity>): Int {
    if (batch.isEmpty()) return 0
    val count = batch.size
    // Holding inside the flush also parks the parse loop above it, so a
    // running import stops pulling the (possibly 60 MB) guide off the
    // network while the player is up - not just the row write.
    EpgWriteGate.holdWhilePlaying()
    dao.insertChannels(batch)
    batch.clear()
    currentCoroutineContext().ensureActive()
    return count
}

private suspend fun flushPrograms(batch: MutableList<EpgProgramEntity>): Int {
    if (batch.isEmpty()) return 0
    val count = batch.size
    EpgWriteGate.holdWhilePlaying()
    dao.insertPrograms(batch)
    batch.clear()
    currentCoroutineContext().ensureActive()
    return count
}

    private fun logProgress(
        sourceUrl: String,
        parsedChannels: Int,
        parsedPrograms: Int,
        keptPrograms: Int,
        bytesRead: Long,
        truncatedFields: Int
    ) {
        // The same numbers the log line carries, published for the screen: an
        // import that is working and one that is wedged look identical from
        // the outside, and this is what tells them apart.
        GuideImportProgress.rows(parsedPrograms)
        Log.i(
            TAG,
            "IMPORT PROGRESS channels=$parsedChannels parsedPrograms=$parsedPrograms " +
                "keptPrograms=$keptPrograms decompressedBytes=$bytesRead " +
                "truncatedFields=$truncatedFields source=${Redaction.url(sourceUrl)}"
        )
    }

    /**
     * Wraps the guide stream and mirrors its running byte count into
     * [GuideImportProgress] as the parser reads it, so the screen shows the
     * download moving even before the first `<programme>` has been counted.
     *
     * Republished once per [BYTE_REPORT_INTERVAL] at most: the parser reads in
     * small chunks, and a state write per chunk would cost more than the
     * parsing it is reporting on.
     */
    private class CountingInputStream(
        private val delegate: InputStream,
        private val maxBytes: Long = Long.MAX_VALUE,
        private val onRawBytes: (Long) -> Unit
    ) : InputStream() {

        private var total = 0L
        private var reported = 0L

        override fun read(): Int =
            delegate.read().also { byte -> if (byte >= 0) count(1) }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
            delegate.read(buffer, offset, length).also { read ->
                if (read > 0) count(read)
            }

        override fun available(): Int = delegate.available()

        /** What this stream has produced so far, for the import's checkpoint. */
        val totalBytes: Long get() = total

        override fun close() = delegate.close()

        private fun count(delta: Int) {
            total += delta
            if (total > maxBytes) {
                throw GuideImportLimitException(
                    "guide decompressed size cap exceeded maxBytes=$maxBytes"
                )
            }
            // B2: the raw heartbeat moves on every read, while the displayed
            // progress publishes at BYTE_REPORT_INTERVAL (128 KiB). A slow but
            // moving parse therefore never looks stalled.
            onRawBytes(total)
            if (total - reported >= BYTE_REPORT_INTERVAL) {
                reported = total
                GuideImportProgress.bytes(total)
            }
        }
    }

    private fun readChannel(
        parser: XmlPullParser,
        sourceId: Long,
        onTruncatedField: () -> Unit,
        ensureActive: () -> Unit
    ): EpgChannelEntity? {
        parser.require(XmlPullParser.START_TAG, null, "channel")

        val id = clippedAttribute(parser, "id", MAX_ID_CHARS, onTruncatedField).orEmpty()
        if (id.isBlank()) {
            skip(parser, ensureActive)
            return null
        }

        val displayNames = ArrayList<String>(2)
        var iconUrl: String? = null
        var checks = 0

        while (true) {
            if ((checks++ and 0x3F) == 0) ensureActive()
            val nextType = parser.next()
            // A guide truncated mid-<channel> must end this read, not spin:
            // readProgram/skip both handle END_DOCUMENT, and without the same
            // exit here an unclosed channel would leave the loop calling
            // next() forever - never suspending, so neither cancellation nor
            // the stall watchdog could stop it, holding the source mutex for the
            // rest of the process.
            if (nextType == XmlPullParser.END_DOCUMENT) return null
            if (nextType == XmlPullParser.END_TAG && parser.name == "channel") break
            if (nextType != XmlPullParser.START_TAG) continue

            when (parser.name) {
                "display-name" -> {
                    val text = boundedNextText(
                        parser,
                        MAX_DISPLAY_NAME_CHARS,
                        onTruncatedField,
                        ensureActive
                    ).trim()
                    if (text.isNotBlank()) displayNames.add(text)
                }
                "icon" -> {
                    iconUrl = clippedAttribute(parser, "src", MAX_ICON_URL_CHARS, onTruncatedField)
                    skip(parser, ensureActive)
                }
                else -> skip(parser, ensureActive)
            }
        }

        val aliasKeys = epgAliasKeys(id, displayNames)
        return EpgChannelEntity(
            id = id,
            sourceId = sourceId,
            primaryDisplayName = displayNames.firstOrNull().orEmpty(),
            allDisplayNames = aliasKeys.joinToString("|"),
            iconUrl = iconUrl?.ifBlank { null }
        )
    }

    private fun readProgram(
        parser: XmlPullParser,
        sourceId: Long,
        windowStartMs: Long,
        windowEndMs: Long,
        onTruncatedField: () -> Unit,
        ensureActive: () -> Unit
    ): EpgProgramEntity? {
        parser.require(XmlPullParser.START_TAG, null, "programme")

        val channelId = clippedAttribute(parser, "channel", MAX_ID_CHARS, onTruncatedField).orEmpty()
        val start = parseXmltvDate(parser.getAttributeValue(null, "start"))
        val end = parseXmltvDate(parser.getAttributeValue(null, "stop"))

        if (
            channelId.isBlank() ||
            end <= start ||
            end <= windowStartMs ||
            start >= windowEndMs
        ) {
            skip(parser, ensureActive)
            return null
        }

        var title = ""
        var description: String? = null
        var category: String? = null
        var checks = 0

        while (true) {
            if ((checks++ and 0x3F) == 0) ensureActive()
            when (parser.next()) {
                XmlPullParser.END_TAG -> if (parser.name == "programme") break
                XmlPullParser.END_DOCUMENT -> return null
                XmlPullParser.START_TAG -> when (parser.name) {
                    "title" -> title = boundedNextText(
                        parser,
                        MAX_TITLE_CHARS,
                        onTruncatedField,
                        ensureActive
                    ).trim()
                    // Read bounded (8,192 chars) before the existing 400-char
                    // storage clip: a hostile synopsis is consumed but never
                    // materialized past what the guide can use.
                    "desc" -> description = epgDescriptionForStorage(
                        boundedNextText(
                            parser,
                            MAX_DESCRIPTION_READ_CHARS,
                            onTruncatedField,
                            ensureActive
                        )
                    )
                    "category" -> category = boundedNextText(
                        parser,
                        MAX_CATEGORY_CHARS,
                        onTruncatedField,
                        ensureActive
                    ).trim().ifBlank { null }
                    else -> skip(parser, ensureActive)
                }
            }
        }

        return EpgProgramEntity(
            sourceId = sourceId,
            channelId = epgProgramChannelKey(channelId),
            title = title.ifBlank { "Untitled Program" },
            description = description,
            category = category,
            startUtcMillis = start,
            endUtcMillis = end
        )
    }

    /**
     * B1: consume the whole text element but retain at most [maxChars]. The
     * rest is discarded without growing a result string; a truncation only
     * increments the stat, never fails the import or changes ordinary fields.
     */
    private fun boundedNextText(
        parser: XmlPullParser,
        maxChars: Int,
        onTruncatedField: () -> Unit,
        ensureActive: () -> Unit
    ): String {
        if (parser.eventType != XmlPullParser.START_TAG) return ""
        val limit = maxChars.coerceAtLeast(1)
        val result = StringBuilder(minOf(limit, 1024))
        var truncated = false
        var checks = 0
        fun appendText(text: String?) {
            if (text.isNullOrEmpty()) return
            val remaining = limit - result.length
            if (remaining > 0) {
                if (text.length <= remaining) {
                    result.append(text)
                } else {
                    result.append(text, 0, remaining)
                }
            }
            if (text.length > remaining && !truncated) {
                truncated = true
                onTruncatedField()
            }
        }
        var depth = 1
        while (true) {
            if ((checks++ and 0xFF) == 0) ensureActive()
            val nextType = runCatching { parser.nextToken() }.getOrNull()
                ?: return result.toString()
            when (nextType) {
                XmlPullParser.END_DOCUMENT -> return result.toString()
                XmlPullParser.START_TAG -> depth++
                XmlPullParser.END_TAG -> {
                    depth--
                    if (depth == 0) return result.toString()
                }
                XmlPullParser.TEXT,
                XmlPullParser.CDSECT,
                XmlPullParser.ENTITY_REF -> appendText(parser.text)
            }
        }
    }

    private fun clippedAttribute(
        parser: XmlPullParser,
        name: String,
        maxChars: Int,
        onTruncatedField: () -> Unit
    ): String? {
        val raw = parser.getAttributeValue(null, name)?.trim() ?: return null
        if (raw.length <= maxChars) return raw
        onTruncatedField()
        return raw.substring(0, maxChars).trim()
    }

    private fun isStorageFull(error: Throwable): Boolean {
        var current: Throwable? = error
        var depth = 0
        while (current != null && depth < 8) {
            val name = current::class.java.simpleName
            val message = current.message.orEmpty()
            if (
                name.contains("SQLiteFullException") ||
                message.contains("SQLITE_FULL", ignoreCase = true) ||
                message.contains("SQLITE_IOERR", ignoreCase = true) ||
                message.contains("SQLITE_READONLY", ignoreCase = true) ||
                message.contains("database or disk is full", ignoreCase = true) ||
                message.contains("disk I/O error", ignoreCase = true) ||
                message.contains("readonly database", ignoreCase = true)
            ) {
                return true
            }
            current = current.cause
            depth++
        }
        return false
    }

    private fun parseXmltvDate(value: String?): Long {
        parseXmltvDateMillis(value)?.let { return it }

        // Unparseable (not merely blank): this is the case the budgeted log
        // exists for. See parseXmltvDateMillis for the accepted spellings.
        if (!value.isNullOrBlank() && dateParseFailureLogsRemaining > 0) {
            dateParseFailureLogsRemaining--
            Log.w(
                TAG,
                "DATE PARSE FAILED raw=${value.trim()} remaining=$dateParseFailureLogsRemaining"
            )
        }
        return 0L
    }

    /**
     * Whether the <programme> the parser is sitting on belongs to a channel
     * this import intends to keep. See [playlistMatchKeys]: with no playlist
     * known nothing is skipped, and an unread channel keeps its programs.
     */
    private fun shouldSkipProgram(
        parser: XmlPullParser,
        channelMatchability: Map<String, Boolean>,
        onTruncatedField: () -> Unit
    ): Boolean {
        if (playlistMatchKeys.isEmpty()) return false

        val channelKey = clippedAttribute(
            parser,
            "channel",
            MAX_ID_CHARS,
            onTruncatedField
        )
            ?.takeIf(String::isNotEmpty)
            ?.let(::normalizeEpgChannelKey)
            ?: return false

        return channelMatchability[channelKey] == false
    }

    private fun skip(parser: XmlPullParser, ensureActive: () -> Unit) {
        if (parser.eventType != XmlPullParser.START_TAG) return

        var depth = 1
        var checks = 0
        while (depth != 0) {
            if ((checks++ and 0xFF) == 0) ensureActive()
            when (parser.next()) {
                XmlPullParser.START_TAG -> depth++
                XmlPullParser.END_TAG -> depth--
                XmlPullParser.END_DOCUMENT -> return
            }
        }
    }

    /**
     * I1: read the declared XML encoding from the opening declaration and
     * return the charset plus how many BOM bytes to skip. Falls back to UTF-8.
     */
    private fun detectXmltvCharset(prefix: ByteArray): Pair<Charset, Int> {
        if (prefix.size >= 2 && prefix[0] == 0xFF.toByte() && prefix[1] == 0xFE.toByte()) {
            return Charsets.UTF_16LE to 2
        }
        if (prefix.size >= 2 && prefix[0] == 0xFE.toByte() && prefix[1] == 0xFF.toByte()) {
            return Charsets.UTF_16BE to 2
        }
        if (
            prefix.size >= 3 &&
            prefix[0] == 0xEF.toByte() &&
            prefix[1] == 0xBB.toByte() &&
            prefix[2] == 0xBF.toByte()
        ) {
            return Charsets.UTF_8 to 3
        }
        val head = String(prefix, Charsets.ISO_8859_1)
        val declared = Regex(
            "<\\?xml[^>]*encoding\\s*=\\s*[\"']([^\"']+)[\"']",
            RegexOption.IGNORE_CASE
        ).find(head)?.groupValues?.getOrNull(1)?.trim()
        if (!declared.isNullOrEmpty()) {
            val charset = runCatching { Charset.forName(declared) }.getOrNull()
            if (charset != null) return charset to 0
        }
        return Charsets.UTF_8 to 0
    }

    internal companion object {
        const val TAG = "XmltvImporter"
        const val SHRINK_GUARD_DENOMINATOR = 10
        const val CHANNEL_BATCH_SIZE = 500
        const val PROGRAM_BATCH_SIZE = 1000

        /** Batch B2: decompressed bytes and rows one guide source may consume. */
        const val MAX_GUIDE_DECOMPRESSED_BYTES = 512L * 1024L * 1024L

        const val MAX_GUIDE_CHANNELS = 100_000
        const val MAX_GUIDE_PROGRAMS = 2_000_000
        const val CHANNEL_LOG_INTERVAL = 5_000
        const val PROGRAM_LOG_INTERVAL = 10_000
        const val MAX_DATE_PARSE_FAILURE_LOGS = 20
        const val MAX_ID_CHARS = 512
        const val MAX_DISPLAY_NAME_CHARS = 1024
        const val MAX_TITLE_CHARS = 1024
        const val MAX_CATEGORY_CHARS = 1024
        const val MAX_ICON_URL_CHARS = 4096
        const val MAX_DESCRIPTION_READ_CHARS = 8192
        const val GZIP_MAGIC_1 = 0x1f

        val BOUNDED_FIELD_CAPS = mapOf(
            "id" to MAX_ID_CHARS,
            "display-name" to MAX_DISPLAY_NAME_CHARS,
            "title" to MAX_TITLE_CHARS,
            "category" to MAX_CATEGORY_CHARS,
            "desc" to MAX_DESCRIPTION_READ_CHARS
        )
        const val GZIP_MAGIC_2 = 0x8b

        /** How much of the guide may pass before the count is republished (128 KiB). */
        const val BYTE_REPORT_INTERVAL = 131_072L

        private val LIVE_COUNTERS = ConcurrentHashMap<String, LiveCounters>()

        internal fun resetLiveCut(sourceUrl: String) {
            LIVE_COUNTERS.remove(sourceUrl.trim())
        }

        internal fun liveCut(sourceUrl: String?): GuideImportLiveCut? {
            val key = sourceUrl?.trim()
            if (!key.isNullOrEmpty()) return LIVE_COUNTERS[key]?.cut()
            return LIVE_COUNTERS.values.maxByOrNull { it.bytesRead + it.rowsParsed }?.cut()
        }

        private fun liveCountersFor(sourceUrl: String): LiveCounters =
            LIVE_COUNTERS.computeIfAbsent(sourceUrl.trim()) { LiveCounters() }

        /**
         * How much of the schedule a default import keeps, on both sides of
         * the clock. Both are [EpgWindow]'s numbers rather than this file's:
         * what an import STORES and what the guide can SHOW are two halves of
         * one contract, and they had drifted to a factor of six (48 hours
         * stored for an 8-hour grid) across every channel of every profile's
         * own guide database — the app's largest store by an order of
         * magnitude. See [EpgWindow] for the relationship and why it holds.
         */
        const val DEFAULT_PAST_WINDOW_MS = EpgWindow.PAST_MS
        const val DEFAULT_FUTURE_WINDOW_MS = EpgWindow.FUTURE_MS

        val SOURCE_MUTEXES = ConcurrentHashMap<String, Mutex>()

        var dateParseFailureLogsRemaining = MAX_DATE_PARSE_FAILURE_LOGS
    }
}

/**
 * What one import parsed and kept.
 *
 * These are the counts `IMPORT END` prints, and until this type existed they
 * lived nowhere but logcat - which is exactly what a TV cannot show and a field
 * report cannot attach. [keptPrograms] is the one the viewer's "Imported N
 * programs" is made of; [parsedPrograms] beside it is what tells an empty guide
 * from a skipped one (parsed > 0 with kept == 0 is the match-key skip, not a
 * broken provider).
 */
data class GuideImportStats(
    val parsedChannels: Int = 0,
    val parsedPrograms: Int = 0,
    val keptPrograms: Int = 0,
    val skippedPrograms: Int = 0,
    /** I2/I6: duplicates or orphan rows removed before promotion. */
    val droppedPrograms: Int = 0,
    /**
     * True when this parse kept NO programs, so the swap was refused and the
     * live guide left in place (see the empty-feed guard in
     * [XmltvImporter.import]). Not a failure: the import completed, it just had
     * nothing better to offer.
     *
     * Unconditional since the blank-guide fix: whether or not the live guide
     * still holds programs in this window, an empty feed is never promoted - a
     * guide with no rows in the window is precisely what a promote would make
     * permanent.
     */
    val emptyFeedKeptLive: Boolean = false,

    /** I2: a one-programme or implausibly small feed was refused; live kept. */
    val shrinkGuardKeptLive: Boolean = false,

    /**
     * True when this attempt continued a stopped one instead of starting over:
     * its staged rows were kept and the document's first rows were skipped.
     *
     * Reported so the pass's verdict can say `resumed` - the field test's whole
     * question is whether the retry picked the import up or began it again.
     */
    val resumed: Boolean = false,

    /** Final decompressed bytes read from the guide stream (counts only). */
    val bytesRead: Long = 0L,

    /** B1: bounded field reads whose content exceeded its cap. */
    val truncatedFields: Int = 0,

    /** Time spent writing staged rows before promotion, in milliseconds. */
    val stagingMs: Long = 0L
) {
    /** True when either guard refused the import and kept the live guide. */
    val keptLiveByGuard: Boolean get() = emptyFeedKeptLive || shrinkGuardKeptLive
}
