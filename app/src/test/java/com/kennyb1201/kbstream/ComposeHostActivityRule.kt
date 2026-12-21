package com.kennyb1201.kbstream

import android.content.ComponentName
import android.content.Context
import androidx.activity.ComponentActivity
import androidx.test.core.app.ApplicationProvider
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runners.model.Statement
import org.robolectric.Shadows.shadowOf

/**
 * Declares the bare [ComponentActivity] that `createComposeRule()` launches.
 *
 * The debug variant gets that manifest entry from `ui-test-manifest`; the
 * release unit-test variant does not carry that debug-only library, so
 * Robolectric answers "Unable to resolve activity" there. Registering the
 * activity in the package manager before the compose rule starts makes the
 * Compose host resolvable in both variants without putting a test activity in
 * the release APK.
 *
 * Apply with `@get:Rule(order = 0)` so it runs outside `createComposeRule()`.
 */
class ComposeHostActivityRule : TestRule {

    override fun apply(base: Statement, description: Description): Statement =
        object : Statement() {
            override fun evaluate() {
                val context = ApplicationProvider.getApplicationContext<Context>()
                val component = ComponentName(context, ComponentActivity::class.java)
                val info = shadowOf(context.packageManager).addActivityIfNotPresent(component)
                info.exported = true
                info.theme = android.R.style.Theme_Material_Light_NoActionBar
                base.evaluate()
            }
        }
}
