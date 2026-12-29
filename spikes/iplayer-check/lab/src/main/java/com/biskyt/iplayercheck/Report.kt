package com.biskyt.iplayercheck

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import java.io.File
import java.io.IOException
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/**
 * The report: a text file in Download, written line by line as the checks go, so that a crash loses nothing. The app
 * keeps a copy of its own to show. Nothing leaves the device unless the user shares the file.
 */
object Report {
    private const val URI = "report_uri"
    private const val NAME = "report_name"

    private fun copy(context: Context) = File(context.filesDir, "report.txt")
    private fun prefs(context: Context) = context.getSharedPreferences("report", 0)

    @Synchronized
    fun add(context: Context, text: String) {
        val line = "${LocalTime.now().truncatedTo(ChronoUnit.SECONDS)}  $text\n"
        copy(context).appendText(line)
        try {
            val uri = shared(context) ?: return
            context.contentResolver.openOutputStream(uri, "wa")?.use { it.write(line.toByteArray()) }
        } catch (e: IOException) { // Deleted in a file app, for example: the app's own copy goes on.
            copy(context).appendText("    (not written to Download: ${e.message})\n")
        } catch (e: SecurityException) {
            copy(context).appendText("    (not written to Download: ${e.message})\n")
        }
    }

    @Synchronized
    fun read(context: Context): String = copy(context).takeIf { it.exists() }?.readText().orEmpty()

    /** Starts a new file. The files of earlier runs stay in Download. */
    @Synchronized
    fun startNew(context: Context) {
        copy(context).delete()
        val name = "iplayer-check-${LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))}.txt"
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, "text/plain")
        }
        val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
        prefs(context).edit().putString(URI, uri?.toString()).putString(NAME, name).apply()
        val version = context.packageManager.getPackageInfo(context.packageName, 0).versionName
        add(context, "iPlayer check $version on ${Build.MODEL}, ${LocalDateTime.now().toLocalDate()}")
    }

    fun shared(context: Context): Uri? = prefs(context).getString(URI, null)?.let(Uri::parse)
    fun name(context: Context): String = prefs(context).getString(NAME, null).orEmpty()

    /** An address with no query and no fragment: on a sign-in page, those can hold private keys. */
    fun plain(address: String?): String {
        val uri = Uri.parse(address ?: return "none")
        return "${uri.scheme}://${uri.host.orEmpty()}${uri.path.orEmpty()}"
    }
}
