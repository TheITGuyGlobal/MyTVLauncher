package com.biskyt.iplayercheck

import android.content.Intent
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
class SmokeTest {
    private fun all(v: View): List<View> = listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { all(v.getChildAt(it)) } else emptyList()

    @Test
    fun eachButtonWorks() {
        val shared = Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_TEXT, "Look https://www.bbc.co.uk/iplayer/episode/m000abcd/a-show?x=secret")
        val activity = Robolectric.buildActivity(MainActivity::class.java, shared).setup().get()
        val views = all(activity.window.decorView)
        assertTrue(views.filterIsInstance<EditText>().single().text.contains("m000abcd"))
        val buttons = views.filterIsInstance<Button>()
        buttons.filter { it.text != "Clear the report" }.forEach { it.performClick() }
        buttons.first { it.text.startsWith("Stop") }.performClick()
        val report = Report.read(activity)
        println(report)
        assertTrue(report.contains("RECORDING ends"))
        assertTrue(report.contains("bbc://iplayer/playback/episode/m000abcd"))
        assertTrue(!report.contains("secret"))
    }

    @Test
    fun theLinksOfAnAppAreRead() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        val found = Apps.describe(app, app.packageName)
        println(found)
        assertTrue(!found.contains("could not read"))
    }

    @Test
    fun theWebsiteOpensAndThePointerMoves() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        shadowOf(app.packageManager).setSystemFeature(android.content.pm.PackageManager.FEATURE_LEANBACK, true)
        val c = Robolectric.buildActivity(WebActivity::class.java).setup()
        for (key in listOf(KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_CENTER)) {
            c.get().dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
            c.get().dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
        }
        c.pause().resume().pause().stop().destroy()
    }
}
