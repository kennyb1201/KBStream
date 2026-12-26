package com.kennyb1201.kbstream.ui.actor

import com.kennyb1201.kbstream.data.format.DateFormats
import com.kennyb1201.kbstream.data.tmdb.TmdbCombinedCredits
import com.kennyb1201.kbstream.data.tmdb.TmdbPersonDetail
import com.kennyb1201.kbstream.data.tmdb.age
import com.kennyb1201.kbstream.data.tmdb.formattedBirthday
import com.kennyb1201.kbstream.data.tmdb.mergePersonBiographyFallback
import com.kennyb1201.kbstream.data.tmdb.metaLine
import com.kennyb1201.kbstream.data.tmdb.personPayloadCacheKey
import com.kennyb1201.kbstream.ui.components.PosterMenuText
import com.kennyb1201.kbstream.ui.components.watchedMenuDescription
import com.kennyb1201.kbstream.ui.components.watchedMenuLabel
import java.io.File
import java.time.LocalDate
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Actor Batch E: resource-backed templates, locale-honest meta dates and the
 * English biography fallback partition.
 */
class ActorBatchEContractTest {

    private val sourceRoot: File by lazy { findSourceRoot() }
    private val resRoot: File by lazy { File(sourceRoot, "../../../../res").canonicalFile }

    private fun read(relative: String): String {
        val file = File(sourceRoot, relative)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun strings(locale: String): String =
        File(resRoot, "$locale/strings.xml").readText()

    private fun stringValue(locale: String, key: String): String {
        val match = Regex(
            "<string name=\"" + Regex.escape(key) + "\">(.*?)</string>",
            RegexOption.DOT_MATCHES_ALL
        ).find(strings(locale))
        assertTrue("$locale missing $key", match != null)
        return match!!.groupValues[1]
    }

    private fun placeholderOrder(value: String): List<String> {
        val regex = Regex("%(\\d+)[" + '$' + "]([sd])")
        return regex.findAll(value).map { it.value }.toList()
    }

    private fun person(
        birthday: String? = null,
        deathday: String? = null,
        place: String? = null,
        department: String? = null,
        biography: String? = null
    ): TmdbPersonDetail = TmdbPersonDetail(
        id = 1,
        name = "Test Person",
        biography = biography,
        birthday = birthday,
        deathday = deathday,
        placeOfBirth = place,
        knownForDepartment = department,
        combinedCredits = TmdbCombinedCredits()
    )

    // ── E1: actor templates ───────────────────────────────────────────────

    @Test
    fun `batch e actor and shared menu strings land in all four locales`() {
        val expectedEnglish = mapOf(
            "actor_top_work" to "Top work",
            "actor_born" to "Born %1\$s (age %2\$d)",
            "actor_lifetime" to "%1\$s – %2\$s (age %3\$d)",
            "menu_mark_every_season_watched" to
                "Mark every season watched on this device and your trackers",
            "menu_action_unavailable_suffix" to "unavailable",
            "menu_action_unavailable" to "%1\$s (unavailable)",
            "menu_action_destructive" to "%1\$s (destructive)",
            "menu_more_actions" to "More actions"
        )
        expectedEnglish.forEach { (key, value) ->
            assertEquals("English $key changed", value, stringValue("values", key))
        }
        listOf("values-es", "values-de", "values-ja").forEach { locale ->
            expectedEnglish.keys.forEach { key ->
                assertTrue(
                    "$locale missing $key",
                    strings(locale).contains("<string name=\"$key\">")
                )
            }
            assertEquals(
                "$locale actor_born placeholder order",
                listOf("%1\$s", "%2\$d"),
                placeholderOrder(stringValue(locale, "actor_born"))
            )
            assertEquals(
                "$locale actor_lifetime placeholder order",
                listOf("%1\$s", "%2\$s", "%3\$d"),
                placeholderOrder(stringValue(locale, "actor_lifetime"))
            )
            assertEquals(
                "$locale menu_action_unavailable placeholder order",
                listOf("%1\$s"),
                placeholderOrder(stringValue(locale, "menu_action_unavailable"))
            )
            assertEquals(
                "$locale menu_action_destructive placeholder order",
                listOf("%1\$s"),
                placeholderOrder(stringValue(locale, "menu_action_destructive"))
            )
        }
        assertTrue(stringValue("values-de", "actor_born").contains("Geboren"))
        assertTrue(stringValue("values-de", "menu_more_actions").contains("Weitere Aktionen"))
        assertTrue(stringValue("values-ja", "actor_born").contains("歳"))
        assertTrue(stringValue("values-es", "menu_more_actions").contains("acciones"))
    }

    @Test
    fun `actor source files carry no hardcoded user-visible copy`() {
        val actorFiles = listOf(
            "com/kennyb1201/kbstream/ui/actor/ActorScreen.kt",
            "com/kennyb1201/kbstream/ui/actor/ActorViewModel.kt",
            "com/kennyb1201/kbstream/ui/mobile/ActorScreenMobile.kt"
        )
        val forbidden = listOf(
            "\"View less\"",
            "\"View more\"",
            "\"Known for ",
            "\"Top work\"",
            "\"Born ",
            "\"TMDB request failed",
            "error_with_detail"
        )
        actorFiles.forEach { path ->
            val code = read(path).lineSequence()
                .filterNot {
                    val line = it.trim()
                    line.startsWith("//") || line.startsWith("*") || line.startsWith("/*")
                }
                .joinToString("\n")
            forbidden.forEach { literal ->
                assertFalse("$path still contains $literal", code.contains(literal))
            }
        }
        val tv = read("com/kennyb1201/kbstream/ui/actor/ActorScreen.kt")
        assertTrue(tv.contains("stringResource(R.string.actor_view_less)"))
        assertTrue(tv.contains("stringResource(R.string.actor_view_more)"))
        assertTrue(tv.contains("stringResource(R.string.actor_load_failed)"))
        val mobile = read("com/kennyb1201/kbstream/ui/mobile/ActorScreenMobile.kt")
        assertTrue(mobile.contains("stringResource(R.string.actor_load_failed)"))
    }

    @Test
    fun `actor known-for fallback and view labels are resource backed`() {
        assertTrue(read("com/kennyb1201/kbstream/ui/actor/ActorText.kt")
            .contains("R.string.actor_top_work"))
        assertTrue(read("com/kennyb1201/kbstream/ui/actor/ActorText.kt")
            .contains("R.string.actor_known_for"))
        val credit = com.kennyb1201.kbstream.data.tmdb.TmdbPersonCredit(
            id = 3,
            mediaType = "tv"
        )
        assertEquals("Known for Top work", actorKnownForLine(credit))
        assertEquals("Top work", actorKnownForTitle(credit))
    }

    // ── E2: shared menu templates ─────────────────────────────────────────

    @Test
    fun `shared watched menu templates have one resource-backed definition site`() {
        val menu = read("com/kennyb1201/kbstream/ui/components/PosterMenuText.kt")
        val contextMenu = read("com/kennyb1201/kbstream/ui/components/PosterContextMenu.kt")
        val semantics = read("com/kennyb1201/kbstream/ui/components/KBSemantics.kt")
        listOf(
            "R.string.detail_mark_entire_series_as_unwatched",
            "R.string.detail_mark_entire_series_as_watched",
            "R.string.detail_mark_as_unwatched",
            "R.string.detail_mark_as_watched",
            "R.string.detail_clear_every_season_on_this_device_and",
            "R.string.menu_mark_every_season_watched",
            "R.string.app_clear_watched_status_on_this_device_and",
            "R.string.home_show_this_title_as_watched",
            "R.string.menu_action_unavailable",
            "R.string.menu_action_destructive",
            "R.string.menu_more_actions"
        ).forEach { key ->
            assertTrue("PosterMenuText missing $key", menu.contains(key))
        }
        assertTrue(contextMenu.contains("PosterMenuText.watchedLabel("))
        assertTrue(contextMenu.contains("PosterMenuText.watchedDescription("))
        assertTrue(semantics.contains("PosterMenuText.unavailable("))
        assertTrue(semantics.contains("PosterMenuText.destructive("))
        assertTrue(semantics.contains("PosterMenuText.moreActions()"))
        assertFalse(contextMenu.contains("\"Mark Entire Series"))
        assertFalse(semantics.contains("\"More actions\""))
    }

    @Test
    fun `shared watched menu fallbacks stay English and localized resources paint`() {
        assertEquals("Mark Entire Series as Unwatched", watchedMenuLabel(true, "series"))
        assertEquals("Mark Entire Series as Watched", watchedMenuLabel(false, "tv"))
        assertEquals("Mark as Unwatched", watchedMenuLabel(true, "movie"))
        assertEquals("Mark as Watched", watchedMenuLabel(false, "movie"))
        assertEquals(
            "Clear every season on this device and your trackers",
            watchedMenuDescription(true, "series")
        )
        assertEquals(
            "Mark every season watched on this device and your trackers",
            watchedMenuDescription(false, "tv")
        )
        assertEquals(
            "Clear watched status on this device and Simkl",
            watchedMenuDescription(true, "movie")
        )
        assertEquals("Show this title as watched", watchedMenuDescription(false, "movie"))
        assertEquals("More actions", PosterMenuText.moreActions())
        assertEquals("X (unavailable)", PosterMenuText.unavailable("X"))
        assertEquals("X (destructive)", PosterMenuText.destructive("X"))
        assertEquals("unavailable", PosterMenuText.unavailableSuffix())
        assertTrue(stringValue("values-de", "menu_action_unavailable").contains("nicht verfügbar"))
        assertTrue(stringValue("values-es", "menu_action_unavailable").contains("no disponible"))
        assertTrue(stringValue("values-ja", "menu_action_unavailable").contains("利用不可"))
    }

    // ── E3: locale-honest meta line ───────────────────────────────────────

    @Test
    fun `english meta line stays byte identical for living deceased and unknown shapes`() {
        val today = LocalDate.of(2026, 12, 26)
        assertEquals(
            "Acting • Born Dec 26, 1980 (age 46)",
            person(birthday = "1980-12-26", department = "Acting").metaLine(Locale.US, today)
        )
        assertEquals(
            "Feb 26, 1932 – Jul 5, 2022 (age 90)",
            person(birthday = "1932-02-26", deathday = "2022-07-05").metaLine(Locale.US, today)
        )
        assertEquals(
            "New York",
            person(place = "New York").metaLine(Locale.US, today)
        )
        assertEquals("", person().metaLine(Locale.US, today))
    }

    @Test
    fun `german meta date order follows the app locale not US format`() {
        val german = Locale.forLanguageTag("de")
        assertEquals(
            "26.12.1980",
            person(birthday = "1980-12-26").formattedBirthday(german)
        )
        assertEquals(
            "26.12.1980",
            DateFormats.monthDayYear(german).format(LocalDate.of(1980, 12, 26))
        )
        val line = person(
            birthday = "1980-12-26",
            place = "Berlin",
            department = "Acting"
        ).metaLine(locale = german, today = LocalDate.of(2026, 12, 26))
        assertTrue(line.contains("26.12.1980"))
        assertTrue(line.contains("Berlin"))
        assertFalse(line.contains("Dec 26"))
    }

    @Test
    fun `age math is unchanged and crosses the birthday boundary correctly`() {
        val subject = person(birthday = "1980-12-26")
        assertEquals(45, subject.age(today = LocalDate.of(2026, 12, 25)))
        assertEquals(46, subject.age(today = LocalDate.of(2026, 12, 26)))
        assertEquals(46, subject.age(today = LocalDate.of(2026, 12, 27)))
        val deceased = person(birthday = "1932-02-26", deathday = "2022-07-05")
        assertEquals(90, deceased.age(today = LocalDate.of(2099, 1, 1)))
    }

    // ── E4: biography English fallback + A1 partition ─────────────────────

    @Test
    fun `person cache keys keep English legacy and partition other languages`() {
        assertEquals("550", personPayloadCacheKey(550, language = null))
        assertEquals("550:language=de-DE", personPayloadCacheKey(550, language = "de-DE"))
        assertNotEquals(
            personPayloadCacheKey(550, language = null),
            personPayloadCacheKey(550, language = "fr-FR")
        )
    }

    @Test
    fun `biography fallback respects localized wins and English only fills blank`() {
        val english = person(biography = "English biography")
        val frenchBlank = person(biography = "")
        val frenchBio = person(biography = "Biographie française")

        assertEquals(
            "an empty localized bio borrows English",
            "English biography",
            mergePersonBiographyFallback(frenchBlank, english).biography
        )
        assertEquals(
            "a localized bio always wins",
            "Biographie française",
            mergePersonBiographyFallback(frenchBio, english).biography
        )
        assertEquals(
            "no English bio leaves the localized payload untouched",
            frenchBlank,
            mergePersonBiographyFallback(frenchBlank, null)
        )
        assertEquals(
            "an English profile is unchanged",
            english,
            mergePersonBiographyFallback(english, null)
        )
    }

    @Test
    fun `repository fetches English fallback under its own language cache key`() {
        val repo = read("com/kennyb1201/kbstream/data/tmdb/TmdbRepository.kt")
        assertTrue(repo.contains("val loaded = fetchPersonPayloadForLanguage(personId, language) ?: return null"))
        assertTrue(repo.contains("fetchPersonPayloadForLanguage(personId, language = null)"))
        assertTrue(repo.contains("mergePersonBiographyFallback(loaded, english)"))
        assertTrue(repo.contains("val cacheKey = personPayloadCacheKey(personId, language)"))
    }

    private fun findSourceRoot(): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java/com/kennyb1201/kbstream")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError("main source root not found")
    }
}
