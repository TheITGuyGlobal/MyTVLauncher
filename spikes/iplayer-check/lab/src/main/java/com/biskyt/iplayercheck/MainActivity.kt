package com.biskyt.iplayercheck

import android.app.Activity
import android.app.AppOpsManager
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.Process
import android.provider.MediaStore
import android.provider.Settings
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private lateinit var log: TextView
    private lateinit var link: EditText
    private lateinit var record: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(24), dp(24), dp(24))
        }
        fun title(text: String) = column.addView(TextView(this).apply { this.text = text; textSize = 18f; setPadding(0, dp(16), 0, 0) })
        fun button(text: String, action: () -> Unit) = Button(this).apply {
            this.text = text
            isAllCaps = false
            setOnClickListener { action(); show() }
            column.addView(this)
        }

        title("1. The device and its iPlayer apps")
        button("Check the apps") { checkApps() }

        title("2. What iPlayer says while it plays")
        button("Give notification access") {
            openSettings(
                Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS,
                "adb shell cmd notification allow_listener ${Listener.name(this).flattenToString()}",
            )
        }
        button("Give usage access") {
            openSettings(Settings.ACTION_USAGE_ACCESS_SETTINGS, "adb shell appops set $packageName GET_USAGE_STATS allow")
        }
        record = button("") { toggleRecording() }

        title("3. Open a programme with a link")
        link = EditText(this).apply {
            hint = "An iPlayer episode link"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            isSingleLine = true
            column.addView(this)
        }
        button("A: open the link as it is") { open(link.text.toString().trim()) }
        button("B: bbc://iplayer/browse") { open("bbc://iplayer/browse") }
        button("C: bbc://iplayer/playback/episode/(id)") { withId { open("bbc://iplayer/playback/episode/$it") } }
        button("D: bbc://iplayer/episode/(id)") { withId { open("bbc://iplayer/episode/$it") } }
        button("The last link opened the programme") { Report.add(this, "RESULT: the last link opened the programme") }
        button("The last link did not open the programme") { Report.add(this, "RESULT: the last link did NOT open the programme") }

        title("4. The iPlayer website in an app")
        button("Open the iPlayer website") { startActivity(Intent(this, WebActivity::class.java)) }

        title("The report")
        button("Share the report") {
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, Report.read(this).takeLast(MOST_SHARED))
            startActivity(Intent.createChooser(send, "Share the report"))
        }
        button("Save the report to Download") { save() }
        button("Clear the report") { Report.clear(this) }
        log = TextView(this).apply {
            textSize = 12f
            isFocusable = true
            setTextIsSelectable(true)
        }
        column.addView(log)
        setContentView(ScrollView(this).apply { fitsSystemWindows = true; addView(column) })
        if (savedInstanceState == null) takeShared(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        takeShared(intent)
    }

    override fun onResume() {
        super.onResume()
        show()
    }

    /** A programme shared from iPlayer: its link goes into the box. */
    private fun takeShared(intent: Intent) {
        val text = intent.takeIf { it.action == Intent.ACTION_SEND }?.getStringExtra(Intent.EXTRA_TEXT) ?: return
        val found = Regex("https?://\\S+").find(text)?.value
        Report.add(this, "SHARED from ${referrer?.host}: ${if (found == null) "no link" else Report.plain(found)}")
        link.setText(found ?: return)
    }

    private fun show() {
        record.text = if (Listener.recordingSince(this) > 0) "Stop recording" else "Start recording, then play in iPlayer"
        log.text = Report.read(this).takeLast(MOST_SHOWN)
    }

    private fun checkApps() {
        Report.add(this, Apps.device(this))
        val found = Apps.find(this)
        if (found.isEmpty()) Report.add(this, "No app with BBC, iPlayer or Freeview in its name")
        found.forEach { Report.add(this, Apps.describe(this, it)) }
    }

    private fun toggleRecording() {
        val since = Listener.recordingSince(this)
        if (since == 0L) {
            Report.add(this, "RECORDING starts. Notification access=${notificationAccess()} usage access=${usageAccess()}")
            Listener.setRecordingSince(this, System.currentTimeMillis())
            return
        }
        Listener.setRecordingSince(this, 0)
        val shown = if (usageAccess()) Apps.shownSince(this, since) else emptyList()
        Report.add(this, "RECORDING ends. Screens shown:" + shown.joinToString("") { "\n    ${it.first} / ${it.second}" }.ifEmpty { " not known" })
        shown.map { it.first }.distinct().forEach { Report.add(this, Apps.describe(this, it)) }
    }

    private fun notificationAccess() =
        getSystemService(NotificationManager::class.java).isNotificationListenerAccessGranted(Listener.name(this))

    private fun usageAccess() = getSystemService(AppOpsManager::class.java)
        .unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), packageName) == AppOpsManager.MODE_ALLOWED

    private fun openSettings(action: String, command: String) {
        Report.add(this, "If this device has no screen for it: $command")
        try {
            startActivity(Intent(action))
        } catch (e: ActivityNotFoundException) {
            say("This device has no screen for it. The adb command is in the report.")
        } catch (e: SecurityException) {
            say("This device refused. The adb command is in the report.")
        }
    }

    private fun withId(use: (String) -> Unit) {
        val id = Regex("/episodes?/([a-z0-9]+)").find(link.text)?.groupValues?.get(1)
        if (id == null) say("Put an episode link in the box first") else use(id)
    }

    private fun open(address: String) {
        if (address.isEmpty()) return say("Put an episode link in the box first")
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(address)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        // A browser or another BBC app can take the link too, so iPlayer is asked by name when it is there.
        val takers = packageManager.queryIntentActivities(intent, PackageManager.MATCH_ALL).map { it.activityInfo.packageName }
        val iplayer = takers.firstOrNull { "iplayer" in it }
        if (iplayer != null) intent.setPackage(iplayer)
        Report.add(this, "LINK ${Report.plain(address)} opens with ${iplayer ?: "the usual app"}; these apps take it: $takers")
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            Report.add(this, "    nothing opens it")
            say("Nothing opens this link")
        } catch (e: SecurityException) {
            Report.add(this, "    refused: ${e.message}")
            say("Refused")
        }
    }

    private fun save() {
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, "iplayer-check-${System.currentTimeMillis() / 1000}.txt")
            put(MediaStore.Downloads.MIME_TYPE, "text/plain")
        }
        val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return say("Could not save")
        contentResolver.openOutputStream(uri)?.use { it.write(Report.read(this).toByteArray()) }
        say("Saved in Download")
    }

    private fun say(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()
    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()

    private companion object {
        /** Android refuses about 1 MB in one share (two bytes for each letter). Save to Download has the whole report. */
        const val MOST_SHARED = 200_000
        const val MOST_SHOWN = 20_000
    }
}
