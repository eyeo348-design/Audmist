package com.audmist.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MicPermissionTest {
    private val microphone = Manifest.permission.RECORD_AUDIO

    private fun buttons(view: View): List<Button> = when {
        view.visibility != View.VISIBLE -> emptyList()
        view is Button -> listOf(view)
        view is ViewGroup -> (0 until view.childCount).flatMap { buttons(view.getChildAt(it)) }
        else -> emptyList()
    }

    @Test
    fun asksOnRecordExplainsThenLeadsToSettings() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val rationale = { value: Boolean ->
            shadowOf(activity.packageManager).setShouldShowRequestPermissionRationale(microphone, value)
        }
        fun idle() = shadowOf(Looper.getMainLooper()).idle()
        fun button(label: String) = buttons(activity.window.decorView).firstOrNull { it.text.toString().ifEmpty { it.contentDescription?.toString().orEmpty() } == label }
        fun press(label: String) {
            assertNotNull(label, button(label))
            button(label)!!.performClick()
            idle()
        }
        fun refuse() {
            activity.onRequestPermissionsResult(10, arrayOf(microphone), intArrayOf(PackageManager.PERMISSION_DENIED))
            idle()
        }
        // Opening the app asks for nothing
        assertNull(shadowOf(activity).lastRequestedPermission)

        // The screen first: still nothing is asked
        press("تسجيل صوت")
        assertNull(shadowOf(activity).lastRequestedPermission)
        press("ابدأ التسجيل")
        assertEquals(microphone, shadowOf(activity).lastRequestedPermission.requestedPermissions.single())

        rationale(true)
        refuse()
        assertNotNull(button("اسمح بالميكروفون"))
        press("مش دلوقتي")
        assertNull(button("اسمح بالميكروفون"))

        press("ابدأ التسجيل")
        press("اسمح بالميكروفون")
        rationale(false)
        refuse()
        assertNotNull(button("افتح الإعدادات"))
        press("ابدأ التسجيل")
        assertNotNull(button("حاول تاني"))
    }
}
