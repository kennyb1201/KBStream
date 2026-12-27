package com.kennyb1201.kbstream.ui.components

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch D1/D3: shared descriptor model, pure builder, id ranking, card semantics. */
class BatchDMenuModelTest {

    private val labels = PosterMenuLabelBundle(
        goToDetails = "Go to Details",
        playManually = "Play Manually",
        playFromBeginning = "Play from Beginning",
        addToLibrary = "Add to Library",
        inLibrary = "In Library",
        addToList = "Add to list…",
        like = "Like this title",
        dislike = "Dislike this title",
        rate = "Rate this title",
        remindMe = "Remind me when it airs",
        reminderOn = "Reminder on",
        hideEverywhere = "Hide everywhere",
        markWatched = "Mark as Watched",
        markUnwatched = "Mark as Unwatched",
        unavailableSuffix = "unavailable"
    )

    @Test
    fun `seeded partly fully and no-state rows use stable ids not label text`() {
        val partly = posterMenuRows(
            labels,
            PosterMenuSpec(
                hasLibrary = true,
                hasHide = true,
                hasTaste = true,
                hasReminder = true,
                hasGoToDetails = true,
                hasPlayManually = true,
                hasPlayFromBeginning = true,
                hasWatchedToggle = true,
                watched = WatchedState.PARTLY,
                librarySaved = true,
                reminderOn = true,
                tasteSignal = "like",
                rating = 8
            )
        )
        assertEquals(
            listOf(
                PosterMenuActionId.MARK_WATCHED,
                PosterMenuActionId.MARK_UNWATCHED,
                PosterMenuActionId.GO_TO_DETAILS,
                PosterMenuActionId.PLAY_MANUALLY,
                PosterMenuActionId.PLAY_FROM_BEGINNING,
                PosterMenuActionId.IN_LIBRARY,
                PosterMenuActionId.ADD_TO_LIST,
                PosterMenuActionId.LIKE,
                PosterMenuActionId.DISLIKE,
                PosterMenuActionId.RATE,
                PosterMenuActionId.REMINDER_ON,
                PosterMenuActionId.HIDE_EVERYWHERE
            ),
            partly.map { it.id }
        )
        assertEquals("In Library", partly.first { it.id == PosterMenuActionId.IN_LIBRARY }.label)
        assertEquals("Reminder on", partly.first { it.id == PosterMenuActionId.REMINDER_ON }.label)

        val fully = posterMenuRows(
            labels,
            PosterMenuSpec(hasWatchedToggle = true, watched = WatchedState.FULLY)
        )
        assertEquals(listOf(PosterMenuActionId.MARK_UNWATCHED), fully.map { it.id })

        val none = posterMenuRows(
            labels,
            PosterMenuSpec(hasWatchedToggle = true, watched = WatchedState.NONE)
        )
        assertEquals(listOf(PosterMenuActionId.MARK_WATCHED), none.map { it.id })
    }

    @Test
    fun `localized labels still sort by action id`() {
        val localized = labels.copy(
            goToDetails = "Détails",
            playManually = "Lire manuellement",
            addToLibrary = "Ajouter à la bibliothèque",
            like = "J'aime",
            hideEverywhere = "Masquer partout"
        )
        val rows = posterMenuRows(
            localized,
            PosterMenuSpec(
                hasLibrary = true,
                hasTaste = true,
                hasGoToDetails = true,
                hasPlayManually = true,
                hasPlayFromBeginning = true,
                hasHide = true
            )
        )
        assertEquals(
            listOf(
                PosterMenuActionId.GO_TO_DETAILS,
                PosterMenuActionId.PLAY_MANUALLY,
                PosterMenuActionId.PLAY_FROM_BEGINNING,
                PosterMenuActionId.ADD_TO_LIBRARY,
                PosterMenuActionId.ADD_TO_LIST,
                PosterMenuActionId.LIKE,
                PosterMenuActionId.DISLIKE,
                PosterMenuActionId.RATE,
                PosterMenuActionId.HIDE_EVERYWHERE
            ),
            rows.map { it.id }
        )
    }

    @Test
    fun `builder descriptors invoke the same handlers as the menu`() {
        val calls = mutableListOf<String>()
        val rows = posterMenuRows(
            labels,
            PosterMenuSpec(
                hasLibrary = true,
                hasHide = true,
                hasWatchedToggle = true,
                watched = WatchedState.NONE,
                hasGoToDetails = true,
                hasPlayManually = true,
                hasPlayFromBeginning = true,
                callerRows = listOf(
                    PosterMenuCallerRow(
                        handlerKey = "remove_cw",
                        label = "Remove from Continue Watching",
                        destructive = true
                    )
                )
            )
        )
        val handlers = PosterMenuHandlers(
            derived = mapOf(
                PosterMenuActionId.ADD_TO_LIBRARY to { calls += "library"; true },
                PosterMenuActionId.ADD_TO_LIST to { calls += "list"; true },
                PosterMenuActionId.GO_TO_DETAILS to { calls += "details"; true },
                PosterMenuActionId.PLAY_MANUALLY to { calls += "manual"; true },
                PosterMenuActionId.PLAY_FROM_BEGINNING to { calls += "beginning"; true },
                PosterMenuActionId.HIDE_EVERYWHERE to { calls += "hide"; true },
                PosterMenuActionId.MARK_WATCHED to { calls += "watched"; true }
            ),
            callers = mapOf("remove_cw" to { calls += "remove_cw"; true })
        )
        val custom = rows.toKBCustomActions(handlers)
        assertEquals(rows.map { it.label }, custom.map { it.label })
        custom.forEach { action -> action.onAction() }
        assertEquals(
            listOf("watched", "details", "manual", "beginning", "library", "list", "hide", "remove_cw")
                .sorted(),
            calls.sorted()
        )
        val disabled = rows.map { it.copy(enabled = false) }.toKBCustomActions(handlers)
        val callsBeforeDisabled = calls.toList()
        disabled.first().onAction()
        assertEquals(callsBeforeDisabled, calls)
        assertTrue(disabled.first().enabled.not())
    }

    @Test
    fun `no surface only duplicates the default click and menus consume the builder`() {
        val root = findMainRoot()
        val thin = root.walkTopDown().filter { it.isFile && it.extension == "kt" }.filter { file ->
            val text = file.readText()
            Regex("KBCustomAction\\(\\s*label = (?:stringResource\\(R\\.string\\.action_go_to_details\\)|context\\.getString\\(R\\.string\\.action_go_to_details\\))").containsMatchIn(text) &&
                !text.contains("picker_play") &&
                !text.contains("posterMenuRows(") &&
                !text.contains("posterCardMenuActions(") &&
                !text.contains("rememberPosterCardMenuActions(") &&
                file.name != "PosterMenuModel.kt"
        }.map { it.name }.toList()
        assertEquals("Go-to-Details-only custom actions remain: $thin", emptyList<String>(), thin)
        val tv = File(root, "ui/components/PosterContextMenu.kt").readText()
        val touch = File(root, "ui/components/touch/TouchContextMenu.kt").readText()
        assertTrue(tv.contains("posterMenuRows(") && tv.contains("builtIds"))
        assertTrue(touch.contains("posterMenuRows(") && touch.contains("builtIds"))
    }

    private fun findMainRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            for (prefix in listOf("", "app/")) {
                val candidate = File(dir, "${prefix}src/main/java/com/kennyb1201/kbstream")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError("main root not found")
    }
}
