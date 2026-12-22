package com.biskyt.mytvlauncher.ui

import android.view.KeyEvent
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.biskyt.mytvlauncher.MainActivity
import com.biskyt.mytvlauncher.container
import com.biskyt.mytvlauncher.testutil.FakeWatchNext
import com.biskyt.mytvlauncher.testutil.addItemOptions
import com.biskyt.mytvlauncher.testutil.createUiComposeRule
import com.biskyt.mytvlauncher.testutil.idleFrames
import com.biskyt.mytvlauncher.testutil.otherThreads
import com.biskyt.mytvlauncher.testutil.screen
import com.biskyt.mytvlauncher.testutil.sendKey
import com.biskyt.mytvlauncher.testutil.topRoot
import com.biskyt.mytvlauncher.testutil.waitAdvancingClock
import com.biskyt.mytvlauncher.testutil.waitForText
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

@RunWith(AndroidJUnit4::class)
class ContinueWatchingUiTest {
    @get:Rule val rule = createUiComposeRule<MainActivity>()

    private fun shown(description: String) = rule.onAllNodes(hasContentDescription(description)).fetchSemanticsNodes().isNotEmpty()

    /**
     * Waits for [description] on screen; on a timeout, says what Home had: the screen, the row's setting, the
     * permission, the saved and shown items, the reads and the other threads.
     */
    private fun waitShown(description: String) = try {
        rule.waitAdvancingClock { shown(description) }
    } catch (e: ComposeTimeoutException) {
        val c = rule.activity.container
        val state = "shown setting=${c.watchNextShown.value} allowed=${c.watchNext.allowed.value} " +
            "fake allowed=${FakeWatchNext.allowed} reads=${FakeWatchNext.reads} watching=${FakeWatchNext.watching} " +
            "saved=${runBlocking { c.db.watchNext().all() }.map { it.title }} shown items=${c.watchNextItems.value?.map { it.title }} " +
            "apps=${c.shownApps.value?.size}"
        throw AssertionError("'$description' not shown. $state\nScreen:\n${rule.screen()}\nThreads:\n${otherThreads()}", e)
    }

    private fun width(description: String) = rule.onNodeWithContentDescription(description).fetchSemanticsNode().size.width

    @Test
    fun `the row shows the items newest first, as poster and wide cards, and the first has focus`() {
        waitShown(FakeWatchNext.film.title)
        waitShown(FakeWatchNext.episode.title)
        rule.waitForText("Continue watching")
        // A poster is 124 wide, a wide card 331: the wide card is more than twice as wide.
        assertTrue(width(FakeWatchNext.episode.title) > 2 * width(FakeWatchNext.film.title))
        rule.waitAdvancingClock { runCatching { rule.onNodeWithContentDescription(FakeWatchNext.film.title).assertIsFocused() }.isSuccess }
    }

    @Test
    fun `a card shows the season, episode and time left in place of the episode's name`() {
        FakeWatchNext.items = listOf(
            // 21 minutes 10 seconds left: rounded up.
            FakeWatchNext.episode.copy(season = "1", episode = "2", leftMs = 21 * 60_000L + 10_000),
            FakeWatchNext.film.copy(subtitle = "Director's cut", leftMs = 65 * 60_000L),
            FakeWatchNext.film.copy(key = "plain", title = "Cosmos Laundromat", subtitle = "Pilot")
        )
        runBlocking { rule.activity.container.watchNext.read() }
        rule.waitForText("S1E2 22m")
        rule.waitForText("1h 5m")
        rule.waitForText("Pilot")
        assertTrue(rule.onAllNodes(hasText("Part 2")).fetchSemanticsNodes().isEmpty())
        assertTrue(rule.onAllNodes(hasText("Director's cut")).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun `Menu on an item opens its options, and Hide this item takes it off the row`() {
        rule.waitAdvancingClock { runCatching { rule.onNodeWithContentDescription(FakeWatchNext.film.title).assertIsFocused() }.isSuccess }
        rule.sendKey(KeyEvent.KEYCODE_MENU, KeyEvent.ACTION_DOWN)
        rule.sendKey(KeyEvent.KEYCODE_MENU, KeyEvent.ACTION_UP)
        rule.waitForText("Hide this item")
        rule.onNode(hasText("Hide this item")).performClick()
        rule.waitAdvancingClock { !shown(FakeWatchNext.film.title) }
        assertTrue(shown(FakeWatchNext.episode.title))
    }

    @Test
    fun `Menu on an item of an app with its own options opens the app's menu, not the launcher's`() {
        val action = rule.activity.addItemOptions(FakeWatchNext.film.packageName)
        rule.waitAdvancingClock { runCatching { rule.onNodeWithContentDescription(FakeWatchNext.film.title).assertIsFocused() }.isSuccess }
        rule.sendKey(KeyEvent.KEYCODE_MENU, KeyEvent.ACTION_DOWN)
        rule.sendKey(KeyEvent.KEYCODE_MENU, KeyEvent.ACTION_UP)
        val started = shadowOf(rule.activity.application).nextStartedActivity
        assertEquals(action, started.action)
        assertEquals(FakeWatchNext.film.packageName, started.`package`)
        assertEquals("film", started.getStringExtra("key"))
        rule.idleFrames()
        assertTrue(rule.onAllNodes(hasText("Hide this item")).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun `with the row off in Settings, Home has no row and nothing is read or watched`() {
        val container = rule.activity.container
        waitShown(FakeWatchNext.film.title)
        runBlocking { container.settings.setWatchNextShown(false) }
        rule.waitAdvancingClock { !shown(FakeWatchNext.film.title) }
        assertFalse(FakeWatchNext.watching)
        val reads = FakeWatchNext.reads
        container.watchNext.refresh()
        runBlocking { container.watchNext.read() }
        assertEquals(reads, FakeWatchNext.reads)
        assertTrue(runBlocking { container.db.watchNext().all() }.isEmpty())
    }

    @Test
    fun `an app turned off in Home rows takes its items off the row`() {
        val container = rule.activity.container
        waitShown(FakeWatchNext.episode.title)
        rule.onNodeWithContentDescription("Launcher settings").performClick()
        rule.waitForText("Home rows")
        rule.onNode(hasText("Home rows")).performClick()
        rule.waitForText("Music")
        // The first "Music": Continue watching's switch (the second heads Music's channels).
        rule.onAllNodes(hasText("Music")).onFirst().performClick()
        rule.waitAdvancingClock { runBlocking { container.watchNextItems.value?.map { it.title } } == listOf(FakeWatchNext.film.title) }
    }

    @Test
    fun `the row shows 30 items, and Most items in Home rows changes that`() {
        val container = rule.activity.container
        FakeWatchNext.items =
            (0 until 45).map { FakeWatchNext.film.copy(key = "film/$it", title = "Film $it", lastEngagementMs = 100L - it) }
        runBlocking { container.watchNext.read() }
        rule.waitAdvancingClock { container.watchNextItems.value?.size == 30 }
        rule.onNodeWithContentDescription("Launcher settings").performClick()
        rule.waitForText("Home rows")
        rule.onNode(hasText("Home rows")).performClick()
        rule.waitForText("◀ 30 ▶")
        rule.onNode(hasText("Most items")).performClick()
        rule.waitForText("◀ 35 ▶")
        rule.waitAdvancingClock { container.watchNextItems.value?.size == 35 }
        assertEquals("Film 34", container.watchNextItems.value?.last()?.title)
    }

    @Test
    fun `Landscape cards in Home rows makes the wide cards two posters wide, and leaves the posters`() {
        waitShown(FakeWatchNext.film.title)
        waitShown(FakeWatchNext.episode.title)
        val poster = width(FakeWatchNext.film.title)
        assertEquals(331f / 124, width(FakeWatchNext.episode.title) / poster.toFloat(), 0.02f)
        rule.onNodeWithContentDescription("Launcher settings").performClick()
        rule.waitForText("Home rows")
        rule.onNode(hasText("Home rows")).performClick()
        listOf("Full size", "Crop", "Blur", "Squash").forEach {
            rule.waitForText("◀ $it ▶")
            rule.onNode(hasText("Landscape cards")).performClick()
        }
        // Round to the start, then one on.
        rule.waitForText("◀ Full size ▶")
        rule.onNode(hasText("Landscape cards")).performClick()
        rule.waitForText("◀ Crop ▶")
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForText("Backup & restore")
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        waitShown(FakeWatchNext.episode.title)
        // Two posters and the space between them.
        assertEquals(262f / 124, width(FakeWatchNext.episode.title) / poster.toFloat(), 0.02f)
        assertEquals(poster, width(FakeWatchNext.film.title))
    }

    @Test
    fun `without the permission, the row asks for it`() {
        FakeWatchNext.allowed = false
        rule.activityRule.scenario.recreate()
        rule.waitForText("Allow Continue watching")
        assertFalse(shown(FakeWatchNext.film.title))
        rule.topRoot()
    }

    @Test
    fun `a permission given outside the launcher is read on the return to Home`() {
        waitShown(FakeWatchNext.film.title)
        FakeWatchNext.allowed = false
        // A read without the permission deletes the saved items.
        runBlocking { rule.activity.container.watchNext.read() }
        rule.activityRule.scenario.recreate()
        rule.waitForText("Allow Continue watching")
        // Given with adb or in Android settings, then back to Home: the items are read again.
        FakeWatchNext.allowed = true
        rule.activityRule.scenario.recreate()
        waitShown(FakeWatchNext.film.title)
    }
}
