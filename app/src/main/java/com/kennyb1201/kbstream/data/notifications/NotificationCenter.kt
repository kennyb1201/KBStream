package com.kennyb1201.kbstream.data.notifications

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.kennyb1201.kbstream.MainActivity
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.data.spoiler.SpoilerFree
import com.kennyb1201.kbstream.data.sports.SportsGame
import com.kennyb1201.kbstream.data.tv.TvLauncherPublisher
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * The app's only notification surface.
 *
 * Everything that posts goes through here so the channel, the permission
 * check, and the tap target stay in one place: a notification that doesn't
 * navigate where it says it will is worse than no notification.
 */
internal object NotificationCenter {

    private const val TAG = "NOTIFICATIONS"

    /**
     * Ceiling on a crest download. A crest is a few KB; anything past this is a
     * misconfigured or hostile URL, and `response.body.bytes()` (the whole body
     * into one array) would have read it into memory unbounded before decoding.
     */
    private const val MAX_CREST_BYTES = 512L * 1024L
    private const val NEW_EPISODE_GROUP_ID = 0x4B420001

    const val CHANNEL_NEW_EPISODES = "new_episodes"
    const val CHANNEL_LIVE_REMINDERS = "live_reminders"
    const val CHANNEL_GAME_REMINDERS = "game_reminders"

    /**
     * Extras on the guide deep link: which channel a reminder tap should tune
     * to. MainActivity reads them, the guide resolves the channel against its
     * loaded lineup.
     */
    const val EXTRA_REMINDER_CHANNEL_ID = "kbstream_reminder_channel_id"
    const val EXTRA_REMINDER_PROFILE_ID = "kbstream_reminder_profile_id"

    /**
     * Extra on the sports deep link: open the sports hub. A game-reminder tap
     * lands there, which is the hub's existing entry point (the guide's own
     * "SPORTS" action navigates to the very same [com.kennyb1201.kbstream.Screen.Sports]).
     */
    const val EXTRA_OPEN_SPORTS = "kbstream_open_sports"

    /**
     * The channels, so a user can silence one kind of alert without the others.
     *
     * [importance] is only ever honoured at creation: the platform freezes a
     * channel's importance once it exists, which is what keeps a user's own
     * tuning intact across updates. A score reminder is deliberately LOW and
     * therefore sound- and vibration-free by default - it is a heads-up, and a
     * user who wants sound raises it in system settings (which Do Not Disturb
     * then governs like any other channel).
     */
    private data class ChannelSpec(
        val id: String,
        val name: String,
        val description: String,
        val importance: Int = NotificationManager.IMPORTANCE_DEFAULT
    )

    private val CHANNELS = listOf(
        ChannelSpec(
            CHANNEL_NEW_EPISODES,
            "New episodes",
            "Alerts when a new episode of a show you watch has aired."
        ),
        ChannelSpec(
            CHANNEL_LIVE_REMINDERS,
            "Live TV reminders",
            "Alerts when a live program you asked to be reminded about starts."
        ),
        ChannelSpec(
            CHANNEL_GAME_REMINDERS,
            "Game reminders",
            "Silent alerts when a team you follow is about to play.",
            importance = NotificationManager.IMPORTANCE_LOW
        )
    )

    /** A small, bounded client for a reminder's crest; it never blocks long. */
    private val logoClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .build()

    /**
     * Registers the channels once per process start, and re-registers them on
     * every later start so the name and description here stay in step with the
     * app.
     *
     * Those two are the only fields an app can still change on a channel that
     * already exists - the platform ignores everything else about a channel it
     * has already made, so the importance, sound, vibration and badge the user
     * tuned stay theirs. Skipping an existing channel instead (a
     * `getNotificationChannel(...) != null` guard) is what left every installed
     * build showing whatever copy it was installed with: the strings moved, the
     * system's notification settings did not, and this screen's wording drifted
     * away from the app's own.
     */
    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager =
            runCatching {
                context.getSystemService(NotificationManager::class.java)
            }.getOrNull() ?: return
        CHANNELS.forEach { spec ->
            val channel = NotificationChannel(
                spec.id,
                spec.name,
                spec.importance
            ).apply {
                description = spec.description
                setShowBadge(true)
            }
            runCatching { manager.createNotificationChannel(channel) }
                .onFailure { Log.w(TAG, "channel registration failed: ${it.message}") }
        }
    }

    /**
     * Posts the "your program is starting" alert for a live-TV reminder and
     * deep-links its tap into the guide.
     *
     * The tap deliberately does NOT tune straight into the player: a reminder
     * stores the channel identity but no stream URL (the guide resolves that
     * from the live playlist), and the guide is where a dead channel can still
     * fall back to something sensible. MainActivity hands the channel id over
     * and the guide plays it as soon as its lineup is loaded.
     *
     * Spoiler-free mode deliberately does not reach this alert: a live program
     * on a channel has no watch state to weigh and no "next" episode to give
     * away, and the viewer asked to be reminded of this exact program. The
     * episode-name rule is on [newEpisode] below.
     */
    // notify() is the call lint's MissingPermission is about. POST_NOTIFICATIONS
    // can be revoked between canPost() and the call, and the runCatching around
    // it is what handles that: it catches the SecurityException. The static
    // check the warning asks for would have to be API-gated (on the 23-32 boxes
    // this app also runs on nothing is ever granted), which is exactly what
    // canPost() - areNotificationsEnabled(), false on 13+ without the grant -
    // already does, only at runtime instead of in lint's flow analysis.
    @SuppressLint("MissingPermission")
    fun programReminder(
        context: Context,
        reminderKey: String,
        channelId: String,
        channelName: String,
        programTitle: String,
        profileId: String? = null,
        profileName: String? = null
    ): Boolean {
        ensureChannels(context)
        if (!canPost(context)) {
            Log.i(TAG, "reminder for $channelId skipped: notifications disabled")
            return false
        }

        val body = context.getString(
            R.string.guide_reminder_starting_body,
            programTitle.ifBlank {
                context.getString(R.string.guide_notification_your_program)
            }
        )
        val channelTitle = channelName.ifBlank {
            context.getString(R.string.onboarding_live_tv_title)
        }
        val title = profileName?.takeIf { it.isNotBlank() }
            ?.let { "$it · $channelTitle" }
            ?: channelTitle
        val notificationId = ReminderRules.notificationId(
            "${profileId.orEmpty()}|$reminderKey"
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_LIVE_REMINDERS)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(ContextCompat.getColor(context, R.color.kb_accent))
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(reminderIntent(context, reminderKey, channelId, profileId))
            .build()

        return runCatching {
            NotificationManagerCompat.from(context)
                .notify(notificationId, notification)
            true
        }.getOrElse {
            Log.w(TAG, "could not post reminder: ${it.message}")
            false
        }
    }

    /**
     * Tap target: the guide, carrying the channel to play. Same activity flags
     * as the new-episode deep link and the TV Watch Next cards — CLEAR_TOP
     * without SINGLE_TOP deliberately recreates the activity so the
     * launch-intent handler (which reads extras once, at startup) sees them.
     */
    private fun reminderIntent(
        context: Context,
        reminderKey: String,
        channelId: String,
        profileId: String?
    ): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_REMINDER_CHANNEL_ID, channelId)
            if (!profileId.isNullOrBlank()) putExtra(EXTRA_REMINDER_PROFILE_ID, profileId)
        }
        return PendingIntent.getActivity(
            context,
            ReminderRules.notificationId("${profileId.orEmpty()}|$reminderKey"),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /**
     * Posts "your team plays soon" for one followed game and deep-links its tap
     * into the sports hub.
     *
     * The tap opens the hub rather than a player on purpose: the worker has no
     * playlist in front of it and resolves no channel, and the hub is where a
     * game's channel is matched and played. A reminder that opened a guess would
     * be a second, wrong playback path - and this feature is explicitly
     * playback-free.
     *
     * The large icon is the followed side's crest where one can be fetched; when
     * it cannot (offline, a dead URL) the notification posts without it rather
     * than not at all - a reminder that never arrives is worse than a plain one.
     */
    // See programReminder: canPost() gates this, and the runCatching below
    // catches the SecurityException of a grant revoked in the gap.
    @SuppressLint("MissingPermission")
    fun gameReminder(context: Context, game: SportsGame): Boolean {
        ensureChannels(context)
        if (!canPost(context)) {
            Log.i(TAG, "game reminder for ${game.id} skipped: notifications disabled")
            return false
        }

        // Localized in the profile's app language; the pure rules keep the
        // English fallback for JVM tests without a configured context.
        val body = com.kennyb1201.kbstream.ui.sports.SportsText.reminderBody(
            game,
            System.currentTimeMillis()
        )
        val builder = NotificationCompat.Builder(context, CHANNEL_GAME_REMINDERS)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(ContextCompat.getColor(context, R.color.kb_accent))
            .setContentTitle(com.kennyb1201.kbstream.ui.sports.SportsText.reminderTitle(game))
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            // LOW to match the channel: a heads-up, no sound, no vibration.
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setAutoCancel(true)
            .setContentIntent(sportsIntent(context, game.id))

        crestBitmap(game.home.logoUrl ?: game.away.logoUrl)?.let(builder::setLargeIcon)

        return runCatching {
            NotificationManagerCompat.from(context)
                .notify(SportsGameReminderRules.notificationId(game.id), builder.build())
            true
        }.getOrElse {
            Log.w(TAG, "could not post game reminder: ${it.message}")
            false
        }
    }

    /**
     * Tap target: the sports hub. Same activity flags as the other deep links -
     * CLEAR_TOP without SINGLE_TOP deliberately recreates the activity so its
     * launch-intent handler (which reads extras once, at startup) sees this one.
     */
    /** Batch F3: the tournament twin of [gameReminder]. */
    @SuppressLint("MissingPermission")
    fun tournamentReminder(
        context: Context,
        event: com.kennyb1201.kbstream.data.sports.TournamentEvent
    ): Boolean {
        ensureChannels(context)
        if (!canPost(context)) {
            Log.i(TAG, "tournament reminder for ${event.id} skipped: notifications disabled")
            return false
        }
        val body = com.kennyb1201.kbstream.ui.sports.SportsText.tournamentReminderBody(
            event,
            System.currentTimeMillis()
        )
        val title = event.name.ifBlank {
            com.kennyb1201.kbstream.ui.sports.SportsText.leagueLabel(
                com.kennyb1201.kbstream.data.sports.SportsLeagues.byPath(event.league)
                    ?: com.kennyb1201.kbstream.data.sports.SportsLeagues.LIVE
            )
        }
        val builder = NotificationCompat.Builder(context, CHANNEL_GAME_REMINDERS)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(ContextCompat.getColor(context, R.color.kb_accent))
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setAutoCancel(true)
            .setContentIntent(sportsIntent(context, event.id))
        return runCatching {
            NotificationManagerCompat.from(context)
                .notify(SportsGameReminderRules.notificationId("tournament:${event.id}"), builder.build())
            true
        }.getOrElse {
            Log.w(TAG, "could not post tournament reminder: ${it.message}")
            false
        }
    }

    private fun sportsIntent(context: Context, gameId: String): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_SPORTS, true)
        }
        return PendingIntent.getActivity(
            context,
            SportsGameReminderRules.notificationId(gameId),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /** A crest as a bitmap, or null when it cannot be fetched or decoded. */
    private fun crestBitmap(url: String?): Bitmap? {
        val href = url?.trim()?.takeIf { it.isNotBlank() } ?: return null
        return runCatching {
            val request = Request.Builder().url(href).get().build()
            logoClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@runCatching null
                // Read at most [MAX_CREST_BYTES], whatever the Content-Length
                // (which may be absent on a chunked response) says.
                val source = response.body.source()
                source.request(MAX_CREST_BYTES)
                val bytes = source.readByteArray(minOf(source.buffer.size, MAX_CREST_BYTES))
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            }
        }.getOrNull()
    }

    /**
     * Whether the OS will actually show anything. False when the user turned
     * the app's notifications off in system settings (Android 13+ also needs
     * the runtime POST_NOTIFICATIONS grant).
     */
    fun canPost(context: Context): Boolean =
        runCatching { NotificationManagerCompat.from(context).areNotificationsEnabled() }
            .getOrDefault(false)

    /**
     * Posts (or replaces) the new-episode alert for one show and deep-links
     * its tap to that show's detail screen. Returns true when the system took
     * the notification.
     *
     * Under spoiler-free mode the episode's own name is dropped while the S#E#
     * key stays - see the body built below.
     */
    // See programReminder: canPost() gates this, and the runCatching below
    // catches the SecurityException of a grant revoked in the gap.
    @SuppressLint("MissingPermission")
    fun newEpisode(
        context: Context,
        showId: String,
        showTitle: String,
        episodeKey: String,
        episodeName: String?,
        posterUrl: String? = null,
        profileId: String? = null,
        profileName: String? = null
    ): Boolean {
        ensureChannels(context)
        if (!canPost(context)) {
            Log.i(TAG, "new episode for $episodeKey skipped: notifications disabled")
            return false
        }

        // Spoiler-free mode. This alert exists because an episode has AIRED and
        // the viewer has not been through it - that is the whole signal (TMDB's
        // newest aired episode, once per episode) - so the name resolved for it
        // is exactly the reveal. The S#E# key stays: it is a number, the same
        // line the player's Up Next panel keeps, so the alert still says
        // something new is waiting without saying what it is.
        //
        // Not watched, not started, for the reason the panels give: the only
        // case where the viewer has already seen this episode is a rewatch, and
        // there the cost is a number rather than a name. A viewer who is
        // mid-episode when it airs is the one case this hides a name they are
        // already watching, and the alert is redundant to them either way.
        val hideEpisodeName = SpoilerFree.hidesIdentity(
            enabled = AppPreferences.getSpoilerFree(context),
            watched = false,
            started = false
        )

        val body = buildString {
            append(episodeKey)
            if (!hideEpisodeName) {
                episodeName?.takeIf { it.isNotBlank() }?.let { append(" • $it") }
            }
            append(" is ready to watch")
        }

        // Batch F: an air reminder fires for its owning profile even while
        // another profile is active, so the alert names that profile beside
        // the show. A tap target and notification id stay profile-specific, so
        // two profiles' alerts for the same show do not replace each other.
        val title = profileName?.takeIf { it.isNotBlank() }
            ?.let { "$it · $showTitle" }
            ?: showTitle
        val notificationKey = profileId?.takeIf { it.isNotBlank() }
            ?.let { "$it|$showId" }
            ?: showId
        val poster = crestBitmap(posterUrl)
        val builder = NotificationCompat.Builder(context, CHANNEL_NEW_EPISODES)
            // A plain vector, not a launcher icon: small icons are alpha-masked
            // (adaptive XML icons render as a solid blob), and at ~18dp a
            // bezelled button loses its ring -- ic_notification is the bare
            // play glyph, scaled up to fill the frame.
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(ContextCompat.getColor(context, R.color.kb_accent))
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(detailIntent(context, showId))
            .addAction(R.drawable.ic_notification, "Watch", detailIntent(context, showId))
            .setGroup(CHANNEL_NEW_EPISODES)
        if (poster != null) {
            builder
                .setLargeIcon(poster)
                .setStyle(
                    NotificationCompat.BigPictureStyle()
                        .bigPicture(poster)
                        .setSummaryText(body)
                )
        } else {
            builder.setStyle(NotificationCompat.BigTextStyle().bigText(body))
        }
        val notification = builder.build()
        val summary = NotificationCompat.Builder(context, CHANNEL_NEW_EPISODES)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(ContextCompat.getColor(context, R.color.kb_accent))
            .setContentTitle("New episodes")
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setGroup(CHANNEL_NEW_EPISODES)
            .setGroupSummary(true)
            .setAutoCancel(true)
            .build()

        return runCatching {
            val manager = NotificationManagerCompat.from(context)
            manager.notify(NewEpisodeRules.notificationId(notificationKey), notification)
            manager.notify(NEW_EPISODE_GROUP_ID, summary)
            true
        }.getOrElse {
            // Most likely a missing POST_NOTIFICATIONS grant on Android 13+;
            // never let a failed alert break the worker that produced it.
            Log.w(TAG, "could not post new episode: ${it.message}")
            false
        }
    }

    /**
     * Tap target: the show's detail screen. Mirrors the TV Watch Next deep
     * link exactly (same extras, same flags) — MainActivity already routes
     * `EXTRA_TYPE`/`EXTRA_ID` into `Screen.Detail`, so both paths land on the
     * same screen and a "tv" type is normalized to "series" there.
     *
     * CLEAR_TOP without SINGLE_TOP deliberately recreates the activity so the
     * launch-intent handler sees these extras; that handler only reads them
     * once, at startup.
     */
    private fun detailIntent(context: Context, showId: String): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(TvLauncherPublisher.EXTRA_TYPE, "tv")
            putExtra(TvLauncherPublisher.EXTRA_ID, showId)
        }
        return PendingIntent.getActivity(
            context,
            NewEpisodeRules.notificationId(showId),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
