package com.kennyb1201.kbstream.data.iptv.db

import androidx.room.Entity
import androidx.room.Index

@Entity(
    tableName = "playlist_epg_matches",
    primaryKeys = ["playlistUrl", "playlistChannelId", "epgUrl"],
    indices = [
        Index(value = ["playlistUrl"]),
        Index(value = ["epgUrl", "epgChannelId"]),
        // F1.3 (spec 2026-12-17): the cached-match lookup filters on all three
        // leading columns; without this index 8 ids scanned the whole table.
        Index(value = ["playlistUrl", "epgUrl", "playlistChannelId"])
    ]
)
data class PlaylistEpgMatchEntity(
    val playlistUrl: String,
    val playlistChannelId: String,
    val epgUrl: String,
    val epgChannelId: String?,
    val matchType: String,
    val updatedAtUtcMillis: Long
)
