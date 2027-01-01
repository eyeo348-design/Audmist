package com.audmist.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.util.TypedValue
import com.audmist.ui.CrashActivity
import com.audmist.ui.LogsActivity
import com.audmist.ui.Palette
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The app is dark whether the phone is set to light or to dark. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DarkThemeTest {
    private fun value(context: Context, attribute: Int): Int {
        val found = TypedValue()
        assertTrue(context.theme.resolveAttribute(attribute, found, true))
        return found.data
    }

    private fun darkness(activity: Activity) {
        val name = activity.javaClass.simpleName
        assertEquals(name, Palette.BACKGROUND, value(activity, android.R.attr.colorBackground))
        assertEquals(name, 0, value(activity, android.R.attr.windowLightStatusBar))
        // The dialogs too, which have a theme of their own
        val dialog = AlertDialog.Builder(activity).create()
        assertEquals(name, Palette.RAISED, value(dialog.context, android.R.attr.colorBackgroundFloating))
        assertEquals(name, Palette.ACCENT, value(dialog.context, android.R.attr.colorAccent))
    }

    @Test
    fun darkOnAPhoneSetToLightAndToDark() {
        for (mode in listOf("notnight", "night")) {
            RuntimeEnvironment.setQualifiers("+$mode")
            darkness(Robolectric.buildActivity(MainActivity::class.java).setup().get())
            darkness(Robolectric.buildActivity(LogsActivity::class.java).setup().get())
            darkness(Robolectric.buildActivity(CrashActivity::class.java).setup().get())
        }
    }
}
