package com.biskyt.iplayercheck

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.notification.NotificationListenerService

/**
 * Android lets an app read the media sessions only with notification access, so this service exists. It reads no
 * notifications. While the recording is on, it notes what each player says, every 2 seconds, when something changed.
 */
class Listener : NotificationListenerService() {
    private val handler = Handler(Looper.getMainLooper())
    private val last = mutableMapOf<String, String>()
    private var lastPositionAt = 0L

    private val look = object : Runnable {
        override fun run() {
            if (recordingSince(this@Listener) > 0) note() else last.clear()
            handler.postDelayed(this, EVERY_MS)
        }
    }

    override fun onListenerConnected() {
        handler.removeCallbacks(look)
        handler.post(look)
    }

    override fun onListenerDisconnected() = handler.removeCallbacks(look)

    override fun onDestroy() {
        handler.removeCallbacks(look)
        super.onDestroy()
    }

    private fun note() {
        val sessions = sessions(this)
        changed("count", "Media sessions now: ${sessions.map { it.packageName }}")
        val positionDue = SystemClock.elapsedRealtime() - lastPositionAt > POSITION_EVERY_MS
        if (positionDue) lastPositionAt = SystemClock.elapsedRealtime()
        for (s in sessions) {
            val isNew = changed("${s.packageName}/${s.tag}", describe(s))
            if (isNew || positionDue && s.playbackState?.state == PlaybackState.STATE_PLAYING) {
                Report.add(this, "  ${s.packageName}: position ${position(s.playbackState)}")
            }
        }
    }

    private fun changed(key: String, text: String): Boolean {
        val isNew = last.put(key, text) != text
        if (isNew) Report.add(this, text)
        return isNew
    }

    companion object {
        private const val EVERY_MS = 2_000L
        private const val POSITION_EVERY_MS = 20_000L
        private const val PREFS = "check"
        private const val SINCE = "recording_since"

        fun recordingSince(context: Context) = context.getSharedPreferences(PREFS, 0).getLong(SINCE, 0)
        fun setRecordingSince(context: Context, at: Long) =
            context.getSharedPreferences(PREFS, 0).edit().putLong(SINCE, at).apply()

        /** The players now; none without notification access. */
        fun sessions(context: Context): List<MediaController> = try {
            context.getSystemService(MediaSessionManager::class.java).getActiveSessions(name(context))
        } catch (_: SecurityException) {
            emptyList()
        }

        fun name(context: Context) = ComponentName(context, Listener::class.java)

        /** The place now: a session gives a place and the time of it, not a place that moves. */
        fun position(state: PlaybackState?): String {
            state ?: return "none"
            val since = if (state.state == PlaybackState.STATE_PLAYING && state.lastPositionUpdateTime > 0) {
                ((SystemClock.elapsedRealtime() - state.lastPositionUpdateTime) * state.playbackSpeed).toLong()
            } else {
                0
            }
            return "${(state.position + since) / 1000} s"
        }

        fun describe(s: MediaController): String = buildString {
            append("SESSION ${s.packageName} tag=${s.tag} opens=${s.sessionActivity != null}\n")
            append("    state=${s.playbackState?.state} (3 is playing, 2 is paused) actions=${s.playbackState?.actions}\n")
            val meta = s.metadata
            if (meta == null) append("    no metadata") else {
                append("    length=${meta.getLong(MediaMetadata.METADATA_KEY_DURATION) / 1000} s")
                for (key in meta.keySet().sorted()) {
                    val value = meta.getText(key) ?: continue
                    append("\n    ${key.substringAfterLast('.')}=$value")
                }
            }
        }
    }
}
