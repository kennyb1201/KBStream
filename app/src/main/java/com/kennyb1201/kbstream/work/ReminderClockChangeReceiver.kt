package com.kennyb1201.kbstream.work

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.kennyb1201.kbstream.data.settings.AppPreferences

/**
 * Puts the reminder jobs back where the clock says they belong.
 *
 * A reminder's job is armed with a DELAY equal to the time left before its
 * program starts (see [ReminderWorker.arm]), and WorkManager turns that delay
 * into an absolute wall-clock trigger when the work is enqueued. Every part of
 * that is right until the wall clock itself moves: after the time is set - by
 * hand, by a late network sync on a TV that booted without one, or by an
 * operator - the trigger no longer sits at the program's start.
 *
 * Both directions lose the reminder, and neither recovers on its own:
 *
 * - clock set FORWARD: the job fires early. The pass reads the reminder, sees a
 *   program that has not started, announces nothing (see
 *   [com.kennyb1201.kbstream.data.notifications.ReminderNotifier.run]) and the
 *   job is gone - the alert never comes.
 * - clock set BACKWARD: the job fires late, by exactly the jump, because its
 *   trigger is absolute. A program at 20:00 is announced at 21:00.
 *
 * Nothing re-armed it either way: the schedule was only rebuilt when the viewer
 * opened Settings, set or removed a reminder, or the process started
 * ([ReminderWorker.syncSchedule]'s callers). The clock moving is the one event
 * that makes an armed job wrong while the app is in the background, so it is
 * the one that has to re-arm it.
 *
 * [android.content.Intent.ACTION_TIME_CHANGED] is on the manifest exemption
 * list for the Android 8 implicit-broadcast limit, so this receiver runs
 * whenever the clock is set, whether or not the app is alive - which is the
 * whole point, since a viewer who is not looking at the app is exactly who the
 * reminder is for. `TIMEZONE_CHANGED` is deliberately NOT subscribed: a time
 * zone change does not move an absolute instant, and the reminders are stored
 * as UTC millis, so the jobs are already correct.
 */
class ReminderClockChangeReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        // Only the one action, from the one sender. The action is protected, so
        // no other app can ask for this re-arm on the viewer's behalf.
        if (intent?.action != Intent.ACTION_TIME_CHANGED) return
        val appContext = context.applicationContext
        // The same call the app makes at start and when the toggle changes: it
        // arms exactly what still has something to announce
        // ([WorkPolicies.shouldArmReminder]) and cancels everything when the
        // feature is off. Cheap enough for onReceive - one prefs read and one
        // enqueue per pending reminder - and a receiver may be killed the moment
        // it returns, so it runs here rather than in a launched coroutine.
        runCatching {
            ReminderWorker.syncSchedule(
                appContext,
                AppPreferences.getLiveReminderNotifications(appContext)
            )
        }.onFailure { Log.w(TAG, "could not re-arm reminders after a clock change", it) }
    }

    private companion object {
        const val TAG = "REMINDERS"
    }
}
