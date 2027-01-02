package com.audmist.app

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Looper
import android.view.View
import com.audmist.audio.createRecording
import com.audmist.core.AudioFormat
import com.audmist.core.Outcome
import java.io.File
import android.view.ViewGroup
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.ScrollView
import android.widget.TextView
import android.widget.SeekBar
import com.audmist.ui.CrashActivity
import com.audmist.ui.LevelMeterView
import com.audmist.ui.LoadingCard
import com.audmist.ui.Palette
import com.audmist.ui.LogsActivity
import com.audmist.ui.Problem
import com.audmist.ui.ProblemStrip
import com.audmist.ui.RecordWaveView
import com.audmist.ui.StatusStrip
import com.audmist.ui.TimelineView
import java.io.ByteArrayOutputStream
import java.util.Base64
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowAlertDialog
import org.robolectric.shadows.ShadowPopupMenu

/**
 * Lays every screen out, upright and on its side, on a phone like the one the
 * app is made on and on a smaller one, and looks for what a finger could not
 * use: a button off the screen, cut, squeezed or under another.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScreensTest {
    private val phones = listOf(
        "w411dp-h890dp-port-280dpi",
        "w890dp-h411dp-land-280dpi",
        "w360dp-h640dp-port-320dpi",
        "w640dp-h360dp-land-320dpi",
        // 6.5 inches, 720 by 1600: the phone the app is made on
        "w360dp-h800dp-port-xhdpi",
        "w800dp-h360dp-land-xhdpi",
        // The smallest a phone of Android 8, our oldest, may have
        "w320dp-h426dp-port-xhdpi",
        "w426dp-h320dp-land-xhdpi",
        // A phone set to Arabic, where everything that does not say otherwise is mirrored
        "ar-rEG-ldrtl-w360dp-h800dp-port-xhdpi",
        "ar-rEG-ldrtl-w800dp-h360dp-land-xhdpi",
    )

    private val problems = ArrayList<String>()
    private val waves = ArrayList<Int>()

    @Test(timeout = 600_000)
    fun everyScreenFitsBothWays() {
        for (phone in phones) {
            println("SCREENS $phone")
            RuntimeEnvironment.setQualifiers(phone)
            show<MainActivity>("$phone home") {}
            show<LogsActivity>("$phone logs") {}
            show<CrashActivity>(
                "$phone crash",
                Intent().putExtra(CrashActivity.EXTRA_REPORT, "java.lang.IllegalStateException: test\n".repeat(60)),
            ) {}
            editor(phone)
            waiting(phone)
            microphone(phone)
            library(phone)
        }
        assertTrue("LAYOUT ${problems.size} problems\n" + problems.joinToString("\n") { "LAYOUT $it" }, problems.isEmpty())
    }

    /** The recording screen: waiting, after a refusal, recording, and its settings. */
    private fun microphone(phone: String) {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        shadowOf(activity.packageManager)
            .setShouldShowRequestPermissionRationale(android.Manifest.permission.RECORD_AUDIO, true)
        idle()
        click(activity, "تسجيل صوت")
        check(activity, "$phone record screen")
        val back = everything(activity.window.decorView).last { it.contentDescription == "رجوع" }
        val at = Rect().also { back.getGlobalVisibleRect(it) }
        if (at.centerX() < activity.window.decorView.width / 2) problems += "$phone record screen: back is on the left"
        click(activity, "إعدادات التسجيل")
        val sheet = ShadowAlertDialog.getLatestAlertDialog()
        check(activity, "$phone record settings", sheet.window!!.decorView)
        sheet.dismiss()
        idle()
        click(activity, "ابدأ التسجيل")
        check(activity, "$phone microphone explained")
        click(activity, "مش دلوقتي")
        // As it looks while recording, with sound on both sides
        val screen = field(activity, "recordScreen") as RecordScreen
        screen.refresh(true)
        val wave = field(screen, "wave") as RecordWaveView
        for (i in 0 until 120) wave.add(0.1f + 0.7f * ((i * 7) % 13) / 13f)
        wave.mark()
        for (i in 0 until 20) wave.add(0.4f)
        (field(screen, "meter") as LevelMeterView).show(floatArrayOf(0.4f, 0.15f))
        (field(screen, "status") as TextView).text = "00:12.340"
        (field(screen, "estimate") as TextView).text = "الملف 12 ميجا · فاضل 4 ساعة و50 دقيقة"
        (field(screen, "advice") as TextView).text = "المستوى مناسب ✓"
        idle()
        check(activity, "$phone recording")
        controller.pause().stop().destroy()
    }

    /** The list of recordings: empty, full, one opened, several picked. */
    private fun library(phone: String) {
        val folder = File(RuntimeEnvironment.getApplication().filesDir, "recordings")
        folder.deleteRecursively()
        show<MainActivity>("$phone library") { activity ->
            click(activity, "تسجيلاتي")
            check(activity, "$phone empty library")
            click(activity, "رجوع")
            folder.mkdirs()
            for (i in 1..8) {
                val name = if (i == 8) "تسجيل اسمه طويل جدًا عشان نشوف هيتقص ازاي في القائمة 2027-01-02" else "تسجيل $i"
                val sink = (createRecording(File(folder, "$name.wav"), AudioFormat(8_000, 2)) as Outcome.Success).value
                sink.write(FloatArray(16_000) { 0.2f }, 16_000)
                sink.finish()
                sink.close()
            }
            click(activity, "تسجيلاتي")
            check(activity, "$phone full library")
            val list = field(field(activity, "library")!!, "view") as View
            fun titles() = everything(list).filterIsInstance<TextView>()
                .filter { it.text.startsWith("تسجيل ") }.toList()
            (titles().first().parent as View).performClick()
            idle()
            if (everything(list).none { it is SeekBar }) problems += "$phone: touching a recording opens nothing"
            check(activity, "$phone library with one opened")
            click(activity, "تفاصيل")
            val details = ShadowAlertDialog.getLatestAlertDialog()
            check(activity, "$phone recording details", details.window!!.decorView)
            details.dismiss()
            idle()
            (titles().last().parent as View).performLongClick()
            idle()
            check(activity, "$phone library with one picked")
        }
        folder.deleteRecursively()
    }

    /** The card before a file can be heard, and what it says when it cannot be. */
    private fun waiting(phone: String) {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        idle()
        val player = field(activity, "playTest")!!
        val panel = field(player, "panel") as View
        panel.visibility = View.VISIBLE
        (field(player, "controls") as View).visibility = View.GONE
        (field(player, "time") as View).visibility = View.GONE
        val card = field(player, "loading") as LoadingCard
        card.start {}
        card.name("تسجيل اجتماع طويل جدًا يوم الخميس مع الفريق.mp3")
        card.progress(45, 12)
        idle()
        check(activity, "$phone loading")
        card.fail("صيغة الملف دي مش مدعومة على الجهاز ده") {}
        idle()
        check(activity, "$phone file that does not open")
        controller.pause().stop().destroy()
    }

    /** Draws the screen and prints it, to be looked at from the log of the build. */
    private fun shot(screen: String, root: View) {
        if (listOf("h426dp", "w426dp", "h800dp", "w800dp").none { it in screen }) return
        if (root.width <= 0 || root.height <= 0) return
        val whole = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(whole)
        canvas.drawColor(Palette.BACKGROUND)
        root.draw(canvas)
        // At one pixel to the dp: enough to see, and short enough for a log
        val small = Bitmap.createScaledBitmap(whole, root.width / 2, root.height / 2, true)
        val bytes = ByteArrayOutputStream()
        small.compress(Bitmap.CompressFormat.JPEG, 70, bytes)
        val name = screen.replace("dp-port-xhdpi", "").replace("dp-land-xhdpi", "").replace(' ', '_').replace("'", "")
        for (part in Base64.getEncoder().encodeToString(bytes.toByteArray()).chunked(1000)) println("SHOT $name $part")
    }

    /** The editor with the sound of the synchronisation test: nothing selected, then all of it. */
    private fun editor(phone: String) {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        idle()
        val player = field(activity, "playTest")!!
        // Nothing plays: a moving playhead asks for one frame after another, for ever
        set(player, "visible", false)
        click(activity, "اختبار المزامنة")
        // That test stays on its page; for this one it is a sound like any other
        set(player, "checkingSync", false)
        set(player, "more", false)
        player.javaClass.getMethod("arrange").invoke(player)
        idle()
        waves.clear()
        check(activity, "$phone editor")
        click(activity, "تحديد الكل")
        check(activity, "$phone editor with a selection")
        // An edit: undo then says what it would undo
        click(activity, "إسكات")
        check(activity, "$phone editor after an edit")
        click(activity, "المزيد")
        val sheet = ShadowAlertDialog.getLatestAlertDialog()
        if (sheet == null || !sheet.isShowing) {
            problems += "$phone: the sheet of tools does not open"
        } else {
            check(activity, "$phone tool sheet", sheet.window!!.decorView)
            sheet.dismiss()
            idle()
        }
        // A long job: how far it is, with its way out whole
        val work = field(player, "preparing") as StatusStrip
        work.busy("بيجهز الملف المضاف 45% · باقي حوالي 12 ث", 45) {}
        idle()
        check(activity, "$phone editor with a long job")
        work.clear()
        idle()
        // A failure is said over the wave, with its buttons whole
        val problem = field(player, "problem") as ProblemStrip
        problem.show(Problem.PLAYBACK, "الصوت وقف: مقدرناش نفتح السماعة، جرّب تقفل أي تطبيق صوت تاني") {}
        idle()
        check(activity, "$phone editor with a problem")
        problem.clear()
        problem.show(Problem.ORIGINAL, "الملف الأصلي مش موجود (اتمسح أو اتنقل؟). تقدر تكمّل دلوقتي من اللي اتقرا، بس متمسحش حاجة تانية", "دوّر عليه") {}
        idle()
        check(activity, "$phone editor with the original gone")
        problem.clear()
        idle()
        click(activity, "جاهز")
        val presets = ShadowAlertDialog.getLatestAlertDialog()
        if (presets == null || !presets.isShowing) {
            problems += "$phone: the presets do not open"
        } else {
            check(activity, "$phone presets", presets.window!!.decorView)
            presets.dismiss()
            idle()
        }
        // Wave, both, spectrogram: the button goes round and nothing else moves
        var name = "موجة"
        for ((item, next) in listOf(2 to "اتنين", 1 to "طيف", 0 to "موجة")) {
            click(activity, "$name ▾")
            val menu = ShadowPopupMenu.getLatestPopupMenu()
            if (menu == null || !shadowOf(menu).isShowing) {
                problems += "$phone: the menu of views does not open"
                break
            }
            menu.menu.performIdentifierAction(item, 0)
            menu.dismiss()
            idle()
            name = next
            check(activity, "$phone editor showing '$name'")
        }
        // Selecting and editing must not move the wave under the finger
        if (waves.distinct().size > 1) problems += "$phone: the wave changes height: $waves"
        controller.pause().stop().destroy()
    }

    private inline fun <reified T : Activity> show(name: String, intent: Intent? = null, then: (T) -> Unit) {
        val controller = Robolectric.buildActivity(T::class.java, intent).setup()
        idle()
        check(controller.get(), name)
        then(controller.get())
        controller.pause().stop().destroy()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun field(owner: Any, name: String): Any? =
        owner.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(owner)

    private fun set(owner: Any, name: String, value: Any) =
        owner.javaClass.getDeclaredField(name).apply { isAccessible = true }.set(owner, value)

    private fun everything(view: View): Sequence<View> = sequence {
        if (view.visibility != View.VISIBLE) return@sequence
        yield(view)
        if (view is ViewGroup) for (i in 0 until view.childCount) yieldAll(everything(view.getChildAt(i)))
    }

    private fun click(activity: Activity, label: String) {
        val button = everything(activity.window.decorView)
            .filterIsInstance<TextView>().firstOrNull { it.isClickable &&
                // A button that shows a sign carries its name for the reader of the screen
                it.text.toString().ifEmpty { it.contentDescription?.toString().orEmpty() }.endsWith(label) }
        if (button == null) {
            problems += "no button '$label'"
            return
        }
        button.performClick()
        idle()
    }

    private fun check(activity: Activity, screen: String, root: View = activity.window.decorView) {
        shot(screen, root)
        val bounds = Rect(0, 0, root.width, root.height)
        val dp = activity.resources.displayMetrics.density
        val views = everything(root).toList()
        val targets = views.filter { it is Button || (it is TextView && it.isClickable && !it.isTextSelectable) }
        val free = ArrayList<Pair<String, Rect>>()
        for (view in targets) {
            val label = (view as TextView).text.toString().replace('\n', ' ')
                .ifEmpty { view.contentDescription?.toString().orEmpty() }
            // The log button of debug builds is small on purpose; what it covers still counts
            if (label != "LOG" && (view.width < 32 * dp || view.height < 32 * dp)) {
                problems += "$screen: '$label' is ${(view.width / dp).toInt()}x${(view.height / dp).toInt()}dp"
                continue
            }
            val lines = view.layout
            if (lines != null && view.text.isNotEmpty()) {
                if (lines.height + view.compoundPaddingTop + view.compoundPaddingBottom > view.height + 2) {
                    problems += "$screen: '$label' does not fit its height"
                }
                val text = view.text.toString()
                val broken = (1 until lines.lineCount).any {
                    val at = lines.getLineStart(it)
                    at > 0 && !text[at - 1].isWhitespace()
                }
                if (broken) problems += "$screen: '$label' breaks inside a word"
                if (view.maxLines == 1 && lines.lineCount > 1) problems += "$screen: '$label' needs more than its one line"
            }
            // What scrolls may reach past the screen
            if (generateSequence(view.parent) { it.parent }.any { it is ScrollView || it is HorizontalScrollView }) continue
            val place = Rect()
            view.getGlobalVisibleRect(place)
            if (!bounds.contains(place) || place.width() < view.width || place.height() < view.height) {
                problems += "$screen: '$label' is off the screen or cut: $place of ${view.width}x${view.height}"
            }
            free += label to place
        }
        // Back where reading starts, and the log button in the corner kept for it
        for ((label, place) in free) {
            if ((label == "رجوع" && screen.contains("editor") || label == "LOG") && place.centerX() < root.width / 2) {
                problems += "$screen: '$label' is on the left"
            }
        }
        for (i in free.indices) for (j in i + 1 until free.size) {
            if (Rect.intersects(free[i].second, free[j].second)) {
                problems += "$screen: '${free[i].first}' and '${free[j].first}' overlap"
            }
        }
        for (wave in views.filterIsInstance<TimelineView>()) {
            waves += wave.height
            // The bars cannot shrink under a finger, so a tiny screen leaves the wave less
            val share = if (activity.resources.configuration.smallestScreenWidthDp < 360) 0.38 else 0.5
            if (wave.height < share * root.height) problems += "$screen: the wave has less than $share of the height"
            println("SCREENS $screen: wave ${(wave.height / dp).toInt()} of ${(root.height / dp).toInt()}dp")
            if (wave.height < 110 * dp) problems += "$screen: the wave is only ${(wave.height / dp).toInt()}dp high"
        }
    }
}
