package com.kennyb1201.kbstream.ui.components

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
import androidx.compose.ui.graphics.vector.ImageVector
import com.kennyb1201.kbstream.Screen

/**
 * The five destinations the TV top bar can mark as current.
 *
 * Labels are title case (the old uppercase word-chip style was the dated part).
 * Each destination carries the same filled/outlined icon pair as the phone bar,
 * so the two surfaces stay one language.
 */
internal enum class TopBarDestination(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    HOME("Home", Icons.Filled.HomeFilled, Icons.Outlined.Home),
    SEARCH("Search", Icons.Filled.SearchFilled, Icons.Outlined.Search),
    GUIDE("TV Guide", Icons.Filled.LiveTvFilled, Icons.Outlined.LiveTv),
    LIBRARY("Library", Icons.Filled.VideoLibraryFilled, Icons.Outlined.VideoLibrary),
    SETTINGS("Settings", Icons.Filled.SettingsFilled, Icons.Outlined.Settings)
}

/**
 * Which top-bar destination is current for [this] screen, or null when the
 * screen is none of the five (Detail, browse drill-downs, connect pages).
 *
 * Null is honest absence: those screens get no current dot anywhere. Home is
 * HOME, so the bar marks it when summoned there.
 */
internal fun Screen.tvTopBarDestination(): TopBarDestination? = when (this) {
    is Screen.Home -> TopBarDestination.HOME
    is Screen.Search -> TopBarDestination.SEARCH
    is Screen.Guide -> TopBarDestination.GUIDE
    is Screen.Library -> TopBarDestination.LIBRARY
    is Screen.Settings -> TopBarDestination.SETTINGS
    else -> null
}
