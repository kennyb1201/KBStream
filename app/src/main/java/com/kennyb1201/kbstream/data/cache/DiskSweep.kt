package com.kennyb1201.kbstream.data.cache

import android.content.Context
import android.util.Log
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The small, unbounded cache directories — the ones that grow by file COUNT
 * rather than by bytes, which is why the size budget in
 * [TmdbJsonCacheMaintenance] does not cover them.
 *
 * Both of these leaked for the same reason: a cache file named after the
 * CLOCK. `addon_sub_${System.nanoTime()}.srt` can never collide with an
 * earlier download of the same subtitle, and neither can a document pick named
 * `sidecar-${System.nanoTime()}-<name>`, so the same track was re-copied to a
 * new path every time it was used and nothing ever overwrote anything. Files
 * that can never collide can never be reused either, so the naming cost the
 * work twice over — a fresh download and a fresh file each time.
 *
 * [cacheKeyFor] is the fix: a name derived from the SOURCE, so a re-use hits
 * the same path. [sweepSubtitleCache] and [sweepPendingAvatars] are the
 * janitor for what the old naming left behind and for the ordinary case where
 * a file is simply never needed again.
 */
internal object DiskSweep {

    private const val TAG = "DISK_SWEEP"

    /** Shared by the online-download and sidecar subtitle paths. */
    const val SUBTITLE_DIR = "kbstream_subs"

    /**
     * Add-on catalog snapshots
     * ([com.kennyb1201.kbstream.data.addon.AddonCatalogSnapshotStore]). One file
     * per catalog page, so the directory grows by COUNT on a large install —
     * hence the caps below rather than a byte budget.
     */
    const val ADDON_CATALOG_DIR = "addon_catalog_snapshots"

    /**
     * How long a catalog snapshot may be painted before the network has to
     * answer. Longer than the in-memory catalog TTL by design: a snapshot
     * exists for the cold start it is read on, and a day covers "the app was
     * last used yesterday" without showing last week's rails.
     */
    const val ADDON_CATALOG_MAX_AGE_MS = 24L * 60L * 60L * 1000L

    /** Count cap: the age cap alone leaves a first day of browsing unbounded. */
    private const val ADDON_CATALOG_MAX_FILES = 800

    /**
     * Extensions a subtitle file may carry. Anything else — a query string
     * that ends in a number, an addon that serves `.php` — is stored as `.srt`,
     * which is what the players already assume.
     */
    val SUBTITLE_EXTENSIONS = setOf("srt", "vtt", "ssa", "ass")

    /**
     * Subtitles are re-fetchable in a second and are only needed while an
     * episode is playing, so a week is generous; the count cap is what matters,
     * because a binge of 6 episodes with 8 candidate tracks is 50 files.
     *
     * Batch E: entries also have a stated byte budget (oldest evicted first),
     * and the age is the revalidation TTL - a fresh entry serves offline, a
     * stale one revalidates before it is handed to a player again. Reading an
     * entry never touches its timestamp, so it is not immortal by touch.
     */
    internal const val SUBTITLE_MAX_AGE_MS = 7L * 24L * 60L * 60L * 1000L
    internal const val SUBTITLE_CACHE_TTL_MS = SUBTITLE_MAX_AGE_MS
    internal const val SUBTITLE_MAX_BYTES = 32L * 1024L * 1024L
    internal const val SUBTITLE_CACHE_MAX_BYTES = SUBTITLE_MAX_BYTES
    private const val SUBTITLE_MAX_FILES = 200

    /**
     * A picked avatar that was never saved. The save path deletes its pending
     * file, so anything still here after a day was abandoned — the user
     * backed out of the profile editor.
     */
    private const val PENDING_AVATAR_MAX_AGE_MS = 24L * 60L * 60L * 1000L

    /** Naming used before the hash: left in the cache root by older builds. */
    private const val LEGACY_ADDON_SUB_PREFIX = "addon_sub_"

    /**
     * A stable, collision-free file name for one subtitle SOURCE.
     *
     * SHA-1 rather than the source string's `hashCode()`: a 32-bit hash
     * collision here would hand the player a DIFFERENT track's subtitles —
     * wrong text under the right show is far worse than a cache that misses.
     * Truncated to 16 hex characters because this is a cache key, not a
     * security boundary.
     */
    fun cacheKeyFor(source: String): String = runCatching {
        MessageDigest.getInstance("SHA-1")
            .digest(source.toByteArray())
            .joinToString("") { byte -> "%02x".format(byte) }
            .take(16)
    }.getOrElse { source.hashCode().toString() }

    /** The shared subtitle directory, created if needed. */
    fun subtitleDir(context: Context): File =
        File(context.cacheDir, SUBTITLE_DIR).apply { mkdirs() }

    /** Where a subtitle for [sourceKey] is written. */
    fun targetSubtitleFile(context: Context, sourceKey: String, extension: String): File =
        File(subtitleDir(context), "sub_${cacheKeyFor(sourceKey)}.$extension")

    /**
     * The cache file for [sourceKey], or null when it is not downloaded yet.
     *
     * Reuse is deliberate: the same source always yields the same file, so a
     * subtitle that is still in the cache costs nothing to re-open.
     *
     * A hit is TOUCHED, because age here has to mean "not used since" rather
     * than "written since": a sidecar the user re-opens every week is still in
     * use, and leaving its timestamp alone would let the sweep delete it out
     * from under a playing episode. (The count cap orders by the same stamp,
     * so a file just used is also the last one that cap would reach.)
     */
    fun existingSubtitleFile(context: Context, sourceKey: String, extension: String): File? =
        targetSubtitleFile(context, sourceKey, extension)
            .takeIf { it.isFile && it.length() > 0L }

    /** Validator / TTL metadata written next to one cached subtitle URL. */
    data class SubtitleCacheMeta(
        val fetchedAtMs: Long,
        val etag: String?,
        val lastModified: String?
    )

    fun subtitleCacheMetaFile(context: Context, sourceKey: String, extension: String): File =
        File(subtitleDir(context), "sub_${cacheKeyFor(sourceKey)}.$extension.meta")

    /** Reads the cached URL's revalidation metadata, or null when none exists. */
    fun readSubtitleCacheMeta(
        context: Context,
        sourceKey: String,
        extension: String
    ): SubtitleCacheMeta? {
        val file = subtitleCacheMetaFile(context, sourceKey, extension)
        if (!file.isFile) return null
        return runCatching {
            val lines = file.readLines(Charsets.UTF_8)
            val fetchedAt = lines.getOrNull(0)?.toLongOrNull() ?: return@runCatching null
            SubtitleCacheMeta(
                fetchedAtMs = fetchedAt,
                etag = lines.getOrNull(1)?.takeIf { it.isNotBlank() },
                lastModified = lines.getOrNull(2)?.takeIf { it.isNotBlank() }
            )
        }.getOrNull()
    }

    /** Writes (atomically) the validator/TTL metadata for a cache entry. */
    fun writeSubtitleCacheMeta(
        context: Context,
        sourceKey: String,
        extension: String,
        meta: SubtitleCacheMeta
    ): Boolean {
        val target = subtitleCacheMetaFile(context, sourceKey, extension)
        val text = buildString {
            append(meta.fetchedAtMs).append('\n')
            append(meta.etag.orEmpty().replace("\n", " ")).append('\n')
            append(meta.lastModified.orEmpty().replace("\n", " "))
        }
        return writeFileAtomically(target, text.toByteArray(Charsets.UTF_8)) != null
    }

    /**
     * True when the cached entry exists and is still inside its TTL. A
     * pre-Batch-E file without metadata uses its own modification time as the
     * fetch time; reads never refresh either clock.
     */
    fun isSubtitleCacheFresh(
        context: Context,
        sourceKey: String,
        extension: String,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        val file = existingSubtitleFile(context, sourceKey, extension) ?: return false
        val fileTime = file.lastModified()
        val metaTime = readSubtitleCacheMeta(context, sourceKey, extension)?.fetchedAtMs
        // Both clocks must be inside the TTL: touching a file alone (or a
        // stale metadata sidecar alone) cannot keep an old entry alive.
        val fetchedAt = if (metaTime != null) minOf(metaTime, fileTime) else fileTime
        return nowMs - fetchedAt <= SUBTITLE_CACHE_TTL_MS
    }

    /** Removes one cached URL and its metadata so the next pick refetches it. */
    fun invalidateSubtitleCache(context: Context, sourceKey: String, extension: String) {
        runCatching { targetSubtitleFile(context, sourceKey, extension).delete() }
        runCatching { subtitleCacheMetaFile(context, sourceKey, extension).delete() }
    }

    /**
     * Writes [bytes] through a temp file and renames it into place, so a
     * killed or over-cap download never leaves a servable partial file.
     */
    fun writeFileAtomically(target: File, bytes: ByteArray): File? {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, "${target.name}.tmp")
        return try {
            java.io.FileOutputStream(tmp).use { output ->
                output.write(bytes)
                output.flush()
                runCatching { output.fd.sync() }
            }
            if (!tmp.renameTo(target)) {
                target.delete()
                if (!tmp.renameTo(target)) {
                    tmp.delete()
                    return null
                }
            }
            target
        } catch (e: Exception) {
            runCatching { tmp.delete() }
            null
        }
    }

    /**
     * Atomically stores one URL subtitle and enforces the cache budget.
     * Returns the final file, or null when it could not be written.
     */
    fun writeSubtitleBytesAtomically(
        context: Context,
        sourceKey: String,
        extension: String,
        bytes: ByteArray
    ): File? {
        val target = targetSubtitleFile(context, sourceKey, extension)
        val written = writeFileAtomically(target, bytes) ?: return null
        enforceSubtitleByteBudget(context)
        return written
    }

    /**
     * Evicts the oldest subtitle cache entries until the stated byte budget
     * ([SUBTITLE_MAX_BYTES]) is met. Returns how many files were removed.
     */
    fun enforceSubtitleByteBudget(context: Context): Int {
        val dir = File(context.cacheDir, SUBTITLE_DIR)
        if (!dir.isDirectory) return 0
        val files = dir.listFiles()?.filter { it.isFile && isCacheContentFile(it) }.orEmpty()
        if (files.isEmpty()) return 0
        var total = files.sumOf { it.length() }
        if (total <= SUBTITLE_MAX_BYTES) return 0
        var removed = 0
        val oldestFirst = files.sortedBy { it.lastModified() }
        for (file in oldestFirst) {
            if (total <= SUBTITLE_MAX_BYTES) break
            val size = file.length()
            if (file.delete()) {
                removed++
                total -= size
                deleteMetaFor(file)
            }
        }
        if (removed > 0) Log.i(TAG, "subtitle cache budget: removed $removed file(s)")
        return removed
    }

    /**
     * Prunes the subtitle cache to [SUBTITLE_MAX_FILES] files,
     * [SUBTITLE_CACHE_TTL_MS] and [SUBTITLE_MAX_BYTES], and deletes the pre-hash
     * `addon_sub_*` files an older build left in the cache root. Returns how
     * many files went.
     */
    suspend fun sweepSubtitleCache(context: Context): Int = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, SUBTITLE_DIR)
        var removed = sweepSubtitleDirectory(dir)
        removed += enforceSubtitleByteBudget(context)

        // One-off cleanup: those files are never written again (the addon
        // subtitle path now shares [SUBTITLE_DIR]), so every one of them is
        // unreachable rather than merely old — hence no age filter.
        val legacy = context.cacheDir.listFiles()
            ?.filter { it.isFile && it.name.startsWith(LEGACY_ADDON_SUB_PREFIX) }
            .orEmpty()
        legacy.forEach { file -> if (file.delete()) removed++ }

        if (removed > 0) Log.i(TAG, "subtitle cache: removed $removed file(s)")
        removed
    }

    private fun sweepSubtitleDirectory(dir: File): Int {
        if (!dir.isDirectory) return 0
        val files = dir.listFiles()?.filter { it.isFile }.orEmpty()
        if (files.isEmpty()) return 0
        val cutoff = System.currentTimeMillis() - SUBTITLE_CACHE_TTL_MS
        var removed = 0
        val content = ArrayList<File>()
        for (file in files) {
            when {
                file.name.endsWith(".tmp") -> {
                    // A killed download's temp file is never a cache entry; it
                    // is only left behind once it is old enough not to be live.
                    if (file.lastModified() < cutoff && file.delete()) removed++
                }
                file.name.endsWith(".meta") -> Unit
                isCacheContentFile(file) -> {
                    if (file.lastModified() < cutoff) {
                        if (file.delete()) {
                            removed++
                            deleteMetaFor(file)
                        }
                    } else {
                        content += file
                    }
                }
            }
        }
        if (content.size > SUBTITLE_MAX_FILES) {
            content.sortBy { it.lastModified() }
            content.take(content.size - SUBTITLE_MAX_FILES).forEach { file ->
                if (file.delete()) {
                    removed++
                    deleteMetaFor(file)
                }
            }
        }
        return removed
    }

    private fun isCacheContentFile(file: File): Boolean =
        file.isFile && !file.name.endsWith(".meta") && !file.name.endsWith(".tmp")

    private fun deleteMetaFor(file: File) {
        runCatching { File(file.parentFile, "${file.name}.meta").delete() }
    }

    /** Deletes abandoned pending avatars. Returns how many files went. */
    suspend fun sweepPendingAvatars(context: Context): Int = withContext(Dispatchers.IO) {
        val removed = sweepDirectory(
            dir = File(context.cacheDir, "avatars_pending"),
            maxAgeMs = PENDING_AVATAR_MAX_AGE_MS,
            maxFiles = Int.MAX_VALUE
        )
        if (removed > 0) Log.i(TAG, "pending avatars: removed $removed file(s)")
        removed
    }

    /**
     * Bounds the add-on catalog snapshots. Written one file per catalog page,
     * so both caps matter: age drops a launch that never came back, count caps
     * a fresh one that browsed a lot. Returns how many files went.
     */
    suspend fun sweepAddonCatalogSnapshots(context: Context): Int = withContext(Dispatchers.IO) {
        val removed = sweepDirectory(
            dir = File(context.cacheDir, ADDON_CATALOG_DIR),
            maxAgeMs = ADDON_CATALOG_MAX_AGE_MS,
            maxFiles = ADDON_CATALOG_MAX_FILES
        )
        if (removed > 0) Log.i(TAG, "addon catalog snapshots: removed $removed file(s)")
        removed
    }

    /**
     * Deletes every file in [dir] older than [maxAgeMs], then the oldest files
     * beyond [maxFiles].
     *
     * Age first, count second: an install that picked up 300 subtitles in one
     * evening has none of them "old", and the count cap is what keeps that
     * evening bounded. Both are needed — a cap alone would throw away a
     * subtitle from ten minutes ago to keep one from last month.
     *
     * Nothing here is recursive. These directories are flat by construction,
     * and a recursive delete is not something to hand a cache janitor.
     */
    private fun sweepDirectory(dir: File, maxAgeMs: Long, maxFiles: Int): Int {
        if (!dir.isDirectory) return 0
        val files = dir.listFiles()?.filter { it.isFile }.orEmpty()
        if (files.isEmpty()) return 0

        val cutoff = System.currentTimeMillis() - maxAgeMs
        var removed = 0
        val survivors = ArrayList<File>(files.size)
        for (file in files) {
            if (file.lastModified() < cutoff) {
                if (file.delete()) removed++
            } else {
                survivors += file
            }
        }

        if (survivors.size > maxFiles) {
            survivors.sortBy { it.lastModified() }
            survivors.take(survivors.size - maxFiles).forEach { file ->
                if (file.delete()) removed++
            }
        }
        return removed
    }
}
