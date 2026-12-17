package com.kennyb1201.kbstream.ui.player

import com.kennyb1201.kbstream.data.iptv.GuideMatchQuery
import com.kennyb1201.kbstream.data.iptv.LiveChannelZapRegistry
import com.kennyb1201.kbstream.data.iptv.epgCallsignKeys

/**
 * The guide sources to ask about [channel], primary first, no blanks and no
 * repeats.
 */
internal fun guideSourcesOf(
    channel: LiveChannelZapRegistry.ZapChannel
): List<String> =
    (channel.epgUrls + listOfNotNull(channel.epgUrl))
        .map(String::trim)
        .filter(String::isNotEmpty)
        .distinct()

/**
 * True when [channel] has no guide identity yet but has enough fields to try
 * matching against its configured guide sources.
 */
internal fun needsGuideMatch(channel: LiveChannelZapRegistry.ZapChannel): Boolean =
    channel.epgChannelId.isNullOrBlank() && guideMatchQueriesFor(channel).isNotEmpty()

/**
 * One match query per published source, in order: a channel may be matched in
 * ANY configured guide, so the resolver has to be able to try each of them
 * before the entry is given up on.
 */
internal fun guideMatchQueriesFor(
    channel: LiveChannelZapRegistry.ZapChannel
): List<GuideMatchQuery> =
    guideSourcesOf(channel).mapNotNull { source ->
        guideMatchQueryForSource(channel, source)
    }

internal fun guideMatchQueryForSource(
    channel: LiveChannelZapRegistry.ZapChannel,
    epgUrl: String
): GuideMatchQuery? {
    if (epgUrl.isEmpty()) return null
    if (channel.tvgId.isNullOrBlank() &&
        channel.providerChannelId.isNullOrBlank() &&
        channel.tvgName.isNullOrBlank() &&
        channel.name.isBlank()
    ) {
        return null
    }
    return GuideMatchQuery(
        key = channel.channelId,
        epgUrl = epgUrl,
        idCandidates = listOf(channel.tvgId, channel.providerChannelId),
        nameCandidates = listOf(channel.tvgName, channel.name),
        callsignCandidates = epgCallsignKeys(
            tvgId = channel.tvgId,
            names = listOf(channel.tvgName, channel.name)
        ).toList()
    )
}
