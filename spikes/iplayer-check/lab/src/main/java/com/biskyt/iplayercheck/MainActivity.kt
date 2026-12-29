package com.biskyt.iplayercheck

import android.app.Activity
import android.app.AppOpsManager
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.Process
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.biskyt.iplayercheck.Run.episode

/**
 * One run of every check. Each time this screen comes to the front, it ends the check that ran, notes its result and
 * goes on, as far as it can without the user.
 */
class MainActivity : Activity() {
    private lateinit var text: TextView
    private lateinit var first: Button
    private lateinit var second: Button
    private lateinit var third: Button
    private lateinit var log: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val edge = (24 * resources.displayMetrics.density).toInt()
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(edge, edge, edge, edge)
        }
        fun button() = Button(this).apply { isAllCaps = false }
        text = TextView(this).apply { textSize = 18f; setPadding(0, 0, 0, edge / 2) }
        first = button()
        second = button()
        third = button()
        log = TextView(this).apply { textSize = 12f; setPadding(0, edge, 0, 0); isFocusable = true; setTextIsSelectable(true) }
        listOf(text, first, second, third, log).forEach(column::addView)
        setContentView(ScrollView(this).apply { fitsSystemWindows = true; addView(column) })
        if (savedInstanceState == null) takeShared(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        takeShared(intent)
    }

    /** A programme shared from iPlayer: the link checks use it. */
    private fun takeShared(intent: Intent) {
        val shared = intent.takeIf { it.action == Intent.ACTION_SEND }?.getStringExtra(Intent.EXTRA_TEXT) ?: return
        val link = Regex("https?://\\S+").find(shared)?.value
        Report.add(this, "SHARED: ${if (link == null) "no link in it" else Report.plain(link)}")
        applicationContext.episode = Run.episodeIn(link) ?: return
    }

    override fun onResume() {
        super.onResume()
        goOn()
    }

    /** Ends the check that ran, then goes on to the next one that needs the user or another app. */
    private fun goOn() {
        while (true) {
            val step = Run.step(this)
            val began = Run.began(this)
            val done = when (step) {
                Step.OFF, Step.DONE -> false
                Step.NOTIFICATIONS -> notificationAccess()
                Step.USAGE -> usageAccess()
                Step.OVERLAY -> Settings.canDrawOverlays(this)
                Step.WEBSITE -> began > 0
                Step.IPLAYER -> (began > 0).also { if (it) endPlay(began) }
                else -> if (began > 0) { endLink(step, began); true } else !openLink(step)
            }
            if (!done) break
            Run.next(this)
        }
        if (Run.step(this) == Step.DONE) {
            Listener.setRecordingSince(this, 0)
            Run.letScreenSleep(this)
        }
        show()
    }

    private fun show() {
        val step = Run.step(this)
        val skip: Pair<String, () -> Unit> = "Skip this check" to {
            Report.add(this, "SKIPPED $step")
            Run.next(this)
            goOn()
        }
        val again: Pair<String, () -> Unit> = "Start again with a new file" to ::start
        when (step) {
            Step.OFF -> ask(
                "This app checks what BBC iPlayer lets another app see. It takes about 5 minutes. You choose two " +
                    "programmes to play, and the app does the rest.\n\nThe results go to a text file in Download as it runs.",
                "Run all the checks" to ::start,
            )
            Step.NOTIFICATIONS -> access(
                "1 of 5: notification access. It lets the app read what a player says: the title and the place. " +
                    "It does not read your notifications.",
                Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS, null,
                "cmd notification allow_listener ${Listener.name(this).flattenToString()}", skip,
            )
            Step.USAGE -> access(
                "2 of 5: usage access. It shows which screen opens after each link.",
                Settings.ACTION_USAGE_ACCESS_SETTINGS, null, "appops set $packageName GET_USAGE_STATS allow", skip,
            )
            Step.OVERLAY -> access(
                "3 of 5: display over other apps. It lets this app come back by itself after each check.",
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"),
                "appops set $packageName SYSTEM_ALERT_WINDOW allow", skip,
            )
            Step.WEBSITE -> ask(
                "4 of 5: the iPlayer website. Sign in, play any programme and try full screen. After a minute of play, " +
                    "the check ends by itself.\n\nIf it will not play, press Back until you are here again.",
                "Open the website" to {
                    Run.begin(this)
                    startActivity(Intent(this, WebActivity::class.java))
                },
                skip,
            )
            Step.IPLAYER -> ask(
                "5 of 5: the iPlayer app. Play any programme for a minute. This app then comes back and tests the links " +
                    "by itself: iPlayer opens a few times, so do not touch the screen.\n\nIf this app does not come back " +
                    "after a minute, open it yourself.",
                "Open iPlayer" to ::startPlay,
                skip,
            )
            Step.DONE -> ask(
                "Done. The results are in Download, in ${Report.name(this)}.\n\nRead the file, then upload it to Claude.",
                "Share the file" to ::share,
                again,
            )
            else -> ask("Testing the links. Do not touch the screen.", skip, again)
        }
        log.text = Report.read(this).takeLast(MOST_SHOWN)
    }

    private fun ask(message: String, vararg choices: Pair<String, () -> Unit>) {
        text.text = message
        listOf(first, second, third).forEachIndexed { i, button ->
            val choice = choices.getOrNull(i)
            button.visibility = if (choice == null) Button.GONE else Button.VISIBLE
            button.text = choice?.first
            button.setOnClickListener { choice?.second?.invoke() }
        }
    }

    private fun access(why: String, action: String, data: Uri?, command: String, skip: Pair<String, () -> Unit>) = ask(
        "$why\n\nTurn on \"iPlayer check\", then come back. If Android blocks it, press \"This app's page\", then ⋮ and " +
            "\"Allow restricted settings\".",
        "Open the setting" to { open(Intent(action, data), command) },
        skip,
        "This app's page" to { open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")), command) },
    )

    private fun open(intent: Intent, command: String) {
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            Report.add(this, "This device has no screen for it. Use: adb shell $command")
            show()
        } catch (_: SecurityException) {
            Report.add(this, "This device refused. Use: adb shell $command")
            show()
        }
    }

    private fun start() {
        Report.startNew(this)
        applicationContext.episode?.let { Report.add(this, "The episode for the links so far: $it") }
        Report.add(this, Apps.device(this))
        val found = Apps.find(this)
        if (found.isEmpty()) Report.add(this, "No app with BBC, iPlayer or Freeview in its name")
        found.forEach { Report.add(this, Apps.describe(this, it)) }
        Listener.setRecordingSince(this, 0)
        Run.goTo(this, Step.NOTIFICATIONS)
        goOn()
    }

    private fun startPlay() {
        Report.add(this, "RECORDING starts. Notification access=${notificationAccess()} usage access=${usageAccess()}")
        val app = Apps.find(this).sortedByDescending { "iplayer" in it }.firstNotNullOfOrNull {
            packageManager.getLaunchIntentForPackage(it) ?: packageManager.getLeanbackLaunchIntentForPackage(it)
        }
        Run.begin(this)
        Listener.setRecordingSince(this, Run.began(this))
        // With no iPlayer app that can be opened, the user opens it from Home.
        startActivity(app ?: Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        Run.afterPlay(applicationContext)
    }

    private fun endPlay(began: Long) {
        // The recording stays on for the links: a player can stop as soon as this app is in front.
        Report.add(this, "PLAY ends.${seen(began)}")
        if (usageAccess()) {
            val known = Apps.find(this)
            Apps.shownSince(this, began).map { it.first }.distinct().filter { it !in known }
                .forEach { Report.add(this, Apps.describe(this, it)) }
        }
    }

    /** Opens the link of [step] in iPlayer. False if there is nothing to wait for. */
    private fun openLink(step: Step): Boolean {
        val id = applicationContext.episode
        val address = when (step) {
            Step.LINK_BROWSE -> "bbc://iplayer/browse"
            Step.LINK_WEB -> id?.let { "https://www.bbc.co.uk/iplayer/episode/$it" }
            Step.LINK_PLAYBACK -> id?.let { "bbc://iplayer/playback/episode/$it" }
            else -> id?.let { "bbc://iplayer/episode/$it" }
        }
        if (address == null) {
            Report.add(this, "$step: not tested, as no episode was played on the website or shared")
            return false
        }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(address)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val takers = packageManager.queryIntentActivities(intent, PackageManager.MATCH_ALL).map { it.activityInfo.packageName }
        val iplayer = takers.firstOrNull { "iplayer" in it }
        Report.add(this, "$step $address: iPlayer app=$iplayer, all the apps that take it: $takers")
        if (iplayer == null) return false
        Run.begin(this)
        return try {
            startActivity(intent.setPackage(iplayer))
            Run.keepScreenOn(applicationContext)
            Run.afterLink(applicationContext)
            true
        } catch (e: ActivityNotFoundException) {
            Report.add(this, "    nothing opens it: ${e.message}")
            false
        } catch (e: SecurityException) {
            Report.add(this, "    refused: ${e.message}")
            false
        }
    }

    private fun endLink(step: Step, began: Long) =
        Report.add(this, "RESULT $step after ${(System.currentTimeMillis() - began) / 1000} s.${seen(began)}")

    /** The screens shown since [began], and what each player says now. */
    private fun seen(began: Long): String = buildString {
        append("\n    screens: ")
        append(if (usageAccess()) Apps.shownSince(this@MainActivity, began).joinToString { "${it.first} / ${it.second}" } else "no usage access")
        Listener.sessions(this@MainActivity).forEach {
            append("\n    ${Listener.describe(it)}\n    position ${Listener.position(it.playbackState)}")
        }
    }

    private fun notificationAccess() =
        getSystemService(NotificationManager::class.java).isNotificationListenerAccessGranted(Listener.name(this))

    private fun usageAccess() = getSystemService(AppOpsManager::class.java)
        .unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), packageName) == AppOpsManager.MODE_ALLOWED

    private fun share() {
        val file = Report.shared(this)
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (file != null) send.putExtra(Intent.EXTRA_STREAM, file) else send.putExtra(Intent.EXTRA_TEXT, Report.read(this).takeLast(MOST_SHARED))
        startActivity(Intent.createChooser(send, "Share the file"))
    }

    private companion object {
        /** Android refuses about 1 MB in one share as text (two bytes for each letter). */
        const val MOST_SHARED = 200_000
        const val MOST_SHOWN = 20_000
    }
}
