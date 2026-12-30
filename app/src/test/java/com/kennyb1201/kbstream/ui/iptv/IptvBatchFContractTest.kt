package com.kennyb1201.kbstream.ui.iptv

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch F (favorites, recents, numbering, logos, overrides — zero new strings):
 * F1 favorites manager, F2 recents truth, F3 hide wins, F4 one numbering scope,
 * F5 logo parity, F6 channel overrides.
 */
class IptvBatchFContractTest {

    private val sourceRoot: File by lazy { findSourceRoot() }
    private val resRoot: File by lazy { File(sourceRoot, "../res").canonicalFile }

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
        throw AssertionError("main source root not found")
    }

    private fun read(relative: String): String =
        File(sourceRoot, relative).also {
            assertTrue("source missing: $it", it.isFile)
        }.readText()

    private val tv by lazy { read("com/kennyb1201/kbstream/ui/iptv/GuideScreen.kt") }
    private val mobile by lazy { read("com/kennyb1201/kbstream/ui/mobile/GuideScreenMobile.kt") }
    private val vm by lazy { read("com/kennyb1201/kbstream/ui/iptv/IptvViewModel.kt") }
    private val player by lazy { read("com/kennyb1201/kbstream/ui/player/NativePlayerActivity.kt") }
    private val registry by lazy { read("com/kennyb1201/kbstream/data/iptv/LiveChannelZapRegistry.kt") }
    private val parser by lazy { read("com/kennyb1201/kbstream/data/iptv/M3uParser.kt") }
    private val grid by lazy { read("com/kennyb1201/kbstream/ui/iptv/GuideGridView.kt") }
    private val gridMobile by lazy { read("com/kennyb1201/kbstream/ui/mobile/GuideGridMobileView.kt") }
    private val gridRules by lazy { read("com/kennyb1201/kbstream/ui/iptv/GuideGridRules.kt") }
    private val mobileGroups by lazy { read("com/kennyb1201/kbstream/ui/mobile/MobileGuideGroups.kt") }
    private val guideStore by lazy { read("com/kennyb1201/kbstream/data/iptv/GuideSelectionStore.kt") }
    private val overrides by lazy { read("com/kennyb1201/kbstream/data/iptv/ChannelOverrides.kt") }
    private val logos by lazy { read("com/kennyb1201/kbstream/data/iptv/ChannelLogos.kt") }
    private val orderedSync by lazy { read("com/kennyb1201/kbstream/data/sync/IptvOrderedSync.kt") }
    private val overrideSync by lazy { read("com/kennyb1201/kbstream/data/sync/IptvChannelOverrideSync.kt") }
    private val payload by lazy { read("com/kennyb1201/kbstream/data/sync/SyncPrefsPayload.kt") }
    private val numberEntry by lazy { read("com/kennyb1201/kbstream/data/iptv/ChannelNumberEntry.kt") }

    @Test
    fun `F1 favorites manager reviews reorders removes clears and syncs per profile`() {
        assertTrue(tv.contains("private fun FavoritesManagerDialog("))
        assertTrue(mobile.contains("private fun MobileFavoritesManagerDialog("))
        assertTrue(tv.contains("guide_favorites_manager"))
        assertTrue(mobile.contains("guide_favorites_manager"))
        assertTrue(tv.contains("guide_favorites_manager_blurb"))
        assertTrue(mobile.contains("guide_favorites_manager_blurb"))

        // Manager doors in both setup forms.
        assertTrue(tv.contains("onManageFavorites"))
        assertTrue(mobile.contains("onManageFavorites"))

        // Manual reorder + remove-one + confirm/undo clear-all.
        assertTrue(tv.contains("GuideSelectionStore.orderedFavorites("))
        assertTrue(tv.contains("GuideSelectionStore.moveFavorite("))
        assertTrue(tv.contains("guide_favorite_move_up"))
        assertTrue(tv.contains("guide_favorite_move_down"))
        assertTrue(tv.contains("guide_remove_from_favorites_2"))
        assertTrue(tv.contains("guide_favorites_clear_all"))
        assertTrue(tv.contains("GuideCollectionUndo.Favorites"))
        assertTrue(tv.contains("undoCollection()"))
        assertTrue(mobile.contains("guide_favorites_clear_all"))
        assertTrue(mobile.contains("guide_remove_from_favorites_2"))
        assertTrue(mobile.contains("PhoneCollectionUndo.Favorites"))
        assertTrue(mobile.contains("undoPhoneCollection()"))
        assertTrue(mobile.contains("guide_favorites_clear_title"))

        // Order persists + syncs through the shared per-profile ordered state.
        assertTrue(guideStore.contains("fun writeFavoriteOrder("))
        assertTrue(guideStore.contains("IptvOrderedSync.FAVORITE_ORDER_STATE_KEY"))
        assertTrue(payload.contains("FAVORITE_ORDER_STATE_KEY"))
        assertTrue(payload.contains("mergeOrderedState("))
        assertTrue(tv.contains("saveFavoriteOrder("))
        assertTrue(mobile.contains("GuideSelectionStore.writeFavoriteOrder("))

        // Phone rows paint favorite stars.
        assertTrue(mobile.contains("isFavorite = item.channelKey() in favorites"))
        assertTrue(mobile.contains("MobileGuideChannelRow("))

        // Manual favorite order drives the Favorites group on both forms.
        assertTrue(gridRules.contains("favoriteOrder: List<String> = emptyList()"))
        assertTrue(mobileGroups.contains("favoriteOrder: List<String> = emptyList()"))
    }

    @Test
    fun `F2 every tune records and recents sync with review remove and clear`() {
        // Player records both an initial live bind and every tune (zap, number,
        // recall, Sports / reminder launch all land in tuneToChannel).
        assertTrue(player.contains("private fun recordRecentTune("))
        assertTrue(player.contains("recordRecentTune(channel.channelId)"))
        assertTrue(player.contains("recordRecentTune(parentId)"))
        assertTrue(player.contains("GuideSelectionStore.recordRecent("))
        assertTrue(guideStore.contains("fun nextRecents("))
        assertTrue(guideStore.contains("fun saveRecents("))

        // Guide surfaces record through the shared store too.
        assertTrue(tv.contains("GuideSelectionStore.recents("))
        assertTrue(tv.contains("GuideSelectionStore.nextRecents("))
        assertTrue(tv.contains("saveRecents("))
        assertTrue(mobile.contains("GuideSelectionStore.recents("))
        assertTrue(mobile.contains("recordPhoneRecent("))
        assertTrue(mobile.contains("savePhoneRecents("))

        // Manager review / remove-one / clear-all, confirm + undo.
        assertTrue(tv.contains("private fun RecentsManagerDialog("))
        assertTrue(mobile.contains("private fun MobileRecentsManagerDialog("))
        assertTrue(tv.contains("guide_recents_manager"))
        assertTrue(mobile.contains("guide_recents_manager"))
        assertTrue(tv.contains("guide_recents_remove"))
        assertTrue(mobile.contains("guide_recents_remove"))
        assertTrue(tv.contains("guide_recents_clear_all"))
        assertTrue(mobile.contains("guide_recents_clear_all"))
        assertTrue(tv.contains("GuideCollectionUndo.Recents"))
        assertTrue(mobile.contains("PhoneCollectionUndo.Recents"))

        // Recents order syncs per profile before the config gate.
        assertTrue(guideStore.contains("IptvOrderedSync.RECENT_ORDER_STATE_KEY"))
        assertTrue(payload.contains("RECENT_ORDER_STATE_KEY"))
        assertTrue(orderedSync.contains("fun merge("))
        assertTrue(orderedSync.contains("fun applyOrder("))
    }

    @Test
    fun `F3 hide wins over favorites and recents while state is kept`() {
        // Both forms derive manager rows and groups from the visible lineup.
        assertTrue(tv.contains("val playlistItemsByKey = remember(unhiddenChannels)"))
        assertTrue(tv.contains("recentChannelKeys.mapNotNull(playlistItemsByKey::get)"))
        assertTrue(mobile.contains("unhiddenChannels.filter { it.channelKey() in favorites }"))
        assertTrue(mobile.contains("recentKeys.filter { it in available }"))
        assertTrue(mobile.contains("val unhiddenChannels = remember(visibleChannels, hiddenGroups)"))
        // Favorites set / recents list are kept when hiding: prune only removes
        // keys the playlist no longer carries.
        assertTrue(tv.contains("GuideMembershipRules.pruneList(recentChannelKeys, validKeys)"))
        assertTrue(mobile.contains("GuideMembershipRules.pruneList(recentKeys, validKeys)"))
    }

    @Test
    fun `F4 one numbering scope covers guide and player with fallback and dots`() {
        assertTrue(numberEntry.contains("fun target("))
        assertTrue(numberEntry.contains("fun couldMatch("))
        assertTrue(numberEntry.contains("fun displayNumber("))
        assertTrue(numberEntry.contains("fun paintedNumbers("))
        assertTrue(numberEntry.contains("fun duplicateNumbers("))
        assertTrue(numberEntry.contains("fun pushChar("))
        assertTrue(numberEntry.contains("fun isDotKey("))
        assertTrue(numberEntry.contains("const val MAX_CHARS"))

        // Player: dot keys, pushChar, whole-lineup tune, painted numbers.
        assertTrue(player.contains("ChannelNumberEntry.pushChar("))
        assertTrue(player.contains("ChannelNumberEntry.isDotKey("))
        assertTrue(player.contains("LiveChannelZapRegistry.resolveNumberForTune(entry)"))
        assertTrue(registry.contains("fun resolveNumberForTune("))
        assertTrue(registry.contains("fun channelForNumber("))
        assertTrue(registry.contains("ChannelNumberEntry.target(numberChannelsNumbers, entry)"))
        assertTrue(registry.contains("numberLineup"))

        // Guide: digits search the full unhidden lineup, not the browsed group.
        assertTrue(tv.contains("val digitChnos = unhiddenChannels.map { item -> item.channel.tvgChno }"))
        assertTrue(tv.contains(".target(digitChnos, digitEntry)"))
        assertTrue(mobile.contains("unhiddenChannels.filter { item ->"))
        assertTrue(mobile.contains("item.channel.tvgChno?.trim() == q"))

        // Unnumbered channels get a painted fallback number.
        assertTrue(overrides.contains("ChannelNumberEntry.displayNumber(null, index)"))
        assertTrue(vm.contains("applyToPlaylist("))

        // Duplicate disclosure in the manager, both forms.
        assertTrue(tv.contains("ChannelNumberEntry.duplicateNumbers("))
        assertTrue(mobile.contains("ChannelNumberEntry.duplicateNumbers("))
        assertTrue(tv.contains("guide_number_duplicate_disclosure"))
        assertTrue(mobile.contains("guide_number_duplicate_disclosure"))
        assertTrue(tv.contains("guide_override_duplicate_number"))
        assertTrue(mobile.contains("guide_override_duplicate_number"))
    }

    @Test
    fun `F5 logo parity shares initials EPG fallback relative URLs and managers paint logo plus number`() {
        assertTrue(logos.contains("fun initials("))
        assertTrue(logos.contains("fun resolveUrl("))
        assertTrue(logos.contains("fun bestLogoUrl("))
        assertTrue(parser.contains("ChannelLogos.resolveUrl(raw, sourceUrl)"))

        // Broken logo -> initials plate; EPG icon fallback; D1 auto-fetch fence.
        listOf("TV" to tv, "phone" to mobile, "TV grid" to grid, "phone grid" to gridMobile).forEach { (name, src) ->
            assertTrue("$name uses shared initials", src.contains("ChannelLogos.initials("))
            assertTrue("$name uses EPG-icon fallback", src.contains("ChannelLogos.bestLogoUrl("))
            assertTrue("$name handles broken logo", src.contains("onError = {"))
            assertTrue("$name keeps auto-fetch fence", src.contains("IptvUrlPolicy"))
        }
        val tvPlate = tv.substringAfter("private fun ChannelLogoPlate(").substringBefore("private fun GuideDetailPanel(")
        assertTrue(tvPlate.contains("IptvUrlPolicy.autoFetchUrl("))
        assertTrue(tvPlate.contains("failedUrl"))
        val mobileLogo = mobile.substringAfter("private fun MobileChannelLogo(")
            .substringBefore("private fun MobileListHeading(")
        assertTrue(mobileLogo.contains("IptvUrlPolicy.autoFetchUrl("))
        assertTrue(mobileLogo.contains("failedUrl"))

        // Manager rows paint logo + number (hidden managers and F managers).
        assertTrue(tv.contains("leading = { ChannelLogo(item = item, modifier = Modifier.size(36.dp)) }"))
        assertTrue(tv.contains("ChannelNumberEntry.displayNumber("))
        assertTrue(mobile.contains("MobileChannelLogo("))
        assertTrue(mobile.contains("ChannelNumberEntry.displayNumber(channel.tvgChno, 0)"))
        assertTrue(mobile.contains("modifier = Modifier.size(36.dp)"))
    }

    @Test
    fun `F6 channel overrides are per profile synced keyed on identity and kids safe`() {
        assertTrue(overrides.contains("data class ChannelOverride("))
        assertTrue(overrides.contains("fun applyToChannels("))
        assertTrue(overrides.contains("fun cleared("))
        assertTrue(overrides.contains("fun moved("))
        assertTrue(overrides.contains("FIELDS_KEY"))
        assertTrue(overrides.contains("ORDER_KEY"))

        // Rewrites keep upstream base for guide matching and apply overrides at
        // the projection layer; guide/grid/player all read the projected lineup.
        assertTrue(vm.contains("val playlist: StateFlow<IptvPlaylist?> = combine(_playlist, _channelOverrides)"))
        assertTrue(vm.contains("applyOverridesForProfile("))
        assertTrue(vm.contains("fun renameChannel("))
        assertTrue(vm.contains("fun setChannelNumberOverride("))
        assertTrue(vm.contains("fun setChannelLogoOverride("))
        assertTrue(vm.contains("fun moveChannelOverride("))
        assertTrue(vm.contains("fun clearChannelOverride("))
        assertTrue(vm.contains("fun clearAllChannelOverrides("))
        assertTrue(vm.contains("publishChannelOverrides("))
        assertTrue(vm.contains("IptvChannelOverrideSync.STATE_KEY"))
        assertTrue(vm.contains("IptvOrderedSync.CHANNEL_ORDER_STATE_KEY"))
        assertTrue(vm.contains("enqueueIptvPrefs()"))

        // Kids: upstream filter first, then only the kid profile's overrides.
        val kidsBlock = vm.substringAfter("private fun applyOverridesForProfile(")
            .substringBefore("// ── F6: channel overrides")
        assertTrue(kidsBlock.contains("KidsLiveTvFilter.keep("))
        assertTrue(kidsBlock.contains("allowedIds"))
        assertTrue(
            "kids filter must run before overrides are applied",
            kidsBlock.indexOf("KidsLiveTvFilter.keep(") < kidsBlock.indexOf("safe.applyToPlaylist(")
        )

        // Managers + sync wiring.
        assertTrue(tv.contains("private fun ChannelOverridesManagerDialog("))
        assertTrue(mobile.contains("private fun MobileChannelOverridesManagerDialog("))
        assertTrue(tv.contains("guide_overrides_title"))
        assertTrue(mobile.contains("guide_overrides_title"))
        assertTrue(tv.contains("guide_override_rename"))
        assertTrue(mobile.contains("guide_override_rename"))
        assertTrue(tv.contains("guide_override_renumber"))
        assertTrue(mobile.contains("guide_override_renumber"))
        assertTrue(tv.contains("guide_override_logo"))
        assertTrue(mobile.contains("guide_override_logo"))
        assertTrue(tv.contains("guide_override_clear_all"))
        assertTrue(mobile.contains("guide_override_clear_all"))
        assertTrue(overrideSync.contains("fun fromMap("))
        assertTrue(overrideSync.contains("fun merge("))
        assertTrue(overrideSync.contains("fun toMap("))
        assertTrue(payload.contains("CHANNEL_ORDER_STATE_KEY"))
        assertTrue(payload.contains("IptvChannelOverrideSync.STATE_KEY"))
        assertTrue(payload.contains("IptvChannelOverrideSync.merge("))

        // Override/reorder merges happen before the config gate.
        val applyIptv = payload.substringAfter("private fun applyIptv(")
        val configGate = applyIptv.indexOf("IptvConfigRules.shouldApply(")
        val overrideMerge = applyIptv.indexOf("IptvChannelOverrideSync.merge(")
        val favoriteMerge = applyIptv.indexOf("IptvOrderedSync.FAVORITE_ORDER_STATE_KEY")
        val recentMerge = applyIptv.indexOf("IptvOrderedSync.RECENT_ORDER_STATE_KEY")
        val channelOrderMerge = applyIptv.indexOf("IptvOrderedSync.CHANNEL_ORDER_STATE_KEY")
        assertTrue(configGate > 0)
        listOf(overrideMerge, favoriteMerge, recentMerge, channelOrderMerge).forEach { at ->
            assertTrue("merge must precede the config gate", at in 1 until configGate)
        }
    }

    @Test
    fun `F adds zero strings and reuses only landed Batch E copy keys`() {
        val locales = listOf("values", "values-es", "values-de", "values-ja")
        val counts = locales.associateWith { locale ->
            val text = File(resRoot, "$locale/strings.xml").readText()
            Regex("<string name=\"").findAll(text).count() to
                Regex("<plurals name=\"").findAll(text).count()
        }
        assertEquals("locales must keep identical string/plural counts", 1, counts.values.toSet().size)
        assertTrue("French lands with Batch F (values-fr)", File(resRoot, "values-fr/strings.xml").isFile)

        val fCopy = listOf(
            "guide_favorites_manager", "guide_favorites_manager_blurb",
            "guide_favorites_count", "guide_favorites_empty",
            "guide_favorites_clear_all", "guide_favorites_clear_title",
            "guide_favorites_clear_body", "guide_favorite_move_up",
            "guide_favorite_move_down", "guide_remove_from_favorites_2",
            "guide_recents_manager", "guide_recents_manager_blurb",
            "guide_recents_count", "guide_recents_empty",
            "guide_recents_clear_all", "guide_recents_clear_title",
            "guide_recents_clear_body", "guide_recents_remove",
            "guide_overrides_title", "guide_overrides_blurb",
            "guide_override_rename", "guide_override_rename_hint",
            "guide_override_renumber", "guide_override_renumber_hint",
            "guide_override_number_invalid", "guide_override_logo",
            "guide_override_logo_hint", "guide_override_logo_invalid",
            "guide_override_clear", "guide_override_clear_title",
            "guide_override_clear_body", "guide_override_clear_all",
            "guide_override_clear_all_title", "guide_override_clear_all_body",
            "guide_override_duplicate_number", "guide_override_move_up",
            "guide_override_move_down", "guide_number_duplicate_disclosure",
            "guide_number_unassigned", "guide_search_channels"
        )
        locales.forEach { locale ->
            val text = File(resRoot, "$locale/strings.xml").readText()
            fCopy.forEach { key ->
                val count = Regex("<string name=\"" + Regex.escape(key) + "\">").findAll(text).count()
                assertEquals("$locale must have exactly one $key", 1, count)
            }
        }
    }
}
