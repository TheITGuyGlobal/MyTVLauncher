package com.biskyt.iplayercheck

import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSettings
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
class SmokeTest {
    private val app = RuntimeEnvironment.getApplication()

    private fun all(v: View): List<View> =
        listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { all(v.getChildAt(it)) } else emptyList()

    private fun ActivityController<MainActivity>.press(text: String) =
        all(get().window.decorView).filterIsInstance<Button>().first { it.visibility == View.VISIBLE && it.text == text }.performClick()

    /** Another app came to the front, then this one again. */
    private fun ActivityController<MainActivity>.leaveAndReturn() = pause().stop().start().resume()

    private fun installIPlayer() {
        val pm = shadowOf(app.packageManager)
        val screen = ComponentName("bbc.iplayer.android", "bbc.iplayer.Main")
        pm.addActivityIfNotPresent(screen)
        pm.addIntentFilterForActivity(screen, IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) })
        pm.addIntentFilterForActivity(
            screen,
            IntentFilter(Intent.ACTION_VIEW).apply {
                addCategory(Intent.CATEGORY_DEFAULT)
                addDataScheme("bbc")
                addDataScheme("https")
            },
        )
    }

    private fun toIPlayerStep(c: ActivityController<MainActivity>) {
        c.press("Run all the checks")
        while (Run.step(app) != Step.WEBSITE) c.press("Skip this check")
        c.press("Open the website")
        c.leaveAndReturn()
        assertEquals(Step.IPLAYER, Run.step(app))
    }

    @Test
    fun theRunGoesToItsEndByItself() {
        installIPlayer()
        val c = Robolectric.buildActivity(MainActivity::class.java).setup()
        toIPlayerStep(c)
        ShadowSettings.setCanDrawOverlays(true)
        c.press("Open iPlayer")
        assertEquals("bbc.iplayer.android", started()?.component?.packageName)
        // An episode shared from iPlayer, which also comes back here.
        c.pause().newIntent(Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_TEXT, "https://www.bbc.co.uk/iplayer/episode/m000abcd/a?x=secret")).resume()
        val links = mutableListOf<String?>()
        while (Run.step(app) != Step.DONE) {
            links += started()?.dataString
            // The clock brings the app back.
            shadowOf(Looper.getMainLooper()).idleFor(21, TimeUnit.SECONDS)
            assertEquals(MainActivity::class.java.name, started()?.component?.className)
            c.leaveAndReturn()
        }
        assertEquals(4, links.size)
        assertEquals(0L, Listener.recordingSince(app))
        assertEquals("https://www.bbc.co.uk/iplayer/episode/m000abcd", links[0])
        val report = Report.read(app)
        println(report)
        assertTrue(report.contains("RESULT LINK_EPISODE"))
        assertFalse(report.contains("secret"))
        c.press("Share the file")
    }

    @Test
    fun theRunEndsWithNoIPlayerApp() {
        val c = Robolectric.buildActivity(MainActivity::class.java).setup()
        toIPlayerStep(c)
        c.press("Open iPlayer")
        c.leaveAndReturn()
        assertEquals(Step.DONE, Run.step(app))
    }

    /** The newest start of an activity; the older ones are taken off too. */
    private fun started(): Intent? = generateSequence { shadowOf(app).nextStartedActivity }.toList().firstOrNull()

    @Test
    fun theLinksOfAnAppAreRead() = assertFalse(Apps.describe(app, app.packageName).contains("could not read"))

    @Test
    fun theWebsiteOpensAndThePointerMoves() {
        shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_LEANBACK, true)
        val c = Robolectric.buildActivity(WebActivity::class.java).setup()
        for (key in listOf(KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_CENTER)) {
            c.get().dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
            c.get().dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
        }
        c.pause().resume().pause().stop().destroy()
    }
}
