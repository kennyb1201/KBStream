package com.kennyb1201.kbstream.ui.player

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * One episode label for the whole player (spec 2026-11-30, audit P2).
 *
 * The same episode used to be spelled four ways: MPV's chrome, its splash and
 * its lock-screen session printed `S2 E7` (unpadded, U+2009); Exo's chrome and
 * splash printed `S02 · E07`; and Exo's MediaSession title and the episode
 * picker's rows printed a bare `S2E7`. So the label flipped when the viewer
 * switched engines mid-episode, and the picker agreed with neither chrome.
 *
 * `PlayerEpisodePicker.episodeLabel` is now the only formatter - padded to two
 * digits, ` · ` between - and every display site calls it. This test is the one
 * the bug would have failed: it holds the four formatter cases, pins each site
 * to that call, and refuses an unpadded construction anywhere in `ui/player/`.
 *
 * Source-reading where the sites are, like the rest of this module's contracts:
 * the labels are drawn inside two Android-bound activities and a third
 * handoff activity that a JVM test cannot instantiate. The formatter itself is
 * a pure function and is asserted directly.
 */
class EpisodeLabelContractTest {

    private val mpv by lazy { source(MPV) }
    private val exo by lazy { source(EXO) }
    private val external by lazy { source(EXTERNAL) }
    private val picker by lazy { source(PICKER) }

    // ── The formatter ──────────────────────────────────────────────────────

    @Test
    fun `the formatter pads both numbers around a middle dot`() {
        assertEquals("S01 · E01", PlayerEpisodePicker.episodeLabel(1, 1))
        assertEquals("S02 · E07", PlayerEpisodePicker.episodeLabel(2, 7))
        // Two digits keep a double-digit season the same width as a single one.
        assertEquals("S10 · E12", PlayerEpisodePicker.episodeLabel(10, 12))
        // padStart stops at two: a long-running show is not truncated.
        assertEquals("S100 · E03", PlayerEpisodePicker.episodeLabel(100, 3))
    }

    // ── The parity: every display site asks the one formatter ──────────────

    @Test
    fun `both chromes, both splashes and both sessions call the one formatter`() {
        listOf(
            "MPV chrome" to mpv.substringAfter("override fun chromeTitleInfo()")
                .substringBefore("episodeTitle ="),
            "MPV lock-screen session" to mpv.substringAfter("private fun setupMediaSession()")
                .substringBefore("pendingIntent"),
            "MPV splash title" to mpv.substringAfter("private fun itemTitle(): String").take(700),
            "Exo chrome" to exo.substringAfter("override fun chromeTitleInfo()")
                .substringBefore("episodeTitle ="),
            "Exo splash" to exo.substringAfter("episodeLabel.text =").take(140),
            "Exo MediaSession title" to exo
                .substringAfter("val mdBuilder = MediaMetadata.Builder()")
                .substringBefore("builder.setMediaMetadata"),
            "external handoff chrome" to external
                .substringAfter("private fun itemTitle(): String").take(700)
        ).forEach { (site, text) ->
            assertTrue(
                "$site must print PlayerEpisodePicker.episodeLabel, not a format " +
                    "of its own - an engine switch cannot change the label: $text",
                text.contains("PlayerEpisodePicker.episodeLabel(")
            )
        }
        assertTrue(
            "the lock-screen/session lines keep their own surroundings: Exo's " +
                "episode title still follows its U+2022 bullet",
            exo.substringAfter("val mdBuilder = MediaMetadata.Builder()")
                .substringBefore("builder.setMediaMetadata")
                .contains("append(\" \\u2022 \").append(episodeTitle)")
        )
    }

    @Test
    fun `the Up Next card and the handoff title print the same label`() {
        listOf("MPV" to (mpv to true), "Exo" to (exo to false), "external" to (external to true))
            .forEach { (engine, pair) ->
                val (source, optional) = pair
                val field = if (optional) "nextUpEpisodeTitle?.text" else "nextUpEpisodeTitle.text"
                assertTrue(
                    "$engine's Up Next card falls back to the shared label, not its " +
                        "own S2E7",
                    source.contains(
                        "$field = PlayerEpisodePicker.episodeLabel(targetSeason, targetEpisode)"
                    ) && source.contains(
                        "nextEp.name ?: PlayerEpisodePicker.episodeLabel(targetSeason, targetEpisode)"
                    )
                )
                assertTrue(
                    "$engine's handoff title - what the next episode's own session " +
                        "opens with - is the shared label too",
                    source.contains("PlayerEpisodePicker.episodeLabel(targetSeason, targetEpisode)")
                )
            }
        assertTrue(
            "MPV hands the label over as the pending title",
            mpv.contains("title = PlayerEpisodePicker.episodeLabel(targetSeason, targetEpisode)")
        )
        listOf("Exo" to exo, "external" to external).forEach { (engine, source) ->
            assertTrue(
                "$engine appends the episode name AFTER the shared segment",
                source.contains("append(PlayerEpisodePicker.episodeLabel(targetSeason, targetEpisode))")
            )
        }
    }

    // ── The picker rows ───────────────────────────────────────────────────

    @Test
    fun `the picker rows print the one formatter`() {
        assertTrue(
            "the formatter lives with the picker's other label helpers, padded " +
                "two-digit on both numbers",
            picker.contains("fun episodeLabel(season: Int, episode: Int): String =") &&
                picker.contains("season.toString().padStart(2, '0')") &&
                picker.contains("episode.toString().padStart(2, '0')") &&
                picker.contains("} · E")
        )
        assertTrue(
            "and every row builds its title from it, so both engines' rows read " +
                "S02 · E07 · <name>",
            picker.contains(
                "append(episodeLabel(episode.shownSeason(season), episode.shownEpisode(season)))"
            ) &&
                picker.contains("append(\" · \")")
        )
    }

    // ── Regression: nothing in the player builds its own label ────────────

    @Test
    fun `no unpadded episode label is assembled anywhere in the player`() {
        val offenders = playerSources().flatMap { (name, text) ->
            text.lineSequence().withIndex()
                .filterNot { (_, line) -> line.trimStart().startsWith("*") }
                .filterNot { (_, line) -> line.trimStart().startsWith("//") }
                .filter { (_, line) ->
                    line.contains("\"S\$") ||
                        line.contains("append(\"S\")") ||
                        line.contains("\\u2009")
                }
                // The one formatter owns the padded construction.
                .filterNot { (_, line) -> line.contains("padStart(2") }
                // Machine-readable identity, not a display label: the automatic
                // subtitle fetch records which episode it was fetched for.
                .filterNot { (_, line) -> line.contains("fetchedFor = ") }
                .map { (index, line) -> "$name:${index + 1}: ${line.trim()}" }
                .toList()
        }
        assertTrue(
            "an unpadded S2E7-style label survived in the player - that is the " +
                "format the audit found on MPV's chrome and in the picker, and it " +
                "is what makes the label flip on the engine switch: $offenders",
            offenders.isEmpty()
        )
    }

    // ── Source plumbing ───────────────────────────────────────────────────

    private fun playerSources(): Map<String, String> {
        val dir = File(findSourceRoot(), PLAYER_DIR)
        assertTrue("player sources missing: $dir", dir.isDirectory)
        val files = dir.listFiles { file -> file.isFile && file.name.endsWith(".kt") }
            ?: error("player sources unreadable: $dir")
        return files.sortedBy { it.name }.associate { it.name to it.readText() }
    }

    private fun source(relative: String): String {
        val file = File(findSourceRoot(), relative)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun findSourceRoot(): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        error("src/main/java not found above ${System.getProperty("user.dir")}")
    }

    private companion object {
        const val PLAYER_DIR = "com/kennyb1201/kbstream/ui/player"
        const val MPV = "$PLAYER_DIR/MpvPlayerActivity.kt"
        const val EXO = "$PLAYER_DIR/NativePlayerActivity.kt"
        const val EXTERNAL = "$PLAYER_DIR/ExternalPlayerActivity.kt"
        const val PICKER = "$PLAYER_DIR/PlayerEpisodePicker.kt"
    }
}
