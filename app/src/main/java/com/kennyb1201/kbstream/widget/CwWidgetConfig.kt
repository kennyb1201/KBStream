package com.kennyb1201.kbstream.widget

import android.content.Context
import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.kennyb1201.kbstream.data.sync.ProfileManager

/** Per-widget profile choice (Batch Q). Stored per appWidgetId. */
object CwWidgetConfig {
    private const val PREFS = "cw_widget_config"
    private const val KEY_PREFIX = "profile_"

    fun profileFor(context: Context, appWidgetId: Int): String? =
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_PREFIX + appWidgetId, null)

    fun setProfile(context: Context, appWidgetId: Int, profileId: String?) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (profileId.isNullOrBlank()) prefs.edit().remove(KEY_PREFIX + appWidgetId).apply()
        else prefs.edit().putString(KEY_PREFIX + appWidgetId, profileId).apply()
    }
}

/**
 * Widget configure activity: lets the viewer pin this widget to one profile.
 * The widget's rows are read for that profile only; switching the app's active
 * profile does not change an already-configured widget.
 */
class CwWidgetConfigureActivity : Activity() {
    private var appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(RESULT_CANCELED)
        appWidgetId = intent?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            ?: AppWidgetManager.INVALID_APPWIDGET_ID
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(48, 48, 48, 48)
        }
        layout.addView(TextView(this).apply {
            text = "Choose a profile for this widget"
            textSize = 20f
        })
        val profiles = runCatching { ProfileManager.profiles.value }.getOrDefault(emptyList())
        if (profiles.isEmpty()) {
            finishWith(null)
            return
        }
        profiles.forEach { profile ->
            layout.addView(Button(this).apply {
                text = profile.name
                setOnClickListener { finishWith(profile.id) }
            })
        }
        setContentView(layout)
    }

    private fun finishWith(profileId: String?) {
        CwWidgetConfig.setProfile(this, appWidgetId, profileId)
        setResult(
            RESULT_OK,
            Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
        )
        finish()
    }
}
