package com.biskyt.mytvlauncher.ui

import android.content.Intent
import android.view.KeyEvent
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.biskyt.mytvlauncher.MainActivity
import com.biskyt.mytvlauncher.container
import com.biskyt.mytvlauncher.core.recents.AppUse
import com.biskyt.mytvlauncher.testutil.FakeApps
import com.biskyt.mytvlauncher.testutil.FakeRecents
import com.biskyt.mytvlauncher.testutil.FakeWatchNext
import com.biskyt.mytvlauncher.testutil.createUiComposeRule
import com.biskyt.mytvlauncher.testutil.sendKey
import com.biskyt.mytvlauncher.testutil.waitAdvancingClock
import com.biskyt.mytvlauncher.testutil.waitForText
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** 0.3.0: hide, show and move apps, All apps, and the recent apps on a double Home press. */
@RunWith(AndroidJUnit4::class)
class AppsUiTest {
    @get:Rule val rule = createUiComposeRule<MainActivity>()

    private fun shown(description: String) = rule.onAllNodes(hasContentDescription(description)).fetchSemanticsNodes().isNotEmpty()

    /** Home with no Continue watching, so that the first app has focus. */
    private fun appsFirst() {
        FakeWatchNext.items = emptyList()
        runBlocking { rule.activity.container.watchNext.read() }
        rule.waitAdvancingClock { runCatching { rule.onNodeWithContentDescription("Browser").assertIsFocused() }.isSuccess }
    }

    private fun press(code: Int) {
        rule.sendKey(code, KeyEvent.ACTION_DOWN)
        rule.sendKey(code, KeyEvent.ACTION_UP)
    }

    private fun homeOrder() = runBlocking { rule.activity.container.db.appPlaces().all() }.filter { !it.hidden }.map { it.label }

    @Test
    fun `an app hidden from Home stays in All apps, and shows on Home again from there`() {
        appsFirst()
        press(KeyEvent.KEYCODE_MENU)
        rule.waitForText("Remove from favourite apps")
        rule.onNode(hasText("Remove from favourite apps")).performClick()
        rule.waitAdvancingClock { !shown("Browser") }

        // The top bar button and the tile at the end of the apps row both open All apps.
        rule.onAllNodes(hasContentDescription("All apps")).onFirst().performClick()
        rule.waitAdvancingClock { shown("Browser") }
        // A heart on each app on Home: not on Browser.
        val hearts = { rule.onAllNodes(hasContentDescription("Favourite app")).fetchSemanticsNodes().size }
        rule.waitAdvancingClock { hearts() == 3 }
        rule.waitAdvancingClock { runCatching { rule.onNodeWithContentDescription("Browser").assertIsFocused() }.isSuccess }
        press(KeyEvent.KEYCODE_MENU)
        rule.waitForText("Add to favourite apps")
        rule.onNode(hasText("Add to favourite apps")).performClick()
        rule.waitAdvancingClock { runBlocking { rule.activity.container.db.appPlaces().all() }.none { it.hidden } }
        rule.waitAdvancingClock { hearts() == 4 }
    }

    private fun focused(description: String) = runCatching { rule.onNodeWithContentDescription(description).assertIsFocused() }.isSuccess

    /** Removes the app with focus from Home, through its options. */
    private fun removeFocusedApp(label: String) {
        press(KeyEvent.KEYCODE_MENU)
        rule.waitForText("Remove from favourite apps")
        rule.onNode(hasText("Remove from favourite apps")).performClick()
        rule.waitAdvancingClock { !shown(label) }
    }

    @Test
    fun `an app removed from Home gives the focus to the next app, not to Continue watching`() {
        // Continue watching above the apps: the focus went up there before (the owner, 2026-11-22).
        rule.waitAdvancingClock { focused(FakeWatchNext.film.title) }
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        rule.waitAdvancingClock { focused("Music") }
        removeFocusedApp("Music")
        rule.waitAdvancingClock { focused("Settings") }
        // The last app: the All apps tile after it takes the focus.
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        rule.waitAdvancingClock { focused("Videos") }
        removeFocusedApp("Videos")
        rule.waitAdvancingClock { rule.onAllNodes(hasContentDescription("All apps")).fetchSemanticsNodes().size == 2 }
        rule.waitAdvancingClock { runCatching { rule.onAllNodes(hasContentDescription("All apps"))[1].assertIsFocused() }.isSuccess }
    }

    @Test
    fun `Move then Right moves the app one place, and OK saves the order`() {
        appsFirst()
        press(KeyEvent.KEYCODE_MENU)
        rule.waitForText("Move")
        rule.onNode(hasText("Move")).performClick()
        rule.waitForText("Left and Right move Browser")
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        rule.waitAdvancingClock { homeOrder().take(2) == listOf("Music", "Browser") }
        assertEquals(listOf("Music", "Browser", "Settings", "Videos"), homeOrder())
    }

    @Test
    fun `Home pressed twice opens the recent apps, most recent first`() {
        openRecents()
        val tiles = rule.onAllNodes(hasContentDescription("Music") or hasContentDescription("Videos")).fetchSemanticsNodes()
        assertEquals(
            listOf("Music", "Videos"),
            tiles.sortedBy {
                it.boundsInRoot.left
            }.map { it.config[SemanticsProperties.ContentDescription].single() }
        )
    }

    @Test
    fun `each double Home press gives the previous app focus, also with the recent apps open already`() {
        openRecents()
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        rule.waitAdvancingClock { runCatching { rule.onNodeWithContentDescription("Music").assertIsFocused() }.isSuccess }
        // Home twice again, with frames between the presses as on a TV: Videos, the previous app, again.
        rule.waitAdvancingClock(stepMs = 600) { true }
        pressHomeTwiceWithFrames()
        rule.waitAdvancingClock { runCatching { rule.onNodeWithContentDescription("Videos").assertIsFocused() }.isSuccess }
    }

    @Test
    fun `after a switch to the previous app, the next double Home press gives the other app focus`() {
        openRecents()
        // Videos opened from the recent apps: it is the most recent now, and Music the previous app.
        FakeRecents.uses = listOf(AppUse(FakeApps.music.packageName, 2), AppUse(FakeApps.videos.packageName, 3))
        rule.waitAdvancingClock(stepMs = 600) { true }
        pressHomeTwiceWithFrames()
        rule.waitAdvancingClock { runCatching { rule.onNodeWithContentDescription("Music").assertIsFocused() }.isSuccess }
    }

    @Test
    fun `with one recent app, that app has focus`() {
        FakeRecents.uses = listOf(AppUse(FakeApps.music.packageName, 2))
        openRecents(focused = "Music")
    }

    @Test
    fun `Menu on a recent app opens its options, with no Move`() {
        openRecents()
        press(KeyEvent.KEYCODE_MENU)
        rule.waitForText("App info")
        assertTrue(rule.onAllNodes(hasText("Move")).fetchSemanticsNodes().isEmpty())
        rule.onNode(hasText("Remove from favourite apps")).performClick()
        rule.waitAdvancingClock { runBlocking { rule.activity.container.db.appPlaces().all() }.any { it.label == "Videos" && it.hidden } }
    }

    @Test
    fun `the tile under the recent apps opens All apps`() {
        openRecents()
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        rule.waitAdvancingClock { runCatching { rule.onNodeWithContentDescription("All apps").assertIsFocused() }.isSuccess }
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        // All apps in place of Recent apps: its grid has every app, and Browser is not a recent app.
        rule.waitAdvancingClock { rule.onAllNodes(hasText("Recent apps")).fetchSemanticsNodes().isEmpty() && shown("Browser") }
    }

    @Test
    fun `Back from All apps, twice, gives the All apps tile focus again, also with a slow read`() {
        openRecents()
        // A read slower than the few frames that the return of focus waits for its item.
        FakeRecents.readMs = 300
        repeat(2) {
            press(KeyEvent.KEYCODE_DPAD_DOWN)
            rule.waitAdvancingClock { runCatching { rule.onNodeWithContentDescription("All apps").assertIsFocused() }.isSuccess }
            press(KeyEvent.KEYCODE_DPAD_CENTER)
            rule.waitAdvancingClock { rule.onAllNodes(hasText("Recent apps")).fetchSemanticsNodes().isEmpty() }
            rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
            rule.waitForText("Recent apps")
            rule.waitAdvancingClock { runCatching { rule.onNodeWithContentDescription("All apps").assertIsFocused() }.isSuccess }
            press(KeyEvent.KEYCODE_DPAD_UP)
        }
    }

    @Test
    fun `without usage access, the recent apps say how to give it`() {
        FakeRecents.allowed = false
        rule.waitAdvancingClock { shown(FakeApps.videos.label) }
        pressHome()
        pressHome()
        rule.waitForText("Allow usage access")
        rule.waitForText("appops set")
    }

    /** Home pressed twice: the recent apps (Music, then Videos), with focus on the previous app, Videos. */
    private fun openRecents(focused: String = "Videos") {
        rule.waitAdvancingClock { shown(FakeApps.videos.label) }
        pressHome()
        pressHome()
        rule.waitForText("Recent apps")
        rule.waitAdvancingClock { runCatching { rule.onNodeWithContentDescription(focused).assertIsFocused() }.isSuccess }
    }

    /** Two Home presses with frames between them, as on a TV (Home shows for a moment after the first). */
    private fun pressHomeTwiceWithFrames() {
        pressHome()
        repeat(3) { rule.waitAdvancingClock(stepMs = 16) { true } }
        pressHome()
    }

    private fun pressHome() = rule.runOnUiThread {
        rule.activity.takeIntent(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME))
    }
}
