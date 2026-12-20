package com.kennyb1201.kbstream.ui.detail

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Source pins for Batch B (spec 2026-12-18, Detail tags restore): genre names
 * resolve in the ViewModel/repository, both screens draw resolved tags, and no
 * chip click ever passes a non-positive id to the Tag screen.
 */
class DetailGenreResolverContractTest {

    private fun source(relative: String): String {
        val roots = listOf(
            "src/main/java/com/kennyb1201/kbstream/$relative",
            "app/src/main/java/com/kennyb1201/kbstream/$relative"
        )
        val file = roots.map { File(it) }.firstOrNull { it.isFile }
            ?: error("source missing: $relative")
        return file.readText()
    }

    private val repository = source("data/tmdb/TmdbRepository.kt")
    private val viewModel = source("ui/detail/DetailViewModel.kt")
    private val tv = source("ui/detail/DetailScreen.kt")
    private val phone = source("ui/mobile/DetailScreenMobile.kt")

    @Test
    fun `repository resolution obeys the read park and uses the cached union`() {
        val body = repository.substringAfter("suspend fun resolveDetailGenres(")
            .substringBefore("/**\n     * One page of one rail where a genre is ANDed", missingDelimiterValue = repository)
        assertTrue(body.contains("browseGenreCache"))
        assertTrue(body.contains("tmdbReadParked()"))
        assertTrue(body.contains("DetailGenreResolver.resolveNames("))
        assertTrue(body.indexOf("tmdbReadParked()") < body.indexOf("getBrowseGenres()"))
    }

    @Test
    fun `ViewModel publishes resolved genre tags with generation guarding`() {
        assertTrue(viewModel.contains("val genreTags: StateFlow<List<com.kennyb1201.kbstream.data.tmdb.DetailGenreTag>>"))
        assertTrue(viewModel.contains("tmdbRepository.resolveDetailGenres(detailGenres, metaGenres)"))
        assertTrue(viewModel.contains("if (generation != genreResolveGeneration) return@launch"))
        assertTrue(viewModel.contains("refreshGenreTags(earlyTmdbDetail, _meta.value)"))
        assertTrue(viewModel.contains("refreshGenreTags(filled, _meta.value)"))
    }

    @Test
    fun `genre tags publish synchronously before the bounded vocabulary upgrade`() {
        val body = viewModel.substringAfter("private fun refreshGenreTags(")
            .substringBefore("private fun publishGenreTags(")
        val immediate = body.indexOf("DetailGenreResolver.immediateResolution(")
        val publish = body.indexOf("publishGenreTags(")
        val launch = body.indexOf("viewModelScope.launch {")
        assertTrue("immediate resolution exists", immediate >= 0)
        assertTrue("synchronous publish follows immediate resolution", publish > immediate)
        assertTrue("the async vocabulary upgrade runs after the immediate paint", launch > publish)
        assertTrue("positive TMDB ids skip the upgrade", body.contains("positiveTags(detailGenres) != null"))
        assertTrue("the vocabulary wait is bounded", body.contains("withTimeoutOrNull(GENRE_VOCABULARY_TIMEOUT_MS)"))
        assertTrue(
            "a later refresh cannot downgrade the painted chips",
            viewModel.contains("DetailGenreResolver.monotonicPublish(current, _genreSource.value, candidate)")
        )
        assertTrue(viewModel.contains("detailGenres = lastGenreDetailCount"))
        assertTrue(viewModel.contains("metaGenres = lastGenreMetaCount"))
    }

    @Test
    fun `cached genre-less full rows repair once through the force-refresh path`() {
        val vm = viewModel
        assertTrue(vm.contains("DetailGenreRepairRules.qualifies("))
        assertTrue(vm.contains("DetailGenreRepairRules.key(normalizedType, detail.id, routeId)"))
        assertTrue(vm.contains("DetailGenreRepairAttempts.claim(key)"))
        assertTrue(vm.contains("forceRefresh = true"))
        assertTrue(vm.contains("if (generation != detailRepairGeneration || imdbId != routeId) return@launch"))
        assertTrue(vm.contains("_tmdbDetail.value = repaired"))
        assertTrue(vm.contains("refreshGenreTags(repaired, _meta.value)"))
        val repair = vm.substringAfter("private fun maybeRepairCachedGenres(")
            .substringBefore("private fun recordDetailTagsDiagnostics()")
        assertTrue(
            "parked guard runs before the attempt is claimed",
            repair.indexOf("parked = tmdbReadParked()") < repair.indexOf("DetailGenreRepairAttempts.claim(key)")
        )
        assertTrue(
            "the attempt is claimed before the fetch launches",
            repair.indexOf("DetailGenreRepairAttempts.claim(key)") < repair.indexOf("viewModelScope.launch {")
        )
        assertTrue(
            "the projection bypasses the cached row on a forced refresh",
            repository.contains("val cached = if (forceRefresh) {")
        )
    }

    @Test
    fun `TV uses resolved tags and deletes the plain comma fallback`() {
        assertTrue(tv.contains("val genreChips by viewModel.genreTags.collectAsStateWithLifecycle()"))
        assertTrue(tv.contains("hasGenreRow = genreChips.any { it.navigable }"))
        assertTrue(tv.contains("if (activeTab == DetailTab.DETAILS && genreChips.isNotEmpty()) {"))
        assertTrue(tv.contains("GenreChipUnresolved("))
        assertFalse("no comma-joined genre caption may remain", tv.contains("it.joinToString(\", \")"))
    }

    @Test
    fun `TV genre and keyword clicks never navigate non-positive ids`() {
        val genreAt = tv.indexOf("onNavigateTag(\n                                                        genre.id,")
        assertTrue(genreAt > 0)
        assertTrue(tv.substring(genreAt - 160, genreAt).contains("if (genre.id > 0)"))
        val keywordAt = tv.indexOf("if (kw.id > 0)")
        assertTrue(keywordAt > 0)
        assertTrue(tv.substring(keywordAt, keywordAt + 220).contains("onNavigateTag("))
    }

    @Test
    fun `phone uses resolved tags and guards non-positive ids`() {
        assertTrue(phone.contains("val genreChips by viewModel.genreTags.collectAsStateWithLifecycle()"))
        assertTrue(phone.contains("genreChips,"))
        assertTrue(phone.contains("if (genre.id > 0)"))
        assertTrue(phone.contains("onClick = if (genre.navigable)"))
        assertTrue(phone.contains("if (keyword.id > 0)"))
    }

    @Test
    fun `network and production twins never navigate non-positive ids`() {
        val tvNorm = tv.replace(Regex("\\s+"), " ")
        assertTrue(
            tvNorm.contains(
                "if (n.id > 0) { rememberReturnTarget( NETWORK_ROW_KEY, chipKey, networkIndex ) " +
                    "onNavigateStudio( n.id, n.name, true ) }"
            )
        )
        assertTrue(
            tvNorm.contains(
                "if (c.id > 0) { rememberReturnTarget( PRODUCTION_ROW_KEY, chipKey, companyIndex ) " +
                    "onNavigateStudio( c.id, c.name, false ) }"
            )
        )
        assertTrue(phone.contains("if (network.id > 0) {"))
        assertTrue(phone.contains("if (company.id > 0) {"))
    }

    @Test
    fun `unresolved chips are not clickable on either form factor`() {
        assertTrue(tv.contains("GenreChipUnresolved("))
        assertTrue(phone.contains("semanticsLabel = if (genre.navigable)"))
        assertTrue(phone.contains("\"Genre ${'$'}{genre.name}\""))
    }
}
