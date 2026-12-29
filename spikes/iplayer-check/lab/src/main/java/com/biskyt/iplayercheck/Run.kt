package com.biskyt.iplayercheck

import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.view.WindowManager
import android.view.WindowManager.LayoutParams

/** The checks, in the order that they run. */
enum class Step { OFF, NOTIFICATIONS, USAGE, OVERLAY, WEBSITE, IPLAYER, LINK_WEB, LINK_BROWSE, LINK_PLAYBACK, LINK_EPISODE, DONE }

/**
 * Where the run is, and the clock that ends a check while another app is in front. The place is saved, so that the
 * run goes on after Android ended this app in the background.
 */
object Run {
    private const val TICK_MS = 5_000L
    private const val LINK_MS = 20_000L
    private const val PLAY_TICKS = 12 // A minute of play.
    private const val MOST_TICKS = 60 // Five minutes in all.
    private val handler = Handler(Looper.getMainLooper())

    private fun prefs(context: Context) = context.getSharedPreferences("run", 0)

    fun step(context: Context) = Step.valueOf(prefs(context).getString("step", null) ?: Step.OFF.name)

    /** When the check that runs now began, or 0 when it has not begun. */
    fun began(context: Context) = prefs(context).getLong("began", 0)

    fun goTo(context: Context, step: Step) {
        handler.removeCallbacksAndMessages(null)
        prefs(context).edit().putString("step", step.name).putLong("began", 0).apply()
    }

    fun begin(context: Context) = prefs(context).edit().putLong("began", System.currentTimeMillis()).apply()

    fun next(context: Context) = goTo(context, Step.entries[step(context).ordinal + 1])

    /** The episode for the link checks: the one played on the website, or one shared from iPlayer. */
    var Context.episode: String?
        get() = prefs(this).getString("episode", null)
        set(id) = prefs(this).edit().putString("episode", id).apply()

    fun episodeIn(address: String?): String? =
        Regex("/iplayer/episode/([a-z0-9]+)").find(address.orEmpty())?.groupValues?.get(1)

    fun afterLink(context: Context) {
        handler.postDelayed(
            {
                // Before the come back: a player can stop when it loses the front.
                val players = Listener.sessions(context).map { "${it.packageName} state=${it.playbackState?.state} at ${Listener.position(it.playbackState)}" }
                Report.add(context, "With the link open, players: $players")
                comeBack(context)
            },
            LINK_MS,
        )
    }

    private var awake: View? = null

    /** Nobody touches the screen during the links, and a locked phone would stop the run. */
    fun keepScreenOn(context: Context) {
        if (awake != null || !Settings.canDrawOverlays(context)) return
        val flags = LayoutParams.FLAG_KEEP_SCREEN_ON or LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_NOT_TOUCHABLE
        val view = View(context)
        context.getSystemService(WindowManager::class.java)
            .addView(view, LayoutParams(1, 1, LayoutParams.TYPE_APPLICATION_OVERLAY, flags, PixelFormat.TRANSLUCENT))
        awake = view
    }

    fun letScreenSleep(context: Context) {
        awake?.let { context.applicationContext.getSystemService(WindowManager::class.java).removeView(it) }
        awake = null
    }

    /** Comes back when iPlayer has played for a minute, or after five minutes. */
    fun afterPlay(context: Context) {
        val iplayer = Apps.find(context)
        var played = 0
        var ticks = 0
        handler.postDelayed(
            object : Runnable {
                override fun run() {
                    ticks++
                    val playing = Listener.sessions(context).any {
                        it.playbackState?.state == PlaybackState.STATE_PLAYING && (iplayer.isEmpty() || it.packageName in iplayer)
                    }
                    if (playing) played++
                    if (played >= PLAY_TICKS || ticks >= MOST_TICKS) comeBack(context) else handler.postDelayed(this, TICK_MS)
                }
            },
            TICK_MS,
        )
    }

    /** Android allows this from the background only with "Display over other apps". Without it, the user comes back. */
    private fun comeBack(context: Context) {
        context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
