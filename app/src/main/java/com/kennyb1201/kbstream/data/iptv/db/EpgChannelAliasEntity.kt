package com.kennyb1201.kbstream.data.iptv.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * One normalized alias key for a guide channel, persisted so matching one
 * playlist channel is an indexed lookup instead of an 18k-row snapshot load.
 *
 * [kind] separates the snapshot's two maps: `id` keys are its `guideById`
 * entries and `name` keys are its `guideByDisplayName` entries. Playlist-side
 * callsign, numbered-variant and platform-affix passes still probe the same
 * indexed name/id keys, preserving the six-pass match order without inventing
 * guide-side aliases the in-memory matcher never had.
 *
 * [aliasId] preserves insertion order: on a key collision the snapshot's
 * id map keeps the last channel and its name map keeps the first, and the
 * resolution code reproduces both from rows ordered by this id.
 */
@Entity(
    tableName = "epg_channel_aliases",
    indices = [
        Index(
            value = ["sourceId", "aliasKey", "kind"],
            name = "index_epg_channel_aliases_lookup"
        ),
        Index(
            value = ["sourceId", "channelId"],
            name = "index_epg_channel_aliases_channel"
        ),
        Index(
            value = ["sourceId", "aliasKey", "kind", "channelId"],
            unique = true,
            name = "index_epg_channel_aliases_unique"
        )
    ]
)
data class EpgChannelAliasEntity(
    @PrimaryKey(autoGenerate = true)
    val aliasId: Long = 0L,
    val sourceId: Long,
    val channelId: String,
    val aliasKey: String,
    val kind: String
)

/** Joined alias row for indexed matching: the key plus the channel it names. */
data class GuideAliasMatchRow(
    val aliasId: Long,
    val aliasKey: String,
    val kind: String,
    val channelId: String,
    val primaryDisplayName: String,
    val allDisplayNames: String,
    val iconUrl: String?
)
