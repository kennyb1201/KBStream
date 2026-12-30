package com.kennyb1201.kbstream.ui.addons

import com.kennyb1201.kbstream.ui.components.KBButton
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import coil3.compose.AsyncImage
import com.kennyb1201.kbstream.ui.components.logoArt
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.kennyb1201.kbstream.R
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.kennyb1201.kbstream.data.addon.InstalledAddon
import com.kennyb1201.kbstream.ui.components.KBCard
import com.kennyb1201.kbstream.ui.components.rememberSettledGlow
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBAccentText
import com.kennyb1201.kbstream.ui.theme.KBHairline
import com.kennyb1201.kbstream.ui.theme.KBFocusBorder
import com.kennyb1201.kbstream.ui.theme.kbDialogPlate
import com.kennyb1201.kbstream.ui.theme.KBDanger
import com.kennyb1201.kbstream.ui.theme.KBFocusGlowSmall
import com.kennyb1201.kbstream.ui.theme.KBFocusPressed
import com.kennyb1201.kbstream.ui.theme.KBFocusRow
import com.kennyb1201.kbstream.ui.theme.KBShapeCard
import com.kennyb1201.kbstream.ui.theme.KBShapePill
import com.kennyb1201.kbstream.ui.theme.KBSuccess
import com.kennyb1201.kbstream.ui.theme.KBSurfaceRaised
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import com.kennyb1201.kbstream.ui.theme.KBVoid

/**
 * Presentational pieces of the Add-ons screen: the list card, the detail panel
 * and its rows/actions, the icon tiles, the filter field and the small dialogs.
 *
 * Split out of AddonsScreen.kt, which had grown past the size where a single
 * file stayed editable. These are pure composables — they receive everything
 * through parameters and hold no state of their own beyond local focus/scroll
 * remember — so the screen keeps owning the state and call sites are unchanged
 * (the functions only widened from file-private to module-internal).
 */

@Composable
internal fun AddonListCard(
    addon: InstalledAddon,
    selected: Boolean,
    onClick: () -> Unit,
    health: AddonsViewModel.AddonHealth? = null,
    onRight: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var cardFocused by remember { mutableStateOf(false) }
    val stateLabel = stringResource(
        if (addon.enabled) R.string.addons_a11y_enabled else R.string.addons_a11y_disabled
    )
    val healthLabel = health?.let {
        stringResource(
            when {
                it.healthy -> R.string.addons_a11y_online
                it.timedOut -> R.string.addons_a11y_timeout
                else -> R.string.addons_a11y_offline
            }
        )
    }
    val cardDescription = buildString {
        append(addon.displayName)
        append(", ")
        append(stateLabel)
        if (healthLabel != null) {
            append(", ")
            append(healthLabel)
        }
    }
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(shape = KBShapeCard),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) KBSurfaceRaised else KBSurfaceRaised.copy(alpha = 0.72f),
            contentColor = KBTextHi,
            focusedContainerColor = KBSurfaceRaised,
            focusedContentColor = KBAccentText,
            pressedContainerColor = KBSurfaceRaised,
            pressedContentColor = KBAccentText
        ),
        scale = ClickableSurfaceDefaults.scale(
            focusedScale = KBFocusRow,
            pressedScale = KBFocusPressed
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(
                border = BorderStroke(
                    1.dp,
                    if (selected) KBAccent.copy(alpha = 0.4f) else Color.Transparent
                ),
                shape = KBShapeCard
            ),
            focusedBorder = Border(
                border = KBFocusBorder,
                shape = KBShapeCard
            )
        ),
        glow = ClickableSurfaceDefaults.glow(
            focusedGlow = rememberSettledGlow(
                focused = cardFocused,
                elevation = KBFocusGlowSmall
            )
        ),
        modifier = modifier
            .then(Modifier.semantics(mergeDescendants = true) {
                contentDescription = cardDescription
                this.selected = selected
            })
            .fillMaxWidth()
            .onFocusChanged { cardFocused = it.isFocused || it.hasFocus }
            .then(
                if (onRight != null) {
                    Modifier.onPreviewKeyEvent { event ->
                        // onRight is already non-null on this branch. The local
                        // val is only what keeps the target stable for the
                        // lambda, so no second null check is wanted here.
                        val handler = onRight
                        if (event.type == KeyEventType.KeyDown &&
                            event.key == Key.DirectionRight
                        ) {
                            // Deterministic Right → detail panel's action buttons,
                            // never spatial-drifts to REFRESH ALL.
                            handler()
                            true
                        } else {
                            false
                        }
                    }
                } else {
                    Modifier
                }
            )
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            AddonTile(
                name = addon.displayName,
                logoUrl = addon.logo,
                size = 42.dp,
                fontSize = 20.sp
            )

            Column(
                modifier = Modifier
                    .padding(start = 12.dp)
                    .weight(1f)
            ) {
                Text(
                    text = addon.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = if (addon.enabled) KBTextHi else KBTextLo
                )
                Text(
                    text = addon.resources
                        .map { it.uppercase() }
                        .joinToString(" • ")
                        .ifBlank { stringResource(R.string.addons_no_resources) },
                    style = MaterialTheme.typography.labelSmall,
                    color = KBTextLo,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 3.dp)
                )
            }

            if (!addon.enabled) {
                Box(
                    modifier = Modifier
                        .background(KBHairline, KBShapePill)
                        .border(1.dp, KBHairline, KBShapePill)
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = stringResource(R.string.addons_off_pill),
                        color = KBTextLo,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            if (addon.catalogs.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .background(KBAccent.copy(alpha = 0.16f), KBShapePill)
                        .border(1.dp, KBAccent.copy(alpha = 0.45f), KBShapePill)
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = if (addon.catalogs.size == 1) {
                            stringResource(R.string.addons_catalog_count_one)
                        } else {
                            stringResource(
                                R.string.addons_catalog_count_many,
                                addon.catalogs.size
                            )
                        },
                        color = KBAccentText,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            health?.let { h ->
                HealthBadge(healthy = h.healthy)
            }
        }
    }
}

@Composable
internal fun HealthBadge(healthy: Boolean) {
    val color = if (healthy) KBSuccess else KBDanger
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .padding(start = 8.dp)
            .background(color.copy(alpha = 0.16f), KBShapePill)
            .border(1.dp, color.copy(alpha = 0.5f), KBShapePill)
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .background(color, KBShapePill)
        )
        Text(
            text = if (healthy) {
                stringResource(R.string.addons_ok_status)
            } else {
                stringResource(R.string.addons_offline_upper)
            },
            color = color,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = 5.dp)
        )
    }
}

@Composable
internal fun AddonDetails(
    addon: InstalledAddon,
    health: AddonsViewModel.AddonHealth?,
    refreshing: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRename: () -> Unit,
    onOpenManifest: () -> Unit,
    /** Null when no configure page can be named, so no dead button is drawn. */
    onConfigure: (() -> Unit)? = null,
    onRefresh: () -> Unit,
    onRemove: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    firstActionFocusRequester: FocusRequester? = null,
    /** Addons Batch A: kids view-only hides every mutating control. */
    readOnly: Boolean = false
) {
    val catalogScrollState = rememberScrollState()

    // Pinned identity header + scrollable body. The whole panel used to be
    // one scrollable column, so the moment D-pad focus landed on an action
    // button below the fold, Compose scrolled the focused button into view
    // and the add-on logo/title scrolled off the top — the header was gone
    // exactly when the user was working with that add-on. Now the header is
    // OUTSIDE the scroll container (always visible), and only the details +
    // actions scroll beneath it; focusable children still bring themselves
    // into view within the body's own scroll.
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(18.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            AddonTile(
                name = addon.displayName,
                logoUrl = addon.logo,
                size = 56.dp,
                fontSize = 26.sp
            )

            Column(
                modifier = Modifier
                    .padding(start = 14.dp)
                    .weight(1f)
            ) {
                Text(
                    text = addon.displayName,
                    color = KBTextHi,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                if (addon.customName != null) {
                    Text(
                        text = stringResource(R.string.addons_custom_name),
                        color = KBAccentText,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 3.dp)
                    )
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(top = 12.dp)
                .verticalScroll(catalogScrollState)
        ) {

        addon.description?.takeIf { it.isNotBlank() }?.let {
            Text(
                text = it,
                color = KBTextLo,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 10.dp)
            )
        }

        Spacer(modifier = Modifier.height(8.dp))
        Row(modifier = Modifier.fillMaxWidth()) {
            DetailLine(
                label = stringResource(R.string.addons_detail_id),
                value = addon.id,
                modifier = Modifier.weight(1f)
            )
            DetailLine(
                label = stringResource(R.string.addons_detail_version),
                value = addon.version ?: "—",
                modifier = Modifier.weight(1f)
            )
        }
        Row(modifier = Modifier.fillMaxWidth()) {
            DetailLine(
                label = stringResource(R.string.addons_detail_resources),
                value = addon.resources.joinToString(", ").ifBlank { "—" },
                modifier = Modifier.weight(1f)
            )
            DetailLine(
                label = stringResource(R.string.addons_detail_catalogs),
                value = addon.catalogs.size.toString(),
                modifier = Modifier.weight(1f)
            )
        }
        DetailLine(
            stringResource(R.string.addons_detail_types),
            addon.types.joinToString(", ").ifBlank { "—" }
        )
        DetailLine(
            stringResource(R.string.addons_detail_status),
            when {
                !addon.enabled -> stringResource(R.string.addons_status_disabled)
                health == null -> stringResource(R.string.addons_status_unknown)
                health.healthy -> stringResource(R.string.addons_status_online)
                health.timedOut -> stringResource(R.string.addons_status_timeout)
                else -> stringResource(R.string.addons_status_offline)
            }
        )
        health?.let { checked ->
            DetailLine(
                stringResource(R.string.addons_health_age_label),
                stringResource(R.string.addons_health_checked, addonHealthAgeLabel(checked.checkedAt))
            )
        }

        // Action buttons stay pinned above the catalog list so they're always
        // reachable even with dozens of catalogs.
        if (!readOnly) {
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.addons_addon_actions),
            color = KBTextLo,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(bottom = 6.dp)
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            SmallAction(
                label = stringResource(R.string.addons_up),
                icon = Icons.Filled.ArrowUpward,
                onClick = onMoveUp,
                modifier = Modifier
                    .weight(1f)
                    .then(
                        if (firstActionFocusRequester != null) {
                            Modifier.focusRequester(firstActionFocusRequester)
                        } else {
                            Modifier
                        }
                    )
            )
            SmallAction(
                label = stringResource(R.string.addons_down),
                icon = Icons.Filled.ArrowDownward,
                onClick = onMoveDown,
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(modifier = Modifier.height(4.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            SmallAction(
                label = stringResource(R.string.addons_rename),
                icon = Icons.Filled.Edit,
                onClick = onRename,
                modifier = Modifier.weight(1f)
            )
            SmallAction(
                label = stringResource(R.string.addons_detail_manifest),
                icon = Icons.AutoMirrored.Filled.OpenInNew,
                onClick = onOpenManifest,
                modifier = Modifier.weight(1f)
            )
        }

        // Its own row, above the manifest link: this is the page a viewer
        // actually wants (2026-12-10), and OPEN URL was being read as that
        // button while it opened JSON.
        val configure = onConfigure
        if (configure != null) {
            Spacer(modifier = Modifier.height(4.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                ActionButton(
                    label = stringResource(R.string.addons_configure),
                    icon = Icons.Filled.Settings,
                    onClick = configure,
                    modifier = Modifier.weight(1f),
                    horizontalPadding = 14.dp
                )
            }
        }

        Spacer(modifier = Modifier.height(4.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            // Soft on/off: a disabled add-on stays installed (backups, sync,
            // order) but vanishes from catalogs/streams/search/player until
            // re-enabled.
            SmallAction(
                label = if (addon.enabled) {
                    stringResource(R.string.addons_disable)
                } else {
                    stringResource(R.string.addons_enable)
                },
                icon = if (addon.enabled) Icons.Filled.Close else Icons.Filled.Check,
                onClick = { onToggleEnabled(!addon.enabled) },
                modifier = Modifier.weight(1f)
            )
            SmallAction(
                label = if (refreshing) {
                    stringResource(R.string.addons_refreshing)
                } else {
                    stringResource(R.string.addons_refresh)
                },
                icon = Icons.Filled.Refresh,
                // Batch F: stay focusable while busy instead of evicting focus.
                enabled = true,
                onClick = { if (!refreshing) onRefresh() },
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(modifier = Modifier.height(4.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            ActionButton(
                label = stringResource(R.string.addons_remove),
                icon = Icons.Filled.Delete,
                onClick = onRemove,
                modifier = Modifier.weight(1f),
                horizontalPadding = 14.dp
            )
            Spacer(modifier = Modifier.weight(1f))
        }
        }

        if (addon.catalogs.isEmpty()) {
            Spacer(modifier = Modifier.weight(1f))
            Text(
                text = stringResource(R.string.addons_no_catalogs),
                color = KBTextLo,
                style = MaterialTheme.typography.bodySmall
            )
        }

        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = stringResource(R.string.addons_detail_manifest),
            color = KBTextLo,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold
        )
        ManifestUrlBlock(
            url = addon.manifestUrl,
            modifier = Modifier.padding(top = 4.dp)
        )
    }
}
}

/**
 * B6: a manifest URL can embed credentials, so it is masked until the viewer
 * explicitly reveals it.
 */
internal fun addonHealthAgeLabel(checkedAt: Long, now: Long = System.currentTimeMillis()): String {
    val age = (now - checkedAt).coerceAtLeast(0L) / 1000L
    return when {
        age < 60L -> "${age}s"
        age < 3600L -> "${age / 60L}m"
        age < 86_400L -> "${age / 3600L}h"
        else -> "${age / 86_400L}d"
    }
}

internal fun maskManifestUrl(url: String): String {
    val scheme = url.substringBefore("://", "")
    return if (scheme.isNotEmpty()) "$scheme://••••••••" else "••••••••"
}

@Composable
internal fun ManifestUrlBlock(url: String, modifier: Modifier = Modifier) {
    var revealed by remember { mutableStateOf(false) }
    Column(modifier = modifier) {
        Text(
            text = if (revealed) url else maskManifestUrl(url),
            color = KBTextHi,
            style = MaterialTheme.typography.bodySmall
        )
        KBButton(
            label = stringResource(if (revealed) R.string.guide_hide else R.string.settings_show),
            modifier = Modifier.padding(top = 4.dp),
            onClick = { revealed = !revealed }
        )
    }
}

@Composable
internal fun DetailLine(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 1.dp)
    ) {
        Text(
            text = label,
            color = KBTextLo,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.width(84.dp)
        )
        Text(
            text = value,
            color = KBTextHi,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

@Suppress("UNUSED_PARAMETER")
@Composable
internal fun ActionButton(
    label: String,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    horizontalPadding: androidx.compose.ui.unit.Dp = 13.dp,
    verticalPadding: androidx.compose.ui.unit.Dp = 6.dp,
    textStyle: androidx.compose.ui.text.TextStyle = MaterialTheme.typography.labelLarge
) {
    // Retired onto the one button: same pill shape, focus ring and glow.
    KBButton(
        label = label,
        modifier = modifier,
        enabled = enabled,
        leadingIcon = icon,
        onClick = onClick
    )
}

@Suppress("UNUSED_PARAMETER")
@Composable
internal fun SmallAction(
    label: String,
    icon: ImageVector,
    enabled: Boolean = true,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    KBButton(
        label = label,
        modifier = modifier,
        enabled = enabled,
        leadingIcon = icon,
        onClick = onClick
    )
}

internal val AddonPresets = listOf(
    "Cinemeta" to "https://v3-cinemeta.strem.io/manifest.json",
    "WatchHub" to "https://watchhub.strem.fun/manifest.json"
)

@Composable
internal fun AddonTile(
    name: String,
    logoUrl: String?,
    size: androidx.compose.ui.unit.Dp,
    fontSize: androidx.compose.ui.unit.TextUnit
) {
    val initial =
        remember(name) {
            name.trim()
                .firstOrNull()
                ?.uppercase()
                ?: "?"
        }
    val context = LocalContext.current
    val tileSizePx = with(LocalDensity.current) { size.roundToPx() }
    var logoLoaded by remember(logoUrl) { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .size(size)
            .clip(KBShapeCard)
            .background(KBVoid),
        contentAlignment = Alignment.Center
    ) {
        if (!logoLoaded) {
            // No icon yet (or it failed): the initial letter stays underneath.
            AddonTileLetter(
                initial = initial,
                fontSize = fontSize
            )
        }
        // Batch E (fifth sweep): plain AsyncImage over the letter instead of a
        // per-tile SubcomposeAsyncImage; request is remembered and sized.
        if (!logoUrl.isNullOrBlank()) {
            AsyncImage(
                model = remember(logoUrl, context, tileSizePx) {
                    ImageRequest.Builder(context)
                        .data(logoUrl)
                        .apply {
                            if (tileSizePx > 0) size(tileSizePx)
                        }
                        .crossfade(false)
                        // The add-on's icon is a logo on transparency: 8888 (see
                        // [logoArt]) - a 565 decode paints its alpha opaque.
                        .logoArt()
                        .build()
                },
                contentDescription = name,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(size * 0.16f),
                onSuccess = { logoLoaded = true },
                onError = { logoLoaded = false }
            )
        }
    }
}

@Composable
internal fun AddonTileLetter(
    initial: String,
    fontSize: androidx.compose.ui.unit.TextUnit
) {
    Text(
        text = initial,
        color = KBTextHi,
        fontSize = fontSize,
        fontWeight = FontWeight.Bold
    )
}

@Composable
internal fun AddonFilterField(
    query: String,
    onClick: () -> Unit
) {
    KBCard(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Search,
                contentDescription = null,
                tint = KBTextLo,
                modifier = Modifier.size(18.dp)
            )

            Text(
                text = query.ifBlank {
                    stringResource(R.string.addons_filter_placeholder)
                },
                color = if (query.isBlank()) KBTextLo else KBTextHi,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .padding(start = 10.dp)
                    .weight(1f)
            )

            if (query.isNotBlank()) {
                Text(
                    text = stringResource(R.string.addons_filtering),
                    color = KBAccentText,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
internal fun FilterAddonsDialog(
    query: String,
    onQueryChange: (String) -> Unit,
    onApply: () -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit
) {
    val filterFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { filterFocus.requestFocus() }
    }
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .width(620.dp)
                .kbDialogPlate()
                .padding(22.dp)
        ) {
            Text(
                text = stringResource(R.string.addons_filter_title),
                color = KBAccentText,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = stringResource(R.string.addons_filter_hint),
                color = KBTextLo,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 4.dp, bottom = 14.dp)
            )
            UrlField(
                query,
                onQueryChange,
                stringResource(R.string.addons_filter_field_placeholder),
                focusRequester = filterFocus
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(top = 16.dp)
            ) {
                ActionButton(
                    label = stringResource(R.string.addons_apply),
                    enabled = query.trim().isNotEmpty(),
                    onClick = onApply
                )
                ActionButton(
                    label = stringResource(R.string.addons_clear),
                    onClick = onClear
                )
                ActionButton(
                    label = stringResource(R.string.action_cancel),
                    onClick = onDismiss
                )
            }
        }
    }
}

@Composable
internal fun StatusBanner(
    text: String,
    isError: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    KBCard(
        onClick = onDismiss,
        shape = com.kennyb1201.kbstream.ui.theme.KBShapePill,
        modifier = modifier
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Polite }
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .background(
                        if (isError) com.kennyb1201.kbstream.ui.theme.KBDanger else KBAccent,
                        com.kennyb1201.kbstream.ui.theme.KBShapePill
                    )
            )
            Text(
                text = text,
                color = KBTextHi,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 8.dp)
            )
        }
    }
}

@Composable
internal fun EmptyAddons(
    onAdd: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .kbDialogPlate()
                .padding(horizontal = 30.dp, vertical = 28.dp)
        ) {
            Text(
                text = stringResource(R.string.addons_no_installed_title),
                color = KBTextHi,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = stringResource(R.string.addons_no_installed_body),
                color = KBTextLo,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 7.dp)
            )
            Spacer(modifier = Modifier.height(14.dp))
            ActionButton(
                label = stringResource(R.string.addons_add_addon),
                icon = Icons.Filled.Add,
                onClick = onAdd
            )
        }
    }
}

@Composable
internal fun AddonDetailPlaceholder() {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(30.dp)
        ) {
            Text(
                text = stringResource(R.string.addons_select_addon_title),
                color = KBTextHi,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = stringResource(R.string.addons_select_addon_body),
                color = KBTextLo,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 7.dp)
            )
        }
    }
}
