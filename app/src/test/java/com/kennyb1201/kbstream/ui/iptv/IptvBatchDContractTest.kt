package com.kennyb1201.kbstream.ui.iptv

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch D (URL policy + manager bulk honesty, zero new strings): D1 URL policy
 * and auto-fetch fence, D2 bulk single-write + phone Show All scope, D3 manager
 * search/lazy rows, D4 group identity/Ungrouped, D5 group order sync.
 */
class IptvBatchDContractTest {

    private val sourceRoot: File by lazy { findSourceRoot() }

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
    private val policy by lazy { read("com/kennyb1201/kbstream/data/iptv/IptvUrlPolicy.kt") }
    private val parser by lazy { read("com/kennyb1201/kbstream/data/iptv/M3uParser.kt") }
    private val repo by lazy { read("com/kennyb1201/kbstream/data/iptv/IptvRepository.kt") }
    private val http by lazy { read("com/kennyb1201/kbstream/data/iptv/IptvHttpClient.kt") }
    private val logoArt by lazy { read("com/kennyb1201/kbstream/ui/components/LogoArt.kt") }
    private val warmAhead by lazy { read("com/kennyb1201/kbstream/ui/components/ArtWarmAhead.kt") }
    private val gridView by lazy { read("com/kennyb1201/kbstream/ui/iptv/GuideGridView.kt") }
    private val gridRules by lazy { read("com/kennyb1201/kbstream/ui/iptv/GuideGridRules.kt") }
    private val membership by lazy { read("com/kennyb1201/kbstream/ui/iptv/GuideMembershipRules.kt") }
    private val mobileGroups by lazy { read("com/kennyb1201/kbstream/ui/mobile/MobileGuideGroups.kt") }
    private val identity by lazy { read("com/kennyb1201/kbstream/data/iptv/IptvGroupIdentity.kt") }
    private val orderSync by lazy { read("com/kennyb1201/kbstream/data/sync/IptvGroupOrderSync.kt") }
    private val payload by lazy { read("com/kennyb1201/kbstream/data/sync/SyncPrefsPayload.kt") }
    private val strings by lazy { File(sourceRoot, "../res/values/strings.xml").readText() }

    @Test
    fun `D1 URL policy and auto-fetch fence are wired on every fetch path`() {
        assertTrue(policy.contains("enum class Kind"))
        assertTrue(policy.contains("STREAM_SCHEMES"))
        assertTrue(policy.contains("autoFetchUrl("))
        assertTrue(policy.contains("fun isDowngrade("))
        assertTrue(policy.contains("class IptvDowngradeRedirectException"))

        assertTrue(parser.contains("IptvUrlPolicy.allowsStreamUrl(streamUrl)"))
        assertTrue(parser.contains("IptvUrlPolicy::allowsAssetUrl"))
        assertTrue(parser.contains("IptvUrlPolicy::allowsCatchupTemplate"))
        assertTrue(repo.contains("IptvUrlPolicy.allowsStreamUrl"))
        assertTrue(repo.contains("IptvUrlPolicy::allowsAssetUrl"))
        assertTrue(http.contains("followRedirects(false)"))
        assertTrue(http.contains("followSslRedirects(false)"))
        assertTrue(http.contains("IptvUrlPolicy.isDowngrade("))
        assertTrue(http.contains("IptvDowngradeRedirectException"))
        assertTrue(vm.contains("t is IptvDowngradeRedirectException"))
        assertTrue(vm.contains("IptvText.urlDowngradeWarning()"))
        assertTrue(strings.contains("guide_url_downgrade_warning"))

        assertTrue(logoArt.contains("IptvUrlPolicy.autoFetchUrl"))
        assertTrue(logoArt.contains("IptvUrlPolicy.Kind.LOGO"))
        assertTrue(warmAhead.contains("IptvUrlPolicy.allowsAutoFetch"))
        assertTrue(gridView.contains("previewExplicit: Boolean = false"))
        assertTrue(gridView.contains("IptvUrlPolicy.allowsAutoFetch("))
        assertTrue(gridView.contains("IptvUrlPolicy.allowsStreamUrl("))
        assertTrue(tv.contains("previewExplicit = previewChannelOverrideKey != null"))
    }

    @Test
    fun `D2 bulk actions write once and phone Show All leaves channel hides intact`() {
        val tvSaveSet = tv.substringAfter("fun saveSet(key: String, values: Set<String>)")
            .substringBefore("fun withFavoriteFlag")
        assertTrue(
            "TV saveSet has one prefs write",
            tvSaveSet.windowed("guidePreferences.edit()".length)
                .count { it == "guidePreferences.edit()" } == 1
        )
        assertTrue(tvSaveSet.contains("putStringSet(key, values)"))
        assertTrue(tvSaveSet.contains("IptvSelectionSync.metaKey(key)"))
        assertTrue(tvSaveSet.contains("IptvSelectionSync.encodeTimes(times)"))
        assertTrue(
            "TV saveSet enqueues once",
            tvSaveSet.windowed("enqueuePrefs(".length).count { it == "enqueuePrefs(" } == 1
        )

        val phoneSet = mobile.substringAfter("fun setHiddenGroups(next: Set<String>)")
            .substringBefore("fun setFavorites")
        assertTrue(
            "phone hidden groups write once",
            phoneSet.windowed("guidePrefs.edit()".length).count { it == "guidePrefs.edit()" } == 1
        )
        assertTrue(phoneSet.contains("putStringSet(\"hidden_groups\", canonical)"))
        assertTrue(phoneSet.contains("IptvSelectionSync.metaKey(\"hidden_groups\")"))
        assertTrue(phoneSet.contains("IptvGroupIdentity.canonicalSet(next)"))
        assertTrue(
            "phone hidden groups enqueue once",
            phoneSet.windowed("enqueuePrefs(".length).count { it == "enqueuePrefs(" } == 1
        )

        val phoneSetHelper = mobile.substringAfter("fun writePhoneSet(")
            .substringBefore("fun toggleFavorite")
        assertTrue(
            "phone favorites helper writes once",
            phoneSetHelper.windowed("guidePrefs.edit()".length)
                .count { it == "guidePrefs.edit()" } == 1
        )
        assertTrue(phoneSetHelper.contains("IptvSelectionSync.encodeTimes(times)"))
        assertTrue(
            "phone favorites helper enqueues once",
            phoneSetHelper.windowed("enqueuePrefs(".length)
                .count { it == "enqueuePrefs(" } == 1
        )

        val groupsDialog = mobile.substringAfter("if (showGroups) {")
            .substringBefore("if (showHidden) {")
        assertTrue(groupsDialog.contains("setHiddenGroups(emptySet())"))
        assertFalse(groupsDialog.contains("unhideAllChannels"))

        val vmHidden = vm.substringAfter("private fun saveHiddenChannelIds()")
            .substringBefore("private fun buildGuideSourceKey")
        assertTrue(
            "VM hidden-channel save writes once",
            vmHidden.windowed("prefs.edit()".length).count { it == "prefs.edit()" } == 1
        )
        assertTrue(
            "VM hidden-channel save enqueues once",
            vmHidden.windowed("enqueuePrefs(".length).count { it == "enqueuePrefs(" } == 1
        )
    }

    @Test
    fun `D3 manager search and lazy rows exist on both forms`() {
        val tvGroups = tv.substringAfter("private fun HiddenGroupsTab(")
            .substringBefore("private fun HiddenChannelsTab(")
        assertTrue(tvGroups.contains("KBTextField("))
        assertTrue(tvGroups.contains("filterGroupManagerRows("))
        assertTrue(tvGroups.contains("LazyColumn("))
        assertTrue(tvGroups.contains("itemsIndexed(filteredRows"))

        val tvChannels = tv.substringAfter("private fun HiddenChannelsTab(")
            .substringBefore("private fun HiddenManagerRow(")
        assertTrue(tvChannels.contains("KBTextField("))
        assertTrue(tvChannels.contains("filterManagerItems("))
        assertTrue(tvChannels.contains("LazyColumn("))
        assertTrue(tvChannels.contains("filteredItems"))
        val tvRow = tv.substringAfter("private fun HiddenManagerRow(")
        assertTrue(tvRow.contains("maxLines = 2"))

        val mobileGroupsDialog = mobile.substringAfter("private fun MobileGroupsDialog(")
            .substringBefore("private fun MobileConfirmDialog(")
        assertTrue(mobileGroupsDialog.contains("KBTextField("))
        assertTrue(mobileGroupsDialog.contains("filterGroupManagerRows("))
        assertTrue(mobileGroupsDialog.contains("LazyColumn("))
        assertTrue(mobileGroupsDialog.contains("maxLines = 2"))
        assertFalse(mobileGroupsDialog.contains("verticalScroll"))

        val mobileHiddenDialog = mobile.substringAfter("private fun MobileHiddenChannelsDialog(")
        assertTrue(mobileHiddenDialog.contains("KBTextField("))
        assertTrue(mobileHiddenDialog.contains("filterManagerItems("))
        assertTrue(mobileHiddenDialog.contains("LazyColumn("))
        assertTrue(mobileHiddenDialog.contains("maxLines = 2"))
        assertFalse(mobileHiddenDialog.contains("verticalScroll"))
    }

    @Test
    fun `D4 group identity and Ungrouped are wired across TV phone and sync`() {
        assertTrue(identity.contains("fun identity("))
        assertTrue(identity.contains("lowercase(Locale.US)"))
        assertTrue(identity.contains("UNGROUPED_IDENTITY"))
        assertTrue(identity.contains("fun firstSeen("))
        assertTrue(gridRules.contains("GRID_GROUP_UNGROUPED"))
        assertTrue(gridRules.contains("playlistGroupLabelsWithUngrouped("))
        assertTrue(gridRules.contains("IptvGroupIdentity.isPinned("))
        assertTrue(membership.contains("IptvGroupIdentity.identity("))
        assertTrue(mobileGroups.contains("GRID_GROUP_UNGROUPED"))
        assertTrue(mobileGroups.contains("IptvGroupIdentity.identity("))
        listOf("TV" to tv, "phone" to mobile).forEach { (name, src) ->
            assertTrue("$name uses full group universe with Ungrouped",
                src.contains("playlistGroupLabelsWithUngrouped("))
            assertTrue("$name canonicalizes hidden groups",
                src.contains("IptvGroupIdentity.canonicalSet("))
            assertTrue("$name labels Ungrouped through guideGroupDisplayLabel",
                src.contains("ungroupedGroupLabel"))
        }
    }

    @Test
    fun `D5 group order uses per-key sync state and merges before the config gate`() {
        assertTrue(orderSync.contains("fun fromOrder("))
        assertTrue(orderSync.contains("fun applyOrder("))
        assertTrue(orderSync.contains("fun merge("))
        assertTrue(orderSync.contains("removed"))
        listOf("TV" to tv, "phone" to mobile).forEach { (name, src) ->
            assertTrue("$name writes per-group order state",
                src.contains("IptvGroupOrderSync.STATE_KEY"))
            assertTrue("$name builds order state from the full order",
                src.contains("IptvGroupOrderSync.fromOrder("))
            assertTrue("$name listens for synced group order",
                src.contains("IptvGroupOrderSync.STATE_KEY, \"group_order\""))
        }
        assertTrue(payload.contains("IptvGroupOrderSync.readState(guidePrefs)"))
        assertTrue(payload.contains("IptvGroupOrderSync.readState(guidePrefs).newestAt"))
        val apply = payload.substringAfter("private fun applyIptv(")
            .substringBefore("private fun applyWatchedOverrides(")
        val mergeAt = apply.indexOf("IptvGroupOrderSync.merge(localOrderState, remoteOrderState)")
        val gateAt = apply.indexOf("if (!IptvConfigRules.shouldApply")
        assertTrue("apply merges remote order", mergeAt >= 0)
        assertTrue("apply merges before the config gate", gateAt >= 0 && mergeAt < gateAt)
        assertTrue(apply.contains("IptvGroupOrderSync.encode(mergedOrderState)"))
        assertTrue(apply.contains("IptvGroupOrderSync.LEGACY_ORDER_KEY, mergedLegacy"))
        assertFalse("apply never replaces a whole remote order blob", apply.contains("payload[\"group_order\"]"))
    }

    @Test
    fun `Batch D zero-string guard holds outside Batch E's landed copy debt`() {
        // guide_group_ungrouped is Batch E's landed copy debt for D4.
        assertFalse(strings.contains("iptv_url_downgrade"))
        assertFalse(strings.contains("iptv_group_identity"))
    }
}
