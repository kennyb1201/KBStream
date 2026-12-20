package com.kennyb1201.kbstream.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * App-wide shape-family guard (shape pass, Batch B).
 *
 * A surface must use one shape family end to end: the wrapper card's shape and
 * any full-width plate it paints inside must agree, wrap-content pill content
 * needs a pill wrapper (or the row-variant chip from Batch C), and a single
 * modifier chain may not paint its background and border with two different
 * shapes. Aliases count as the same family: KBShapeCard, CardShape and the
 * KBCard default are one shape.
 *
 * The scan covers every KBCard call under ui/ (TV and phone). Inset badges,
 * bars and dots without fillMaxWidth are the badge family and pass. Variable
 * shapes (posterEdgeShape(), tileShape, rowShape, dialogShape, shape) pass only
 * when the same variable paints inside or the card is named in the variable
 * allowlist with a reason.
 */
class ShapeFamilyContractTest {

    private val sourceRoot: File by lazy { findSourceRoot() }
    private val uiDir: File by lazy { File(sourceRoot, "com/kennyb1201/kbstream/ui") }

    private data class PaintCall(
        val kind: String,
        val shape: String,
        val chainStart: Int,
        val chainHasFillMaxWidth: Boolean,
        val line: Int
    )

    private data class CardCall(
        val file: String,
        val line: Int,
        val wrapperShape: String,
        val header: String,
        val content: String,
        val paints: List<PaintCall>
    )

    private data class PendingSite(
        val file: String,
        val label: String,
        val marker: String,
        val batch: String,
        val reason: String
    )

    /**
     * Full-width row plates that still paint another shape token.
     *
     * Batch A moved Settings rows to KBShapeRow. Batch C moves the six dialog
     * rows (a PillChip inside a full-width card) to the row-variant chip; that
     * list is separate below. Batch D moves the SportsHub and TorBox review rows
     * and the Guide channel row; until it lands, each site is named here with
     * the reason it is pending so a new mismatch cannot hide among them.
     */
    private val pendingFullWidthRows = listOf(
        PendingSite(
            "iptv/GuideScreen.kt",
            "Guide channel row",
            ".clip(rowShape)",
            "D",
            "channel row still clips to local rowShape (KBShapeCard); Batch D moves the row to KBShapeRow"
        ),
        PendingSite(
            "mobile/SportsHubScreenMobile.kt",
            "SportsHub phone: followed team row",
            "onToggle(team, !followed)",
            "D",
            "full-width plate is KBShapePill; Batch D moves it to KBShapeRow"
        ),
        PendingSite(
            "mobile/SportsHubScreenMobile.kt",
            "SportsHub phone: team schedule row",
            "matchupLine(game)",
            "D",
            "full-width plate is KBShapePill; Batch D moves it to KBShapeRow"
        ),
        PendingSite(
            "mobile/SportsHubScreenMobile.kt",
            "SportsHub phone: game reminders row",
            "onToggleReminders(!reminders)",
            "D",
            "full-width plate is KBShapePill; Batch D moves it to KBShapeRow"
        ),
        PendingSite(
            "mobile/SportsHubScreenMobile.kt",
            "SportsHub phone: league toggle row",
            "league.label",
            "D",
            "full-width plate is KBShapePill; Batch D moves it to KBShapeRow"
        ),
        PendingSite(
            "mobile/SportsHubScreenMobile.kt",
            "SportsHub phone: clear memory row",
            "sports_forget_learned_channel_picks",
            "D",
            "full-width plate is KBShapePill; Batch D moves it to KBShapeRow"
        ),
        PendingSite(
            "sports/SportsHubScreen.kt",
            "SportsHub TV: followed team row",
            "onToggle(!followed)",
            "D",
            "full-width plate is KBShapeChip; Batch D moves it to KBShapeRow"
        ),
        PendingSite(
            "sports/SportsHubScreen.kt",
            "SportsHub TV: league toggle row",
            "league.label",
            "D",
            "full-width plate is KBShapeChip; Batch D moves it to KBShapeRow"
        ),
        PendingSite(
            "sports/SportsHubScreen.kt",
            "SportsHub TV: reminders row",
            "sports_notify_me_when_followed_teams_play",
            "D",
            "full-width plate is KBShapeChip; Batch D moves it to KBShapeRow"
        ),
        PendingSite(
            "sports/SportsHubScreen.kt",
            "SportsHub TV: per-game reminder row",
            "sports_remind_me_when_this_game_starts",
            "D",
            "full-width plate is KBShapeChip; Batch D moves it to KBShapeRow"
        ),
        PendingSite(
            "sports/SportsHubScreen.kt",
            "SportsHub TV: clear memory row",
            "sports_forget_learned_channel_picks",
            "D",
            "full-width plate is KBShapeChip; Batch D moves it to KBShapeRow"
        ),
        PendingSite(
            "settings/TorBoxReviewDialog.kt",
            "TorBox review dialog row (TV)",
            "selected + row.key",
            "D",
            "full-width plate is KBShapeSmall; Batch D moves the row plate to KBShapeRow and keeps the checkbox square Small"
        ),
        PendingSite(
            "mobile/TorBoxReviewDialogMobile.kt",
            "TorBox review dialog row (phone)",
            "selected + row.key",
            "D",
            "full-width plate is KBShapeSmall; Batch D moves the row plate to KBShapeRow and keeps the checkbox square Small"
        )
    )

    /**
     * Variable-shape wrappers that have no matching variable paint inside.
     *
     * Poster tiles pass the viewer's Poster Edge choice to KBCard and the
     * wrapper clips the artwork; there is no inner row plate to compare. The one
     * KBHomeSlots tile is the same poster-edge tile. Every other variable wrapper
     * must paint the same variable inside (see KBHomeSlots' first tile).
     */
    private val variableShapeAllowlist = listOf(
        PendingSite(
            "components/PosterCard.kt",
            "PosterCard poster edge",
            "shape = posterEdgeShape()",
            "fenced",
            "poster tile passes the viewer's Poster Edge shape to KBCard; artwork clipping is the wrapper's shape"
        ),
        PendingSite(
            "components/LandscapeCard.kt",
            "LandscapeCard poster edge",
            "shape = posterEdgeShape()",
            "fenced",
            "poster tile passes the viewer's Poster Edge shape to KBCard; artwork clipping is the wrapper's shape"
        ),
        PendingSite(
            "components/touch/TouchPosterCard.kt",
            "TouchPosterCard poster edge",
            "shape = posterEdgeShape()",
            "fenced",
            "poster tile passes the viewer's Poster Edge shape to KBCard; artwork clipping is the wrapper's shape"
        ),
        PendingSite(
            "components/touch/TouchLandscapeCard.kt",
            "TouchLandscapeCard poster edge",
            "shape = posterEdgeShape()",
            "fenced",
            "poster tile passes the viewer's Poster Edge shape to KBCard; artwork clipping is the wrapper's shape"
        ),
        PendingSite(
            "mobile/HomeScreenMobile.kt",
            "Phone home shortcut tile poster edge",
            "shape = posterEdgeShape()",
            "fenced",
            "poster tile passes the viewer's Poster Edge shape to KBCard; artwork clipping is the wrapper's shape"
        ),
        PendingSite(
            "kb/KBHomeSlots.kt",
            "KBHomeSlots collection tile poster edge",
            "modifier = modifier.then(focusModifier)",
            "fenced",
            "home tile passes the viewer's Poster Edge shape to KBCard; artwork clipping is the wrapper's shape"
        )
    )

    private val knownShapeTokens = setOf(
        "KBShapeRow",
        "KBShapeCard",
        "KBShapePill",
        "KBShapePanel",
        "KBShapeDialog",
        "KBShapeChip",
        "KBShapeSmall",
        "KBShapeSoftPill",
        "CircleShape"
    )

    private val variableShapes = listOf(
        "posterEdgeShape()",
        "tileShape",
        "rowShape",
        "dialogShape",
        "shape"
    )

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
        throw AssertionError(
            "main source root not found walking up from " + System.getProperty("user.dir")
        )
    }

    private fun uiFiles(): List<File> =
        uiDir.walkTopDown()
            .filter { it.isFile && it.name.endsWith(".kt") }
            .sortedBy { it.path }
            .toList()

    private fun allCards(): List<CardCall> =
        uiFiles().flatMap { file -> cardsIn(file) }

    private fun cardsIn(file: File): List<CardCall> {
        val original = file.readText()
        val code = maskCommentsAndStrings(original)
        val relative = file.relativeTo(uiDir).invariantSeparatorsPath
        val cards = mutableListOf<CardCall>()
        Regex("(?<![A-Za-z0-9_])KBCard\\s*\\(").findAll(code).forEach { match ->
            val open = match.range.last
            val close = matching(code, open, '(', ')')
            if (close < 0) return@forEach
            val header = code.substring(open, close + 1)
            var next = close + 1
            while (next < code.length && code[next].isWhitespace()) next++
            val contentStart: Int
            val contentEnd: Int
            if (next < code.length && code[next] == '{') {
                val end = matching(code, next, '{', '}')
                if (end < 0) return@forEach
                contentStart = next + 1
                contentEnd = end
            } else {
                contentStart = next
                contentEnd = next
            }
            val content = code.substring(contentStart, contentEnd)
            val line = code.substring(0, match.range.first).count { it == '\n' } + 1
            cards += CardCall(
                file = relative,
                line = line,
                wrapperShape = wrapperShape(header),
                header = header,
                content = content,
                paints = paintsIn(code, contentStart, contentEnd)
            )
        }
        return cards
    }

    private fun wrapperShape(header: String): String {
        val args = splitArgs(header.substring(header.indexOf('(') + 1, header.lastIndexOf(')')))
        val shapeArg = args.firstOrNull {
            Regex("^shape\\s*=\\s*[\\s\\S]+$").containsMatchIn(it.trim())
        }
        if (shapeArg == null) return "KBShapeCard"
        val value = Regex("^shape\\s*=\\s*([\\s\\S]+)$").find(shapeArg.trim())?.groupValues?.get(1)
            ?: return "KBShapeCard"
        return normalizeShape(value)
    }

    private fun paintsIn(code: String, contentStart: Int, contentEnd: Int): List<PaintCall> {
        if (contentEnd <= contentStart) return emptyList()
        val content = code.substring(contentStart, contentEnd)
        val paints = mutableListOf<PaintCall>()
        val regex = Regex("\\.(background|border|clip)\\s*\\(")
        var searchFrom = 0
        while (searchFrom < content.length) {
            val match = regex.find(content, searchFrom) ?: break
            val kind = match.groupValues[1]
            val open = contentStart + match.range.last
            val close = matching(code, open, '(', ')')
            if (close < 0) {
                searchFrom = match.range.last + 1
                continue
            }
            val args = splitArgs(code.substring(open + 1, close))
            val shape = shapeOfPaint(args, kind)
            if (shape != null) {
                val dot = contentStart + match.range.first
                val chainStart = chainStart(code, dot)
                val chainText = code.substring(chainStart, dot)
                paints += PaintCall(
                    kind = kind,
                    shape = shape,
                    chainStart = chainStart,
                    chainHasFillMaxWidth = Regex("\\.fillMaxWidth\\s*\\(").containsMatchIn(chainText),
                    line = code.substring(0, dot).count { it == '\n' } + 1
                )
            }
            searchFrom = match.range.last + 1
        }
        return paints
    }

    private fun shapeOfPaint(args: List<String>, kind: String): String? {
        val candidate = when (kind) {
            "background" -> args.getOrNull(1)
            "clip" -> args.getOrNull(0)
            else -> {
                val named = args.firstOrNull {
                    Regex("^shape\\s*=").containsMatchIn(it.trim())
                }?.substringAfter('=', "")?.trim()
                named ?: args.getOrNull(2)
            }
        } ?: return null
        val shape = candidate.trim()
        if (!looksLikeShape(shape)) return null
        return normalizeShape(shape)
    }

    private fun looksLikeShape(candidate: String): Boolean =
        candidate.contains("Shape") || candidate.contains("shape") ||
            candidate in knownShapeTokens

    private fun normalizeShape(token: String): String {
        val compact = token.replace(Regex("\\s+"), " ").trim()
        val bare = Regex("^com\\.kennyb1201\\.kbstream\\.ui\\.theme\\.").replace(compact, "")
        return when (bare) {
            "CardShape" -> "KBShapeCard"
            else -> bare
        }
    }

    private fun splitArgs(text: String): List<String> {
        val args = mutableListOf<String>()
        var depth = 0
        var start = 0
        text.forEachIndexed { index, c ->
            when (c) {
                '(', '[', '{' -> depth++
                ')', ']', '}' -> depth--
                ',' -> if (depth == 0) {
                    args += text.substring(start, index).trim()
                    start = index + 1
                }
            }
        }
        val tail = text.substring(start).trim()
        if (tail.isNotEmpty()) args += tail
        return args
    }

    private fun matching(code: String, open: Int, openChar: Char, closeChar: Char): Int {
        var depth = 0
        for (i in open until code.length) {
            when (code[i]) {
                openChar -> depth++
                closeChar -> {
                    depth--
                    if (depth == 0) return i
                }
            }
        }
        return -1
    }

    private fun matchingBackward(code: String, close: Int, openChar: Char, closeChar: Char): Int {
        var depth = 0
        for (i in close downTo 0) {
            when (code[i]) {
                closeChar -> depth++
                openChar -> {
                    depth--
                    if (depth == 0) return i
                }
            }
        }
        return -1
    }

    /** Start of the modifier chain that owns the dot at [dot]. */
    private fun chainStart(code: String, dot: Int): Int {
        var i = dot - 1
        while (i >= 0) {
            while (i >= 0 && code[i].isWhitespace()) i--
            if (i < 0) break
            val c = code[i]
            if (c == ')' || c == ']' || c == '}') {
                val open = when (c) {
                    ')' -> '('
                    ']' -> '['
                    else -> '{'
                }
                val j = matchingBackward(code, i, open, c)
                if (j < 0) break
                i = j - 1
                continue
            }
            if (c.isLetterOrDigit() || c == '_') {
                while (i >= 0 && (code[i].isLetterOrDigit() || code[i] == '_')) i--
                if (i >= 0 && code[i] == '.') {
                    i--
                    continue
                }
                return i + 1
            }
            return i + 1
        }
        return 0
    }

    /** Source with comment and string bodies blanked, preserving offsets and lines. */
    private fun maskCommentsAndStrings(source: String): String {
        val out = CharArray(source.length)
        var i = 0
        var lineComment = false
        var blockComment = false
        var string = false
        var rawString = false
        var char = false
        var escaped = false
        while (i < source.length) {
            val c = source[i]
            val next = source.getOrNull(i + 1)
            when {
                lineComment -> {
                    out[i] = if (c == '\n') c else ' '
                    if (c == '\n') lineComment = false
                }
                blockComment -> {
                    if (c == '*' && next == '/') {
                        out[i] = ' '
                        out[i + 1] = ' '
                        blockComment = false
                        i++
                    } else {
                        out[i] = if (c == '\n') c else ' '
                    }
                }
                rawString -> {
                    if (source.startsWith("\"\"\"", i)) {
                        out[i] = ' '
                        out[i + 1] = ' '
                        out[i + 2] = ' '
                        rawString = false
                        i += 2
                    } else {
                        out[i] = if (c == '\n') c else ' '
                    }
                }
                string -> {
                    when {
                        escaped -> {
                            out[i] = ' '
                            escaped = false
                        }
                        c == '\\' -> {
                            out[i] = ' '
                            escaped = true
                        }
                        c == '"' -> {
                            out[i] = c
                            string = false
                        }
                        else -> out[i] = if (c == '\n') c else ' '
                    }
                }
                char -> {
                    when {
                        escaped -> {
                            out[i] = ' '
                            escaped = false
                        }
                        c == '\\' -> {
                            out[i] = ' '
                            escaped = true
                        }
                        c == '\'' -> {
                            out[i] = c
                            char = false
                        }
                        else -> out[i] = ' '
                    }
                }
                else -> when {
                    c == '/' && next == '/' -> {
                        out[i] = ' '
                        out[i + 1] = ' '
                        lineComment = true
                        i++
                    }
                    c == '/' && next == '*' -> {
                        out[i] = ' '
                        out[i + 1] = ' '
                        blockComment = true
                        i++
                    }
                    source.startsWith("\"\"\"", i) -> {
                        out[i] = ' '
                        out[i + 1] = ' '
                        out[i + 2] = ' '
                        rawString = true
                        i += 2
                    }
                    c == '"' -> {
                        out[i] = c
                        string = true
                    }
                    c == '\'' -> {
                        out[i] = c
                        char = true
                    }
                    else -> out[i] = c
                }
            }
            i++
        }
        return String(out)
    }

    private fun filterPending(
        cards: List<CardCall>,
        violation: (CardCall) -> String?,
        allowlist: List<PendingSite>
    ): List<String> {
        val matched = mutableListOf<String>()
        val unclassified = mutableListOf<String>()
        cards.forEach { card ->
            val problem = violation(card) ?: return@forEach
            val entry = allowlist.firstOrNull {
                it.file == card.file &&
                    (card.header + "\n" + card.content).contains(it.marker)
            }
            if (entry == null) {
                unclassified += "$problem (${card.file}:${card.line})"
            } else {
                matched += entry.label
            }
        }
        assertTrue(
            "unclassified shape mismatches (classify per shape family or fix):\n" +
                unclassified.joinToString("\n"),
            unclassified.isEmpty()
        )
        assertEquals(
            "allowlist entries must match actual sites exactly; remove an entry once its batch lands",
            allowlist.map { it.label }.sorted(),
            matched.distinct().sorted()
        )
        return matched
    }

    @Test
    fun `full-width inner paint matches the wrapper shape family`() {
        val cards = allCards()
        assertTrue(
            "the app-wide scan must cover every KBCard under ui/",
            cards.size >= 190 &&
                cards.any { it.file == "settings/SettingsScreen.kt" } &&
                cards.any { it.file == "sports/SportsHubScreen.kt" } &&
                cards.any { it.file == "mobile/SportsHubScreenMobile.kt" } &&
                cards.any { it.file == "iptv/GuideScreen.kt" }
        )
        filterPending(
            cards,
            violation = { card ->
                val wrong = card.paints.firstOrNull {
                    it.chainHasFillMaxWidth && it.shape != card.wrapperShape
                }
                wrong?.let {
                    "full-width ${it.kind} paints ${it.shape} under wrapper ${card.wrapperShape} (line ${it.line})"
                }
            },
            allowlist = pendingFullWidthRows
        )
    }

    @Test
    fun `wrap-content pill content needs a pill wrapper or the row variant`() {
        val violations = allCards()
            .filter { it.wrapperShape != "KBShapePill" }
            .mapNotNull { card ->
                val content = card.content
                val hasPlainPill = Regex("(?<![A-Za-z0-9_])PillChip\\s*\\(").containsMatchIn(content)
                val hasPlainChoice = Regex("(?<![A-Za-z0-9_])KBChoiceChip\\s*\\(")
                    .findAll(content)
                    .any { match ->
                        val open = match.range.last
                        val close = matching(content, open, '(', ')')
                        val body = if (close > 0) content.substring(open, close + 1) else ""
                        !body.contains("KBShapeRow")
                    }
                if (hasPlainPill || hasPlainChoice) {
                    "pill content under ${card.wrapperShape} wrapper (${card.file}:${card.line})"
                } else {
                    null
                }
            }
        assertTrue(
            "wrap-content pill content needs a pill wrapper or the row-variant KBChoiceChip:\n" +
                violations.joinToString("\n"),
            violations.isEmpty()
        )
    }

    @Test
    fun `dialog rows use the row-variant chip and verify buttons use KBButton`() {
        val settingsCards = cardsIn(File(uiDir, "settings/SettingsScreen.kt"))
        val dialogMarkers = listOf(
            "onPick(player)",
            "onChooseCustom",
            "onAskEachTime",
            "onClear",
            "onPick(app)",
            "draft = if (key in draft)"
        )
        dialogMarkers.forEach { marker ->
            val card = settingsCards.firstOrNull { it.header.contains(marker) }
            assertTrue("dialog row $marker must be found", card != null)
            card!!
            assertEquals(
                "dialog row $marker wrapper must be KBShapeRow",
                "KBShapeRow",
                card.wrapperShape
            )
            assertTrue(
                "dialog row $marker must use the row-variant KBChoiceChip under KBShapeRow",
                card.content.contains("KBChoiceChip(") &&
                    card.content.contains("KBShapeRow") &&
                    !card.content.contains("PillChip(")
            )
        }
        val source = File(uiDir, "settings/SettingsScreen.kt").readText()
        val verifyButtons = Regex(
            "KBButton\\(\\s*label = if \\([A-Za-z]+\\) stringResource\\(R\\.string\\.settings_verifying_2\\) " +
                "else stringResource\\(R\\.string\\.settings_verify\\)"
        )
        assertEquals(
            "both Verify buttons must be KBButton",
            2,
            verifyButtons.findAll(source).count()
        )
        val chipSource = File(uiDir, "components/KBChoiceChip.kt").readText()
        assertTrue(
            "KBChoiceChip must take a shape with KBShapePill default",
            chipSource.contains("shape: Shape = KBShapePill")
        )
        assertTrue(
            "row-variant chip must use its shape for clip/background/border",
            chipSource.contains(".clip(shape)") &&
                Regex(",\\s*shape\\s*\\)").findAll(chipSource).count() >= 2
        )
        assertTrue(
            "row-variant chip label must ellipsize",
            chipSource.contains("overflow = TextOverflow.Ellipsis")
        )
    }

    @Test
    fun `background and border in one modifier chain use the same shape`() {
        val bad = mutableListOf<String>()
        allCards().forEach { card ->
            card.paints
                .filter { it.kind == "background" || it.kind == "border" }
                .groupBy { it.chainStart }
                .forEach { (_, paints) ->
                    val shapes = paints.map { it.shape }.distinct()
                    if (shapes.size > 1) {
                        bad += "${card.file}:${card.line} chain paints ${shapes.joinToString(" / ")}"
                    }
                }
        }
        assertTrue(
            "one modifier chain must not paint background and border with different shapes:\n" +
                bad.joinToString("\n"),
            bad.isEmpty()
        )
    }

    @Test
    fun `shape alias table is pinned`() {
        assertEquals("KBShapeCard", normalizeShape("KBShapeCard"))
        assertEquals("KBShapeCard", normalizeShape("CardShape"))
        assertEquals("KBShapeCard", normalizeShape("com.kennyb1201.kbstream.ui.theme.KBShapeCard"))
        assertEquals("KBShapeCard", normalizeShape("com.kennyb1201.kbstream.ui.theme.CardShape"))
        assertEquals("KBShapePill", normalizeShape("KBShapePill"))
        assertEquals(
            "KBShapePill",
            normalizeShape("com.kennyb1201.kbstream.ui.theme.KBShapePill")
        )
        assertEquals("KBShapeRow", normalizeShape("KBShapeRow"))
        variableShapes.forEach { token ->
            assertEquals("a variable shape must not be coerced to a family token", token, normalizeShape(token))
        }
    }

    @Test
    fun `variable wrapper shapes paint the same variable or are allowlisted`() {
        val cards = allCards()
        val variableCards = cards.filter { it.wrapperShape !in knownShapeTokens }
        val matched = mutableListOf<String>()
        val unlisted = mutableListOf<String>()
        variableCards.forEach { card ->
            val sameInside = card.paints.any { it.shape == card.wrapperShape }
            if (sameInside) return@forEach
            val entry = variableShapeAllowlist.firstOrNull {
                it.file == card.file &&
                    (card.header + "\n" + card.content).contains(it.marker)
            }
            if (entry == null) {
                unlisted += "${card.file}:${card.line} wrapper=${card.wrapperShape}"
            } else {
                matched += entry.label
            }
        }
        assertTrue(
            "variable KBCard shapes need the same variable painted inside or a named reason:\n" +
                unlisted.joinToString("\n"),
            unlisted.isEmpty()
        )
        assertEquals(
            "variable-shape allowlist must match the poster-edge tiles exactly",
            variableShapeAllowlist.map { it.label }.sorted(),
            matched.distinct().sorted()
        )
    }

    @Test
    fun `Settings rows keep the KBShapeRow silhouette`() {
        val settingsCards = cardsIn(File(uiDir, "settings/SettingsScreen.kt"))

        val rail = settingsCards.firstOrNull { it.header.contains("onSelect(pane)") }
        assertTrue("Settings rail row must be found", rail != null)
        rail!!
        assertEquals("Settings rail row wrapper must be KBShapeRow", "KBShapeRow", rail.wrapperShape)
        assertTrue(
            "Settings rail row selected fill/border must paint KBShapeRow",
            rail.content.contains("KBShapeRow") && !rail.content.contains("KBShapePill")
        )

        val search = settingsCards.firstOrNull { it.header.contains("onPick(entry)") }
        assertTrue("Settings search result row must be found", search != null)
        search!!
        assertEquals("Settings search row wrapper must be KBShapeRow", "KBShapeRow", search.wrapperShape)
        assertTrue(
            "Settings search row plate must paint KBShapeRow",
            search.content.contains("KBShapeRow")
        )

        val phoneNav = cardsIn(File(uiDir, "mobile/SettingsScreenMobile.kt"))
            .firstOrNull {
                it.header.contains("onClick = onClick") && it.content.contains("horizontalPadding")
            }
        assertTrue("Phone SettingsNavRowMobile must be found", phoneNav != null)
        phoneNav!!
        assertEquals("Phone settings nav row wrapper must be KBShapeRow", "KBShapeRow", phoneNav.wrapperShape)
        assertTrue(
            "Phone settings nav row plate must paint KBShapeRow",
            phoneNav.content.contains("KBShapeRow")
        )

        val source = File(uiDir, "settings/SettingsScreen.kt").readText()
        val rowContent = source
            .substringAfter("private fun SettingsRowContent(")
            .substringBefore("\n@Composable")
        assertTrue(
            "SettingsRowContent (shared ToggleRow/NavigationRow plate) must paint KBShapeRow",
            rowContent.contains("KBShapeRow") && !rowContent.contains("KBShapeCard")
        )
    }
}
