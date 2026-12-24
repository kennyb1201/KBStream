package com.kennyb1201.kbstream.ui.player

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch C2.3: sweep player UI code for raw user-facing English copy.
 *
 * The sweep covers every direct literal handed to a player UI sink (toasts,
 * refusal/error cards, section headers, panel labels and direct text
 * assignments) and every text/description/hint attribute in the player
 * layouts. Diagnostics, logs, traces, paste output and internal keys are not UI
 * sinks and stay English by design. Any brand or symbol literal that must stay
 * identical in every locale can be added to [ALLOWLIST] with a reason.
 */
class PlayerUiStringSweepContractTest {

    private val resDir: File by lazy {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            for (prefix in listOf("", "app/")) {
                val candidate = File(dir, "${prefix}src/main/res")
                if (candidate.isDirectory) return@lazy candidate
            }
            dir = dir.parentFile
        }
        error("src/main/res not found above ${System.getProperty("user.dir")}")
    }

    private val playerUiDir: File by lazy {
        val dir = File(resDir, "../java/com/kennyb1201/kbstream/ui/player").canonicalFile
        assertTrue("missing player UI dir: $dir", dir.isDirectory)
        dir
    }

    /** Brand/symbol literals that are intentionally identical in every locale. */
    private val allowlist: Map<String, Set<String>> = mapOf(
        // Internal picker constants stay English for tests and non-UI callers;
        // the adapter draws localized resources instead.
        "PickerAdapter.kt" to setOf("TMDB")
    )

    private val sinkPatterns = listOf(
        Regex("\\bshowToast\\(\\s*\"((?:[^\"\\\\]|\\\\.)*)\""),
        Regex("\\bshowPillToast\\([^,\\n]+,\\s*\"((?:[^\"\\\\]|\\\\.)*)\""),
        Regex("\\bshowRefused\\(\\s*\"((?:[^\"\\\\]|\\\\.)*)\""),
        Regex("\\bshowError\\(\\s*\"((?:[^\"\\\\]|\\\\.)*)\""),
        Regex("\\bshowError\\([^,\\n]+,\\s*\"((?:[^\"\\\\]|\\\\.)*)\""),
        Regex("\\bui\\.header\\(\\s*\"((?:[^\"\\\\]|\\\\.)*)\""),
        Regex("\\bui\\.label\\(\\s*\"((?:[^\"\\\\]|\\\\.)*)\""),
        Regex("(?<![.\\w])header\\(\\s*\"((?:[^\"\\\\]|\\\\.)*)\""),
        Regex("(?<![.\\w])label\\(\\s*\"((?:[^\"\\\\]|\\\\.)*)\""),
        Regex("\\.text\\s*=\\s*\"((?:[^\"\\\\]|\\\\.)*)\"")
    )

    @Test
    fun `player UI sinks never receive raw English copy`() {
        val violations = mutableListOf<String>()
        playerUiDir.listFiles().orEmpty()
            .filter { it.name.endsWith(".kt") }
            .sortedBy { it.name }
            .forEach { file ->
                val text = file.readText()
                val allowed = allowlist[file.name].orEmpty()
                for (pattern in sinkPatterns) {
                    for (match in pattern.findAll(text)) {
                        val literal = match.groupValues[1]
                        if (literal.isBlank() || literal in allowed) continue
                        val line = text.take(match.range.first).count { it == '\n' } + 1
                        violations += "${file.name}:$line raw UI literal \"$literal\""
                    }
                }
            }
        assertTrue(
            "player UI copy must come from string resources:\n${violations.joinToString("\n")}",
            violations.isEmpty()
        )
    }

    @Test
    fun `player layouts never hardcode text, descriptions or hints`() {
        val layouts = File(resDir, "layout").listFiles().orEmpty()
            .filter {
                it.name.endsWith(".xml") &&
                    (it.name.startsWith("player_") || it.name.startsWith("activity_player") ||
                        it.name == "activity_mpv_player.xml" ||
                        it.name == "activity_external_player.xml")
            }
        assertTrue("expected player layouts", layouts.isNotEmpty())
        val hardcoded = Regex("android:(text|contentDescription|hint)=\"([^\"]*)\"")
        val violations = mutableListOf<String>()
        layouts.forEach { file ->
            hardcoded.findAll(file.readText()).forEach { match ->
                val value = match.groupValues[2]
                if (value.isNotEmpty() && !value.startsWith("@")) {
                    violations += "${file.name} ${match.groupValues[1]}=\"$value\""
                }
            }
        }
        assertTrue(
            "player layouts must reference string resources:\n${violations.joinToString("\n")}",
            violations.isEmpty()
        )
    }
}
