package com.biskyt.mytvlauncher.ui

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.setValue

/** The launcher's screens. */
enum class Screen {
    HOME,
    SETTINGS,
    ACCENT,
    HOME_ROWS,
    ROW_ORDER,
    BACKUP,
    SPEAKER_WAKE,
    ALL_APPS,
    RECENTS,
}

/** The screens open, Home at the bottom. */
class Navigator {
    private val stack = mutableStateListOf(Screen.HOME)

    val top: Screen get() = stack.last()

    fun open(screen: Screen) {
        stack.add(screen)
    }

    /** Closes the top screen. Back does not leave Home. */
    fun back() {
        if (stack.size > 1) stack.removeAt(stack.lastIndex)
    }

    /** Home was pressed: back to Home. */
    fun home() {
        while (stack.size > 1) stack.removeAt(stack.lastIndex)
    }

    /**
     * When Home was last reset, in ms of the device's uptime (0: never): Home pressed once while Home was in front (the
     * owner, 2026-11-17). Home then shows its start again (see LocalHomeReset). A time, not a count: a list's saved
     * state outlives the activity, and with it this navigator, and a time is still later than the one it saved.
     */
    var homeReset by mutableLongStateOf(0L)
        private set

    /** Home was pressed once while Home was in front: Home goes back to its start. */
    fun resetHome(atMs: Long = SystemClock.uptimeMillis()) {
        homeReset = atMs
    }

    /**
     * When the recent apps were last opened, in ms of the device's uptime: each double Home press, also when they were
     * open already behind an app. Each opening shows them afresh (see Screens in AppRoot.kt).
     */
    var recentsOpened by mutableLongStateOf(0L)
        private set

    /** Home was pressed twice: the recent apps over Home. */
    fun recents(atMs: Long = SystemClock.uptimeMillis()) {
        home()
        open(Screen.RECENTS)
        recentsOpened = atMs
    }
}
