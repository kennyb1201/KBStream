package com.kennyb1201.kbstream.ui

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Contract pins for the missed-modernize layer (batches K–R). */
class UiUniformityMissedLayerContractTest {

    private val mainRoot: File by lazy {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) return@lazy candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError("main source root not found")
    }

    private fun src(path: String): String {
        val file = File(mainRoot, path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    @Test
    fun `K destructive rows keep danger colour when focused`() {
        val tv = src("com/kennyb1201/kbstream/ui/components/PosterContextMenu.kt")
        assertTrue(tv.contains("focusedContentColor = if (isDestructive) KBDanger else KBTextHi"))
        assertTrue(tv.contains("BorderStroke(2.dp, KBDanger)"))
        assertTrue(tv.contains("KBDanger.copy(alpha = 0.18f)"))
        val player = src("com/kennyb1201/kbstream/ui/player/PickerEpisodeMenu.kt")
        assertTrue(player.contains("picker_item_danger_bg"))
        assertTrue(player.contains("R.color.kb_danger"))
        assertTrue(
            src("com/kennyb1201/kbstream/ui/components/TitleRatingDialog.kt")
                .contains("if (isDestructive) KBDanger else KBTextHi")
        )
    }

    @Test
    fun `K2 picker exposes selected state and rating uses KBVoid`() {
        val picker = src("com/kennyb1201/kbstream/ui/components/LibraryPicker.kt")
        assertTrue(picker.contains("selected: Boolean = false"))
        assertTrue(picker.contains("selected = createSource == source"))
        assertTrue(picker.contains("KBAccent.copy(alpha = 0.18f)"))
        assertTrue(picker.contains("KBAccent.copy(alpha = 0.35f)"))
        val rating = src("com/kennyb1201/kbstream/ui/components/TitleRatingDialog.kt")
        assertTrue(rating.contains("if (selected) KBVoid else KBTextHi"))
        assertFalse(rating.contains("Color.Black"))
    }

    @Test
    fun `K3 disabled stepper rows render non-focusable boxes`() {
        val end = src("com/kennyb1201/kbstream/ui/settings/EndPanelPointRow.kt")
        assertTrue(end.contains("if (enabled && selected > AppPreferences.MIN_END_PANEL_POINT_TENTHS)"))
        assertTrue(end.contains("if (enabled && selected < AppPreferences.MAX_END_PANEL_POINT_TENTHS)"))
        assertTrue(end.contains("chip(\"-0.5\", false)"))
        val hero = src("com/kennyb1201/kbstream/ui/settings/HeroTrailerDelayRow.kt")
        assertTrue(hero.contains("if (enabled) {"))
    }

    @Test
    fun `K4 dead update channel is not registered`() {
        val notifications = src("com/kennyb1201/kbstream/data/notifications/NotificationCenter.kt")
        assertFalse(notifications.contains("CHANNEL_UPDATES"))
        assertFalse(notifications.contains("App updates"))
    }

    @Test
    fun `L shared sheet tokens and rows are in place`() {
        val touchDialog = src("com/kennyb1201/kbstream/ui/components/touch/TouchDialog.kt")
        assertTrue(
            "the sheet alias points at the theme scale token",
            touchDialog.contains("val KBSheetShape = KBShapeSheet")
        )
        assertTrue(
            "the sheet token is declared once in the theme corner scale",
            src("com/kennyb1201/kbstream/ui/theme/Theme.kt")
                .contains("val KBShapeSheet = RoundedCornerShape(28.dp)")
        )
        assertTrue(touchDialog.contains("fun KBSheetRow("))
        assertTrue(touchDialog.contains("width(48.dp)"))
        assertTrue(touchDialog.contains("height(4.dp)"))
        assertFalse(
            "the inset helper must be gone: padding the M3 sheet container breaks its hit geometry",
            touchDialog.contains("fun Modifier.kbFloatingSheetInset")
        )
        assertTrue("one shared wrapper owns sheet geometry", touchDialog.contains("fun KBModalSheet("))
        assertTrue(
            "menus open fully expanded, never half",
            touchDialog.contains("rememberModalBottomSheetState(skipPartiallyExpanded = true)")
        )
        assertTrue(
            "the M3 container is transparent so the inner plate owns the surface",
            touchDialog.contains("containerColor = Color.Transparent")
        )
        assertTrue(
            "the 12dp inset stays inside the wrapper content, around the plate",
            touchDialog.contains("padding(start = 12.dp, end = 12.dp, bottom = 12.dp)")
        )
        assertTrue(touchDialog.contains("shape = RectangleShape"))
        assertTrue(touchDialog.contains("dragHandle = null"))
        listOf(
            "com/kennyb1201/kbstream/ui/components/touch/TouchContextMenu.kt",
            "com/kennyb1201/kbstream/ui/mobile/GuideScreenMobile.kt",
            "com/kennyb1201/kbstream/ui/mobile/AddonsScreenMobile.kt"
        ).forEach { path ->
            val text = src(path)
            assertTrue("$path must use the shared sheet wrapper", text.contains("KBModalSheet("))
            assertFalse("$path must not apply inset padding to a sheet", text.contains("kbFloatingSheetInset"))
            assertFalse("$path must not host its own M3 sheet", text.contains("ModalBottomSheet("))
        }
        val sheetUsers = listOf(
            "com/kennyb1201/kbstream/ui/components/touch/TouchContextMenu.kt",
            "com/kennyb1201/kbstream/ui/mobile/AddonsScreenMobile.kt"
        )
        sheetUsers.forEach { path ->
            assertFalse("$path must not use verticalScroll inside a sheet", src(path).contains("verticalScroll"))
        }
        val hardCodedInset = mainRoot.walkTopDown()
            .filter { it.isFile && it.extension == "kt" && it.readText().contains("kbFloatingSheetInset") }
            .map { it.relativeTo(mainRoot).path }
            .toList()
        assertTrue("kbFloatingSheetInset must be gone from all main source: $hardCodedInset", hardCodedInset.isEmpty())
        val menu = src("com/kennyb1201/kbstream/ui/components/PosterContextMenu.kt")
        assertTrue(menu.contains("val trailing: String? = null,"))
        assertTrue(menu.contains("val selected: Boolean = false,"))
        assertTrue(menu.contains("val submenu: Boolean = false,"))
    }

    @Test
    fun `M status plate and spinner tokens are wired`() {
        val status = src("com/kennyb1201/kbstream/ui/components/KBStatusMessage.kt")
        assertTrue(status.contains("KBSurfaceRaised.copy(alpha = 0.82f)"))
        assertTrue(status.contains("KBSpinner("))
        assertTrue(status.contains("KB_STATUS_ICON_ERROR = \"error\""))
        assertFalse(status.contains("🔍"))
        assertFalse(status.contains("⚠\uFE0F"))
        assertTrue(src("com/kennyb1201/kbstream/ui/components/KBSpinner.kt").contains("fun KBSpinner("))
        val skeleton = src("com/kennyb1201/kbstream/ui/components/KBSkeleton.kt")
        assertTrue(skeleton.contains("KBTextLo.copy(alpha = 0.18f)"))
        assertTrue(skeleton.contains("KBShapePill"))
    }

    @Test
    fun `N tokens exist and sports toggles use KBSwitch`() {
        listOf("KBChoiceChip.kt", "KBBadgePill.kt", "KBSwitch.kt").forEach { name ->
            assertTrue(
                src("com/kennyb1201/kbstream/ui/components/$name").isNotBlank()
            )
        }
        val tv = src("com/kennyb1201/kbstream/ui/sports/SportsHubScreen.kt")
        assertTrue(tv.contains("components.KBSwitch("))
        assertFalse(tv.contains("if (checked) \"ON\" else \"OFF\""))
        val mobile = src("com/kennyb1201/kbstream/ui/mobile/SportsHubScreenMobile.kt")
        assertTrue(mobile.contains("components.KBSwitch("))
    }

    @Test
    fun `R1 notifications carry accent colour and a watch action`() {
        val notifications = src("com/kennyb1201/kbstream/data/notifications/NotificationCenter.kt")
        assertTrue(notifications.contains("setColor(ContextCompat.getColor(context, R.color.kb_accent))"))
        assertTrue(notifications.contains("addAction(R.drawable.ic_notification, \"Watch\""))
        assertTrue(notifications.contains("NotificationCompat.BigPictureStyle()"))
        assertTrue(notifications.contains("setGroupSummary(true)"))
        val main = src("com/kennyb1201/kbstream/MainActivity.kt")
        assertTrue(main.contains("private fun NotificationRationaleDialog("))
        assertTrue(main.contains("notificationRationale = true"))
        val banner = src("com/kennyb1201/kbstream/ui/addons/AddonsComponents.kt")
        assertTrue(banner.contains("shape = com.kennyb1201.kbstream.ui.theme.KBShapePill"))
    }

    @Test
    fun `P fields expose error caption and touch paste is an icon capsule`() {
        val tv = src("com/kennyb1201/kbstream/ui/components/KBTextField.kt")
        assertTrue(tv.contains("isError: Boolean = false"))
        assertTrue(tv.contains("errorText: String? = null"))
        assertTrue(tv.contains("color = KBDanger"))
        val touch = src("com/kennyb1201/kbstream/ui/components/touch/TouchTextField.kt")
        assertTrue(touch.contains("isError: Boolean = false"))
        assertTrue(touch.contains("supportingText = errorText"))
        assertTrue(touch.contains("Icons.Filled.ContentPaste"))
        assertFalse(touch.contains("label = \"PASTE\""))
    }

    @Test
    fun `Q onboarding avatar folder and update dialog use shared tokens`() {
        val onboarding = src("com/kennyb1201/kbstream/ui/onboarding/OnboardingScreen.kt")
        assertTrue(onboarding.contains("Icons.Filled.PlayArrow"))
        assertTrue(onboarding.contains("CircleShape"))
        val avatar = src("com/kennyb1201/kbstream/ui/components/touch/ProfileAvatar.kt")
        assertTrue(avatar.contains("fun KBProfileAvatar("))
        val picker = src("com/kennyb1201/kbstream/ui/mobile/ProfilePickerScreenMobile.kt")
        assertTrue(picker.contains("KBProfileAvatar("))
        val folder = src("com/kennyb1201/kbstream/ui/mobile/KBFolderScreenMobile.kt")
        assertTrue(folder.contains("KBBadgePill("))
        val main = src("com/kennyb1201/kbstream/MainActivity.kt")
        assertTrue(main.contains("KBBadgePill("))
        assertTrue(main.contains("background(KBSurfaceRaised.copy(alpha = 0.82f), KBShapeRow)"))
    }

    @Test
    fun `O addons manager and guide panels use raised pills and switches`() {
        val addons = src("com/kennyb1201/kbstream/ui/mobile/AddonsScreenMobile.kt")
        assertTrue(addons.contains("KBBadgePill("))
        assertTrue(addons.contains("KBSwitch("))
        val manager = src("com/kennyb1201/kbstream/ui/addons/AddonsHomeManagerDialog.kt")
        assertTrue(manager.contains("KBSurfaceRaised.copy(alpha = 0.82f)"))
        assertTrue(manager.contains("KBShapeRow"))
        val guide = src("com/kennyb1201/kbstream/ui/iptv/GuideScreen.kt")
        assertTrue(guide.contains("shape = KBShapePill"))
        val guideMobile = src("com/kennyb1201/kbstream/ui/mobile/GuideScreenMobile.kt")
        assertTrue(guideMobile.contains("KBSurfaceRaised.copy(alpha = 0.82f)"))
    }

    @Test
    fun `R2 phone screens draw the floating scrollbar`() {
        val scrollbar = src("com/kennyb1201/kbstream/ui/components/touch/MobileScrollbar.kt")
        assertTrue(scrollbar.contains("fun Modifier.mobileScrollbar("))
        assertTrue(scrollbar.contains("state: LazyListState"))
        assertTrue(scrollbar.contains("state: LazyGridState"))
        assertTrue(scrollbar.contains("state: ScrollState"))
        listOf(
            "HomeScreenMobile.kt",
            "DetailScreenMobile.kt",
            "SettingsScreenMobile.kt",
            "LibraryScreenMobile.kt",
            "SearchScreenMobile.kt",
            "DownloadsScreenMobile.kt",
            "AddonsScreenMobile.kt",
            "GuideScreenMobile.kt",
            "SportsHubScreenMobile.kt",
            "StatsScreenMobile.kt",
            "StreamsScreenMobile.kt",
            "ProfileEditScreenMobile.kt",
            "OnboardingScreenMobile.kt"
        ).forEach { name ->
            assertTrue(
                "$name must draw the floating scrollbar",
                src("com/kennyb1201/kbstream/ui/mobile/$name").contains(".mobileScrollbar(")
            )
        }
    }

    @Test
    fun `L TV menu rows always resolve an icon disc`() {
        val menu = src("com/kennyb1201/kbstream/ui/components/PosterContextMenu.kt")
        assertTrue(menu.contains("val resolvedIcon = icon ?: defaultActionIcon(label)"))
        assertTrue(menu.contains("private fun defaultActionIcon(label: String)"))
        assertTrue(menu.contains("Icons.Filled.PlayArrow"))
    }

    @Test
    fun `N phone chips use pill corners`() {
        listOf(
            "SearchScreenMobile.kt",
            "HomeManagerDialogMobile.kt",
            "SportsHubScreenMobile.kt",
            "SettingsScreenMobile.kt",
            "StatsScreenMobile.kt",
            "DetailScreenMobile.kt",
            "HomeScreenMobile.kt",
            "GuideGridMobileView.kt"
        ).forEach { name ->
            val text = src("com/kennyb1201/kbstream/ui/mobile/$name")
            assertFalse("$name still uses KBShapeChip", text.contains("KBShapeChip"))
            assertTrue("$name must use KBShapePill", text.contains("KBShapePill"))
        }
    }
}
