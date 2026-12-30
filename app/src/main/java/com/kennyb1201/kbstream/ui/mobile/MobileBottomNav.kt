package com.kennyb1201.kbstream.ui.mobile

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntOffsetAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home as HomeFilled
import androidx.compose.material.icons.filled.LiveTv as LiveTvFilled
import androidx.compose.material.icons.filled.Search as SearchFilled
import androidx.compose.material.icons.filled.Settings as SettingsFilled
import androidx.compose.material.icons.filled.VideoLibrary as VideoLibraryFilled
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.Screen
import com.kennyb1201.kbstream.data.sync.ProfileManager
import com.kennyb1201.kbstream.ui.components.KB_EASE
import com.kennyb1201.kbstream.ui.components.KB_PRESS_SPRING
import com.kennyb1201.kbstream.ui.components.rememberMotionMs
import com.kennyb1201.kbstream.ui.components.rememberReducedMotion
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBAccentText
import com.kennyb1201.kbstream.ui.theme.KBShapePill
import com.kennyb1201.kbstream.ui.theme.KBSurface
import com.kennyb1201.kbstream.ui.theme.KBSurfaceRaised
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import com.kennyb1201.kbstream.ui.theme.KBVoid
import com.kennyb1201.kbstream.ui.theme.MobileTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Bottom content clearance for the five phone top-level screens.
 *
 * 92dp = the 64dp pill + 12dp bottom margin + 16dp breathing room. Every
 * scrollable top-level list uses this one constant so its last row can scroll
 * fully clear of the floating pill. A future mobile snackbar or FAB must add
 * its own height to this clearance rather than sit behind the pill.
 */
val MobileNavClearanceDp = 92.dp

/**
 * The five top-level destinations a phone reaches from its bottom bar.
 *
 * This is the phone's navigation, in the order the bar draws it. Each
 * destination carries its filled selected icon and its outlined unselected
 * icon, so the bar and the expanded-window rail cannot drift apart.
 */
enum class MobileNavDestination(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    Home("Home", Icons.Filled.HomeFilled, Icons.Outlined.Home),
    Search("Search", Icons.Filled.SearchFilled, Icons.Outlined.Search),
    LiveTv("Live TV", Icons.Filled.LiveTvFilled, Icons.Outlined.LiveTv),
    Library("Library", Icons.Filled.VideoLibraryFilled, Icons.Outlined.VideoLibrary),
    Settings("Settings", Icons.Filled.SettingsFilled, Icons.Outlined.Settings)
}

/**
 * Which bar item is lit for [screen], or null when the bar must not be drawn.
 *
 * The rule is the whole visibility policy in one pure place: only the five
 * top-level destinations carry the bar, and everything else - a Detail page, a
 * browse drill-down, the streams picker, the player, onboarding (which is not a
 * Screen), the connect pages, the profile picker/editor, Stats - is a pushed
 * screen and gets none of it. A bar over a poster grid or under a film is the
 * thing this rule exists to prevent.
 *
 * Because the answer is derived from the screen the shell is drawing, the lit
 * item always matches what is on screen - including after Back, which is the
 * one path a "remember the last selected tab" implementation gets wrong.
 */
internal fun mobileNavSelection(screen: Screen): MobileNavDestination? = when (screen) {
    is Screen.Home -> MobileNavDestination.Home
    is Screen.Search -> MobileNavDestination.Search
    is Screen.Guide -> MobileNavDestination.LiveTv
    is Screen.Library -> MobileNavDestination.Library
    is Screen.Settings -> MobileNavDestination.Settings
    else -> null
}

/**
 * "Take Home back to the top": a one-shot request from the bar's Home item to
 * the Home screen.
 *
 * The bar belongs to the shell and Home's scroll position belongs to
 * `HomeScreenMobile`'s own `LazyListState`, and there are two reasons not to
 * lift that state up instead. Hoisting it to the shell would make Home keep a
 * scroll offset across a trip to Search (today it reopens at the top, which is
 * what the phone screen was built to do), and reaching it would mean growing
 * `HomeScreen` - the TV entry - a parameter only a phone uses. A one-shot
 * request crosses the same gap `HomeRailManagerRequest` already does, so the
 * pattern is the project's.
 */
object MobileHomeTopRequest {

    private val requested = MutableStateFlow(false)

    /** Raised by a re-tap of Home; Home's own effect is what consumes it. */
    val requests: StateFlow<Boolean> = requested.asStateFlow()

    fun request() {
        requested.value = true
    }

    /**
     * True exactly once per request, so a request raised in one Home session
     * cannot scroll a later one - and a re-entry into Home, which already opens
     * at the top, is not a scroll at all.
     */
    fun consume(): Boolean {
        if (!requested.value) return false
        requested.value = false
        return true
    }
}

/**
 * The phone's floating navigation pill.
 *
 * The shell composes this as a bottom-center overlay above the screen, inside
 * the shell's already-padded safe-area box. That box already reserves the
 * navigation-bar inset, so the pill adds only its 12dp bottom margin - no
 * second nav-inset padding is applied here. The pill floats over scrolling
 * content, and the five top-level screens reserve [MobileNavClearanceDp] at the
 * bottom of their lists for it.
 *
 * The surface is a translucent raised capsule with a 1dp border and a soft
 * shadow (not a colored glow). There is no backdrop-blur dependency: the 0.82
 * alpha fill over moving posters is the frosted look at zero per-frame GPU
 * cost, with a 24dp scrim strip above the pill so bright art does not fight
 * the labels. All colors read the live theme tokens, so accent, AMOLED and
 * dynamic-color changes repaint it with the rest of the app.
 */
@Composable
fun MobileBottomNav(
    selected: MobileNavDestination,
    onSelect: (MobileNavDestination) -> Unit,
    onSwitchProfile: () -> Unit,
    modifier: Modifier = Modifier
) {
    MobileTheme {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, bottom = 12.dp)
        ) {
            // Scrim assist: sits directly above/behind the pill's top edge and
            // fades to nothing upward, so bright poster art does not fight the
            // labels. It is part of the overlay, never painted by the screens.
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .offset(y = (-24).dp)
                    .fillMaxWidth()
                    .height(24.dp)
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                KBVoid.copy(alpha = 0f),
                                KBVoid.copy(alpha = 0.35f)
                            )
                        )
                    )
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .shadow(12.dp, KBShapePill)
                    .clip(KBShapePill)
                    .background(KBSurfaceRaised.copy(alpha = 0.82f), KBShapePill)
                    .border(1.dp, KBTextLo.copy(alpha = 0.18f), KBShapePill)
            ) {
                MobileNavPillContent(
                    selected = selected,
                    onSelect = onSelect,
                    onSwitchProfile = onSwitchProfile
                )
            }
        }
    }
}

@Composable
private fun MobileNavPillContent(
    selected: MobileNavDestination,
    onSelect: (MobileNavDestination) -> Unit,
    onSwitchProfile: () -> Unit
) {
    val motionMs = rememberMotionMs(220)
    val density = LocalDensity.current
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .padding(6.dp)
    ) {
        val slotWidth =
            (maxWidth - 48.dp) / MobileNavDestination.entries.size.toFloat()
        val destinationsWidth = maxWidth - 48.dp
        val indicatorOffset by animateIntOffsetAsState(
            targetValue = IntOffset(
                with(density) {
                    (slotWidth * selected.ordinal.toFloat() + 2.dp).roundToPx()
                },
                0
            ),
            animationSpec = tween(motionMs, easing = KB_EASE),
            label = "mobileNavIndicator"
        )
        // One indicator capsule slides between equal item slots. Its y and
        // height fill the inner 52dp row; only its x offset animates.
        Box(
            modifier = Modifier
                .offset { indicatorOffset }
                .width(slotWidth - 4.dp)
                .height(52.dp)
                .background(KBAccent.copy(alpha = 0.18f), KBShapePill)
                .border(1.dp, KBAccent.copy(alpha = 0.35f), KBShapePill)
        )
        Row(
            modifier = Modifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            ) {
                MobileNavDestination.entries.forEach { destination ->
                    MobileNavItem(
                        destination = destination,
                        isSelected = destination == selected,
                        onClick = { onSelect(destination) },
                        motionMs = motionMs,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )
                }
            }
            Box(
                modifier = Modifier
                    .width(48.dp)
                    .fillMaxHeight(),
                contentAlignment = Alignment.Center
            ) {
                MobileProfileButton(onClick = onSwitchProfile)
            }
        }
        // A 1dp hairline separates the avatar door from Settings. It sits over
        // the slot boundary rather than taking width from the five equal slots.
        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .offset(x = destinationsWidth - 1.dp)
                .width(1.dp)
                .height(32.dp)
                .background(KBTextLo.copy(alpha = 0.18f))
        )
    }
}

@Composable
private fun MobileNavItem(
    destination: MobileNavDestination,
    isSelected: Boolean,
    onClick: () -> Unit,
    motionMs: Int,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val reducedMotion = rememberReducedMotion()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed && !reducedMotion) 0.96f else 1f,
        animationSpec = if (reducedMotion) {
            tween(durationMillis = 0)
        } else {
            KB_PRESS_SPRING
        },
        label = "mobileNavPress"
    )
    val contentColor by animateColorAsState(
        targetValue = if (isSelected) KBAccentText else KBTextLo,
        animationSpec = tween(motionMs, easing = KB_EASE),
        label = "mobileNavItemColor"
    )
    Column(
        modifier = modifier
            .clip(KBShapePill)
            .semantics(mergeDescendants = true) {}
            .selectable(
                selected = isSelected,
                role = Role.Tab,
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                onClick = onClick
            )
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center
    ) {
        Crossfade(
            targetState = isSelected,
            animationSpec = tween(motionMs, easing = KB_EASE),
            label = "mobileNavIcon-${destination.name}"
        ) { filled ->
            Icon(
                imageVector = if (filled) {
                    destination.selectedIcon
                } else {
                    destination.unselectedIcon
                },
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(24.dp)
            )
        }
        Text(
            text = destination.label,
            color = contentColor,
            style = androidx.compose.material3.MaterialTheme.typography.labelMedium.copy(
                fontSize = 11.sp,
                lineHeight = 12.sp,
                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                textAlign = TextAlign.Center
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp)
        )
    }
}

/**
 * F2: the same five destinations as a left rail, for an expanded window.
 *
 * Same list, same callbacks, same selected item - [MobileNavDestination.entries]
 * and `onSelect` are what the bar uses, so the two hosts cannot drift apart: a
 * sixth destination would appear on both or on neither. The rail now uses the
 * same filled/outline icon pairing; its geometry and colors otherwise stay.
 * [MainActivity] only composes this where it would compose the bar, so a
 * television and every pushed screen (Detail, a grid, the player) see neither.
 */
@Composable
fun MobileNavRail(
    selected: MobileNavDestination,
    onSelect: (MobileNavDestination) -> Unit,
    onSwitchProfile: () -> Unit,
    modifier: Modifier = Modifier
) {
    MobileTheme {
        Row(modifier = modifier.fillMaxHeight()) {
            Column(
                modifier = Modifier
                    .fillMaxHeight()
                    .width(MobileAdaptiveRules.NAVIGATION_RAIL_WIDTH_DP.dp)
                    .background(KBSurface),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(vertical = 16.dp, horizontal = 6.dp)
                        .clip(KBShapePill)
                        .background(KBSurfaceRaised.copy(alpha = 0.82f))
                        .border(1.dp, KBTextLo.copy(alpha = 0.18f), KBShapePill)
                        .padding(6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    MobileNavDestination.entries.forEach { destination ->
                        val isSelected = destination == selected
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .clip(KBShapePill)
                                .background(
                                    if (isSelected) KBAccent.copy(alpha = 0.18f)
                                    else androidx.compose.ui.graphics.Color.Transparent,
                                    KBShapePill
                                )
                                .border(
                                    1.dp,
                                    if (isSelected) KBAccent.copy(alpha = 0.35f)
                                    else androidx.compose.ui.graphics.Color.Transparent,
                                    KBShapePill
                                )
                                .selectable(
                                    selected = isSelected,
                                    onClick = { onSelect(destination) },
                                    role = Role.Tab
                                )
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                        ) {
                            Icon(
                                imageVector = if (isSelected) {
                                    destination.selectedIcon
                                } else {
                                    destination.unselectedIcon
                                },
                                contentDescription = null,
                                tint = if (isSelected) KBAccentText else KBTextLo,
                                modifier = Modifier.size(24.dp)
                            )
                            if (isSelected) {
                                Text(
                                    text = destination.label,
                                    color = KBAccentText,
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
                MobileProfileButton(onClick = onSwitchProfile)
                Spacer(modifier = Modifier.height(8.dp))
            }
            // The same hairline the bar draws under itself, on the edge that is
            // now the rail's: without it the rail and a poster grid behind it
            // are one surface and the rail reads as a margin.
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .fillMaxHeight()
                    .background(KBTextLo.copy(alpha = 0.16f))
            )
        }
    }
}

/**
 * The profile door at the bar's right end.
 *
 * Deliberately NOT a sixth tab: it has no lit state and no label, it sits in a
 * fixed 48dp slot rather than a share of the row, and the bar's active tab
 * never reaches it - switching identity is not somewhere the app goes. It
 * shows the active profile's 32dp avatar from [ProfileManager], and carries
 * the accessible name "Switch profile, <name>" while the row is hand-rolled.
 */
@Composable
private fun MobileProfileButton(onClick: () -> Unit) {
    val activeProfile by ProfileManager.activeProfile.collectAsStateWithLifecycle()
    val name = activeProfile?.name?.takeIf { it.isNotBlank() } ?: "PROFILES"
    val profileDescription = stringResource(R.string.profiles_switch_profile_1_value, name)

    Box(
        modifier = Modifier
            .width(48.dp)
            .height(64.dp)
            .clip(KBShapePill)
            .semantics {
                contentDescription = profileDescription
            }
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        ProfileAvatarCircleMobile(
            name = name,
            // -1 is the picker's "no avatar" value: the manage glyph, which is
            // also what this door means when no profile is active yet.
            avatarIndex = activeProfile?.avatarIndex ?: -1,
            customAvatarUrl = activeProfile?.customAvatarUrl ?: activeProfile?.avatarData,
            size = 32.dp
        )
    }
}
