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
 * allowlist with a reason. Batch D also moved SportsHub, TorBox review and
 * Guide rows (TV and phone) into KBShapeRow; those sites are named in the
 * batch D assertions below. The shape-family table of record lives in
 * Theme.kt; a wrong-family site fails with both the wrapper and inner family
 * named.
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
            "detail/DetailScreen.kt",
            "DetailScreen media tile poster edge",
            "shape = posterEdgeShape()",
            "fenced",
            "Detail media tile passes the viewer's Poster Edge shape to KBCard; artwork clipping is the wrapper's shape"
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

    private fun shapeFamily(token: String): String = when (normalizeShape(token)) {
        "KBShapeRow" -> "Row"
        "KBShapeCard" -> "Card/tile"
        "KBShapePill", "CircleShape" -> "Pill"
        "KBShapePanel", "KBShapeDialog" -> "Panel/Dialog"
        "KBShapeChip", "KBShapeSmall" -> "Badge"
        "KBShapeSheet" -> "Sheet"
        "KBShapeSoftPill" -> "Poster edge"
        else -> "Unclassified"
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
        val violations = cards.mapNotNull { card ->
            val wrong = card.paints.firstOrNull {
                it.chainHasFillMaxWidth && it.shape != card.wrapperShape
            }
            wrong?.let {
                "${card.file}:${card.line} full-width ${it.kind} paints ${it.shape} " +
                    "(${shapeFamily(it.shape)} family) under wrapper ${card.wrapperShape} " +
                    "(${shapeFamily(card.wrapperShape)} family) (paint line ${it.line})"
            }
        }
        assertTrue(
            "full-width inner paint must use the wrapper shape family:\n" +
                violations.joinToString("\n"),
            violations.isEmpty()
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
        assertEquals("Card/tile", shapeFamily("KBShapeCard"))
        assertEquals("Card/tile", shapeFamily("CardShape"))
        assertEquals("Row", shapeFamily("KBShapeRow"))
        assertEquals("Pill", shapeFamily("KBShapePill"))
        assertEquals("Pill", shapeFamily("CircleShape"))
        assertEquals("Panel/Dialog", shapeFamily("KBShapePanel"))
        assertEquals("Panel/Dialog", shapeFamily("KBShapeDialog"))
        assertEquals("Badge", shapeFamily("KBShapeChip"))
        assertEquals("Badge", shapeFamily("KBShapeSmall"))
        assertEquals("Sheet", shapeFamily("KBShapeSheet"))
        assertEquals("Poster edge", shapeFamily("KBShapeSoftPill"))
        assertEquals("Unclassified", shapeFamily("tileShape"))
        val theme = File(uiDir, "theme/Theme.kt").readText()
        listOf(
            "| Family | Token | Surfaces | Rule |",
            "| Row |",
            "| Card/tile |",
            "| Pill |",
            "| Panel/Dialog |",
            "| Badge |",
            "| Sheet |"
        ).forEach { row ->
            assertTrue(
                "Theme.kt must carry the shape-family table row $row",
                theme.contains(row)
            )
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
                it.header.contains("onClick =") && it.content.contains("horizontalPadding")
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

    @Test
    fun `SportsHub TorBox and Guide rows use the row family`() {
        fun functionBody(source: String, signature: String): String =
            source.substringAfter(signature).substringBefore("\n@Composable")

        val sportsTvSource = File(uiDir, "sports/SportsHubScreen.kt").readText()
        val sportsTvCards = cardsIn(File(uiDir, "sports/SportsHubScreen.kt"))
        val sportsPhoneSource = File(uiDir, "mobile/SportsHubScreenMobile.kt").readText()
        val sportsPhoneCards = cardsIn(File(uiDir, "mobile/SportsHubScreenMobile.kt"))

        fun requireRowCard(
            cards: List<CardCall>,
            label: String,
            headerMarker: String? = null,
            contentMarker: String? = null,
            requireInnerRow: Boolean = true
        ) {
            val card = cards.firstOrNull { card ->
                (headerMarker == null || card.header.contains(headerMarker)) &&
                    (contentMarker == null || card.content.contains(contentMarker))
            }
            assertTrue("$label card must be found", card != null)
            card!!
            assertEquals("$label wrapper must be KBShapeRow", "KBShapeRow", card.wrapperShape)
            if (requireInnerRow) {
                assertTrue(
                    "$label inner plate must paint KBShapeRow",
                    card.content.contains("KBShapeRow") &&
                        !card.content.contains("KBShapeChip") &&
                        !card.content.contains("background(KBSurfaceRaised, KBShapePill)") &&
                        !card.content.contains("background(KBSurfaceRaised, KBShapeSmall)")
                )
            }
        }

        requireRowCard(
            sportsTvCards,
            "SportsHub TV followed team row",
            headerMarker = "onToggle(!followed)",
            contentMarker = "sports_following"
        )
        requireRowCard(
            sportsTvCards,
            "SportsHub TV league toggle row",
            headerMarker = "onToggle(!checked)",
            contentMarker = "leagueDisplayName"
        )
        requireRowCard(
            sportsTvCards,
            "SportsHub TV reminders row",
            headerMarker = "onToggle(!checked)",
            contentMarker = "sports_notify_me_when_followed_teams_play"
        )
        requireRowCard(
            sportsTvCards,
            "SportsHub TV per-game reminder row",
            headerMarker = "onClick = onToggle",
            contentMarker = "sports_remind_me_when_this_game_starts"
        )
        requireRowCard(
            sportsTvCards,
            "SportsHub TV clear memory row",
            contentMarker = "sports_forget_learned_channel_picks"
        )
        requireRowCard(
            sportsTvCards,
            "SportsHub TV team schedule row",
            headerMarker = "modifier = modifier.fillMaxWidth()",
            contentMarker = "SportsTeamScheduleRules.dateLine(game",
            requireInnerRow = false
        )
        requireRowCard(
            sportsTvCards,
            "SportsHub TV standings row",
            headerMarker = "onLongClick = onToggleFollow",
            requireInnerRow = false
        )

        val backupRows = sportsTvCards.filter {
            it.content.contains("BackupChannelLabel(channel = backup)")
        }
        assertEquals("SportsHub TV backup feed rows must be found", 2, backupRows.size)
        backupRows.forEach { card ->
            assertEquals(
                "SportsHub TV backup feed row wrapper must be KBShapeRow",
                "KBShapeRow",
                card.wrapperShape
            )
        }
        val watchCards = sportsTvCards.filter { it.content.contains("WatchButtonLabel(") }
        assertTrue("SportsHub TV watch action cards must be found", watchCards.isNotEmpty())
        watchCards.forEach { card ->
            assertEquals(
                "SportsHub TV watch action button must stay KBShapePill",
                "KBShapePill",
                card.wrapperShape
            )
        }

        val statRow = functionBody(sportsTvSource, "private fun StatCompareRow(")
        assertTrue(
            "SportsHub TV stat row clip must use KBShapeRow",
            statRow.contains(".clip(KBShapeRow)") && !statRow.contains(".clip(KBShapeChip)")
        )
        val backupLabel = functionBody(sportsTvSource, "private fun BackupChannelLabel(")
        assertTrue(
            "SportsHub TV backup label plate must paint KBShapeRow",
            backupLabel.contains(".background(KBSurfaceRaised, KBShapeRow)") &&
                !backupLabel.contains("KBShapePill")
        )
        val watchLabel = functionBody(sportsTvSource, "private fun WatchButtonLabel(")
        assertTrue(
            "SportsHub TV watch button label must stay a pill",
            watchLabel.contains("KBShapePill") && !watchLabel.contains("KBShapeRow")
        )

        requireRowCard(
            sportsPhoneCards,
            "SportsHub phone followed team row",
            headerMarker = "onToggle(team, !followed)",
            contentMarker = "sports_following"
        )
        requireRowCard(
            sportsPhoneCards,
            "SportsHub phone team schedule row",
            contentMarker = "matchupLine(game)"
        )
        requireRowCard(
            sportsPhoneCards,
            "SportsHub phone reminders row",
            headerMarker = "onToggleReminders(!reminders)"
        )
        requireRowCard(
            sportsPhoneCards,
            "SportsHub phone league toggle row",
            headerMarker = "onToggle(!checked)",
            contentMarker = "leagueDisplayName"
        )
        requireRowCard(
            sportsPhoneCards,
            "SportsHub phone clear memory row",
            contentMarker = "sports_forget_learned_channel_picks"
        )
        requireRowCard(
            sportsPhoneCards,
            "SportsHub phone standings row",
            headerMarker = "onLongClick = onToggleFollow",
            requireInnerRow = false
        )

        val reminderRow = functionBody(sportsPhoneSource, "private fun MobileReminderToggleRow(")
        assertTrue(
            "SportsHub phone reminder toggle row clip must use KBShapeRow",
            reminderRow.contains(".clip(KBShapeRow)") && !reminderRow.contains(".clip(KBShapePill)")
        )
        val statsRow = functionBody(sportsPhoneSource, "private fun StatsSectionMobile(")
        assertTrue(
            "SportsHub phone stat row plate must paint KBShapeRow",
            statsRow.contains("KBSurfaceRaised.copy(alpha = 0.45f), KBShapeRow)") &&
                !statsRow.contains("KBSurfaceRaised.copy(alpha = 0.45f), KBShapePill)")
        )

        listOf(
            "settings/TorBoxReviewDialog.kt" to "TorBox review dialog (TV)",
            "mobile/TorBoxReviewDialogMobile.kt" to "TorBox review dialog (phone)"
        ).forEach { (path, label) ->
            val source = File(uiDir, path).readText()
            val row = cardsIn(File(uiDir, path)).firstOrNull { card ->
                (card.header + "\n" + card.content).contains("selected + row.key")
            }
            assertTrue("$label row must be found", row != null)
            row!!
            assertEquals("$label row wrapper must be KBShapeRow", "KBShapeRow", row.wrapperShape)
            assertTrue(
                "$label row plate must paint KBShapeRow",
                row.content.contains("background(KBSurfaceRaised, KBShapeRow)") &&
                    !row.content.contains("background(KBSurfaceRaised, KBShapeSmall)")
            )
            assertEquals(
                "$label checkbox square must stay KBShapeSmall for its border and fill",
                2,
                Regex("(?<![A-Za-z0-9_])KBShapeSmall(?![A-Za-z0-9_])").findAll(row.content).count()
            )
            assertTrue(
                "$label pinned footer bar must use KBShapeRow",
                source.contains(".background(KBSurface, KBShapeRow)") &&
                    !source.contains(".background(KBSurface, KBShapeSmall)")
            )
        }

        val guideTvSource = File(uiDir, "iptv/GuideScreen.kt").readText()
        val guideTvCards = cardsIn(File(uiDir, "iptv/GuideScreen.kt"))
        val channelRow = guideTvCards.firstOrNull { it.content.contains(".clip(rowShape)") }
        assertTrue("Guide TV channel row must be found", channelRow != null)
        channelRow!!
        assertEquals(
            "Guide TV channel row wrapper must paint the same rowShape variable",
            "rowShape",
            channelRow.wrapperShape
        )
        assertTrue(
            "Guide TV channel rowShape must be KBShapeRow",
            guideTvSource.contains("val rowShape = KBShapeRow") &&
                !guideTvSource.contains("val rowShape = KBShapeCard")
        )
        val catchupRow = guideTvCards.firstOrNull { it.header.contains("onPlay(program)") }
        assertTrue("Guide TV catchup program row must be found", catchupRow != null)
        assertEquals(
            "Guide TV catchup program row wrapper must be KBShapeRow",
            "KBShapeRow",
            catchupRow!!.wrapperShape
        )

        val guidePhoneSource = File(uiDir, "mobile/GuideScreenMobile.kt").readText()
        val setupRowRegex = Regex(
            "\\.clip\\(KBShapeRow\\)\\s*" +
                "\\.background\\(KBSurfaceRaised\\.copy\\(alpha = 0\\.82f\\)\\)\\s*" +
                "\\.border\\(1\\.dp, KBTextLo\\.copy\\(alpha = 0\\.18f\\), KBShapeRow\\)"
        )
        assertTrue(
            "Guide phone playlist source rows must clip and border on KBShapeRow",
            setupRowRegex.containsMatchIn(guidePhoneSource) &&
                !guidePhoneSource.contains(".border(1.dp, KBTextLo.copy(alpha = 0.18f), KBShapePill)")
        )
        val catchupRowRegex = Regex(
            "\\.clip\\(KBShapeRow\\)\\s*\\.clickable \\{ onPlay\\(program\\) \\}"
        )
        assertTrue(
            "Guide phone catchup program rows must clip to KBShapeRow",
            catchupRowRegex.containsMatchIn(guidePhoneSource)
        )
    }

    @Test
    fun `corner literals are tokenized and the TV theme carries the shape scale`() {
        val literal = Regex("RoundedCornerShape\\(")
        val remaining = uiFiles()
            .filter {
                val path = it.relativeTo(uiDir).invariantSeparatorsPath
                path != "components/KBProgressBar.kt" && !path.startsWith("theme/")
            }
            .filter { literal.containsMatchIn(it.readText()) }
            .map { it.relativeTo(uiDir).invariantSeparatorsPath }
        assertTrue(
            "only the documented 2dp progress hairline may use RoundedCornerShape outside ui/theme/:\n" +
                remaining.joinToString("\n"),
            remaining.isEmpty()
        )

        val theme = File(uiDir, "theme/Theme.kt").readText()
        assertTrue(
            "the sheet token lives in the theme corner scale",
            theme.contains("val KBShapeSheet = RoundedCornerShape(28.dp)")
        )
        assertTrue(
            "the TV theme passes the app's shape scale to MaterialTheme",
            theme.contains("shapes = KBStreamShapes,") &&
                theme.contains("import androidx.tv.material3.Shapes") &&
                theme.contains("extraSmall = KBShapeSmall,") &&
                theme.contains("small = KBShapeCard,") &&
                theme.contains("medium = KBShapeCard,") &&
                theme.contains("large = KBShapePanel,") &&
                theme.contains("extraLarge = KBShapePanel,")
        )
        val mobileTheme = File(uiDir, "theme/MobileTheme.kt").readText()
        assertTrue(
            "the TV standard shape slots mirror the phone theme's standard slots",
            mobileTheme.contains("extraSmall = KBShapeSmall,") &&
                mobileTheme.contains("small = KBShapeCard,") &&
                mobileTheme.contains("medium = KBShapeCard,") &&
                mobileTheme.contains("large = KBShapePanel,") &&
                mobileTheme.contains("extraLarge = KBShapePanel,")
        )

        val expectedTokens = mapOf(
            "mobile/GuideScreenMobile.kt" to listOf(
                ".clip(KBShapeRow)",
                ".border(1.dp, KBTextLo.copy(alpha = 0.18f), KBShapeRow)"
            ),
            "remote/RemoteScreen.kt" to listOf(
                "KBAccent.copy(alpha = 0.22f) else KBSurfaceRaised,\n                KBShapeCard",
                "KBAccentText else KBTextLo.copy(alpha = 0.28f),\n                KBShapeCard"
            ),
            "library/LibraryCalendarPane.kt" to listOf(
                ".shadow(12.dp, KBShapePanel, clip = false)"
            ),
            "components/KBStatusMessage.kt" to listOf(
                "if (message.length > 32) KBShapePanel else KBShapePill"
            ),
            "components/touch/MobileChrome.kt" to listOf(
                "if (message.length > 32) KBShapePanel else KBShapePill"
            ),
            "components/touch/TouchTextField.kt" to listOf(
                "if (multiline) KBShapePanel else KBShapePill"
            ),
            "iptv/GuideGridView.kt" to listOf(".clip(KBShapePanel)"),
            "components/touch/TouchDialog.kt" to listOf("val KBSheetShape = KBShapeSheet")
        )
        expectedTokens.forEach { (path, markers) ->
            val source = File(uiDir, path).readText()
            markers.forEach { marker ->
                assertTrue("$path must use $marker", source.contains(marker))
            }
        }
        val progress = File(uiDir, "components/KBProgressBar.kt").readText()
        assertTrue(
            "the 2dp progress hairline literal stays documented in its component",
            progress.contains("private val PROGRESS_SHAPE = RoundedCornerShape(2.dp)")
        )
    }
}
