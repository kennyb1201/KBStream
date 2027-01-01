package com.kennyb1201.kbstream.ui.detail

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Reviews anchor discipline (Batch B): leg arrival never scrolls or focuses
 * the rail, tab/title entry clears the anchor and starts at review card 0,
 * tab/header entry is clamped to card 0, and only user sort/load-more preserves
 * the reading anchor by review identity on both screens.
 */
class ReviewAnchorDisciplineTest {

    private val tv = source("ui/detail/DetailScreen.kt")
    private val phone = source("ui/mobile/DetailScreenMobile.kt")

    @Test
    fun `TV does not auto-scroll the review rail on list or leg publish`() {
        assertFalse(
            "the old publish-keyed auto-scroll effect is gone",
            squash(tv).contains(
                "LaunchedEffect(reviews.map{it.id},reviewSort,reviewVisibleLimit){valanchor=reviewAnchorId?:return@LaunchedEffect"
            )
        )
        val effect = block(
            tv,
            "LaunchedEffect(\n                reviews.map { it.id },\n                reviewSort,\n                reviewVisibleLimit,\n                reviewAnchorScrollPending\n            )"
        )
        assertTrue(
            "the scroll only runs when a user action armed the anchor",
            effect.contains("if (!reviewAnchorScrollPending) return@LaunchedEffect")
        )
        assertTrue(
            "the anchor is captured from the focused/visible review identity",
            tv.contains("fun captureReviewAnchorForUserAction()") &&
                tv.contains("reviewAnchorId = focused ?: visible?.removePrefix(\"review:\")")
        )
        assertTrue(
            "sort and load-more are the only controls that arm the anchor",
            tv.contains("captureReviewAnchorForUserAction()") &&
                block(
                    tv,
                    "if (reviews.isNotEmpty() && reviews.size < maxOf(reviewCountTotal, rawReviews.size))"
                ).let { loadMore ->
                    loadMore.contains("captureReviewAnchorForUserAction()") &&
                        loadMore.contains("viewModel.loadMoreReviews()")
                }
        )
    }

    @Test
    fun `TV clears the anchor on tab and title entry and starts at card 0`() {
        val effect = block(tv, "LaunchedEffect(detailKey, activeTab) {\n        reviewAnchorId = null")
        assertTrue(
            "tab/title entry clears both the action anchor and last-focused review",
            effect.contains("reviewAnchorId = null") &&
                effect.contains("reviewFocusedId = null") &&
                effect.contains("reviewAnchorScrollPending = false")
        )
        assertTrue(
            "entering Reviews starts the rail at card 0",
            effect.contains("activeTab == DetailTab.REVIEWS") &&
                effect.contains("reviewsRowState.scrollToItem(0)")
        )
        assertTrue(
            "focus changes only remember the focused review, never arm an auto-scroll",
            tv.contains("if (focusState.isFocused) {\n                                                        reviewFocusedId = review.id") &&
                !tv.contains("if (focusState.isFocused) reviewAnchorId = review.id")
        )
    }

    @Test
    fun `TV clamps tab and header entry to review card 0 and chains header to card 0`() {
        assertTrue(
            "chain row entry from TABS or HEADER forces review column 0",
            tv.contains("target == DetailRow.REVIEWS &&") &&
                tv.contains("(from == DetailRow.TABS || from == DetailRow.HEADER)") &&
                tv.contains("targetColumn = if (")
        )
        assertTrue(
            "header controls focus card 0 on DOWN",
            tv.contains("fun focusReviewRailEntry()") &&
                tv.contains("focusChipColumn(REVIEWS_ROW_KEY, 0)") &&
                tv.contains("onDown = { focusReviewRailEntry() }")
        )
        assertTrue(
            "the first review card reaches the header controls above it",
            tv.contains("reviewIndex == 0 &&") &&
                tv.contains("reviewHeaderFirstFocusRequester") &&
                tv.contains("Key.DirectionUp")
        )
        val headerAt = tv.indexOf("item(key = \"reviews-header\"")
        val card0At = tv.indexOf("key = { _, review -> \"review:\${review.id}\" }")
        val composeAt = tv.indexOf("key = REVIEW_COMPOSE_KEY")
        assertTrue(
            "painted order is header controls, card 0/cards, then compose",
            headerAt in 0 until card0At && card0At < composeAt &&
                tv.substring(headerAt, card0At).contains("focusReviewRailEntry()") &&
                tv.substring(card0At, composeAt).contains("detailRowVerticalFocus(")
        )
    }

    @Test
    fun `phone has parity anchor rules on its review list`() {
        assertFalse(
            "phone no longer tracks the first visible index into an auto-scroll anchor",
            phone.contains("snapshotFlow { reviewRowState.firstVisibleItemIndex }")
        )
        val tabEffect = block(phone, "LaunchedEffect(detailKey, activeTab) {\n            reviewAnchorId = null")
        assertTrue(
            "phone clears anchors on tab/title entry and starts card 0",
            tabEffect.contains("reviewAnchorId = null") &&
                tabEffect.contains("reviewAnchorScrollPending = false") &&
                tabEffect.contains("activeTab == DetailTab.REVIEWS") &&
                tabEffect.contains("reviewRowState.scrollToItem(0)")
        )
        assertTrue(
            "phone scroll is gated on user action",
            phone.contains("fun captureReviewAnchorForUserAction()") &&
                phone.contains("if (!reviewAnchorScrollPending) return@LaunchedEffect")
        )
        assertTrue(
            "phone sort and load-more capture the anchor before the ViewModel action",
            phone.contains("captureReviewAnchorForUserAction()\n                                    viewModel.setReviewSort") &&
                phone.contains("captureReviewAnchorForUserAction()\n                                        viewModel.loadMoreReviews()")
        )
    }

    private fun block(source: String, declaration: String): String {
        val at = source.indexOf(declaration)
        require(at >= 0) { "missing: $declaration" }
        val openParen = source.indexOf('(', at)
        var bodyStart = -1
        if (openParen >= 0 && openParen < source.indexOf('{', at).let { if (it < 0) Int.MAX_VALUE else it }) {
            var parens = 0
            var closeParen = -1
            for (i in openParen until source.length) {
                when (source[i]) {
                    '(' -> parens++
                    ')' -> {
                        parens--
                        if (parens == 0) {
                            closeParen = i
                            break
                        }
                    }
                }
            }
            if (closeParen >= 0) bodyStart = source.indexOf("{", closeParen)
        }
        if (bodyStart < 0) bodyStart = source.indexOf("{", at)
        require(bodyStart > at) { "no body: $declaration" }
        var depth = 0
        for (i in bodyStart until source.length) {
            when (source[i]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return source.substring(at, i + 1)
                }
            }
        }
        error("unbalanced: $declaration")
    }

    private fun squash(source: String): String = source.replace(Regex("\\s+"), "")

    private fun source(relative: String): String {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate =
                    File(dir, "${prefix}src/main/java/com/kennyb1201/kbstream/$relative")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source not found above ${System.getProperty("user.dir")}: $relative")
    }
}
