package com.biskyt.iplayercheck

import android.content.Context
import android.net.Uri
import java.io.File
import java.time.LocalTime
import java.time.temporal.ChronoUnit

/** The report: one text file in the app's own storage. It leaves the device only when the user shares or saves it. */
object Report {
    private fun file(context: Context) = File(context.filesDir, "report.txt")

    @Synchronized
    fun add(context: Context, text: String) {
        file(context).appendText("${LocalTime.now().truncatedTo(ChronoUnit.SECONDS)}  $text\n")
    }

    @Synchronized
    fun read(context: Context): String = file(context).takeIf { it.exists() }?.readText().orEmpty()

    @Synchronized
    fun clear(context: Context) {
        file(context).delete()
    }

    /** An address with no query and no fragment: on a sign-in page, those can hold private keys. */
    fun plain(address: String?): String {
        val uri = Uri.parse(address ?: return "none")
        return "${uri.scheme}://${uri.host.orEmpty()}${uri.path.orEmpty()}"
    }
}
