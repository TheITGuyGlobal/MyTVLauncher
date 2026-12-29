package com.biskyt.iplayercheck

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaDrm
import android.media.UnsupportedSchemeException
import android.os.Build
import android.webkit.WebView
import org.xmlpull.v1.XmlPullParser
import java.io.IOException
import java.util.UUID

/** What this device is, and which apps on it can be iPlayer. */
object Apps {
    private val names = Regex("bbc|iplayer|freeview|hbbtv|fvp", RegexOption.IGNORE_CASE)
    private val widevine = UUID(-0x121074568629b532L, -0x5c37d8232ae2de13L)
    private const val MOST_APKS = 60
    private const val ANDROID = "http://schemas.android.com/apk/res/android"

    fun isTv(context: Context) = context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)

    fun device(context: Context): String = buildString {
        append("DEVICE ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (${Build.VERSION.SDK_INT})")
        append(", TV=${isTv(context)}\n")
        val web = WebView.getCurrentWebViewPackage()
        append("    WebView: ${web?.packageName} ${web?.versionName}\n    Widevine: ${widevineLevel()}")
    }

    private fun widevineLevel(): String = try {
        MediaDrm(widevine).use { it.getPropertyString("securityLevel") }
    } catch (e: UnsupportedSchemeException) {
        "none (${e.message})"
    } catch (e: RuntimeException) {
        "failed (${e.message})"
    }

    fun find(context: Context): List<String> = context.packageManager.getInstalledApplications(0)
        .filter { it.packageName != context.packageName }
        .filter { names.containsMatchIn(it.packageName) || names.containsMatchIn(it.loadLabel(context.packageManager)) }
        .map { it.packageName }

    fun describe(context: Context, name: String): String = buildString {
        val pm = context.packageManager
        try {
            val info = pm.getPackageInfo(name, 0)
            @Suppress("DEPRECATION")
            append("APP $name \"${info.applicationInfo?.loadLabel(pm)}\" ${info.versionName}, from ${pm.getInstallerPackageName(name)}\n")
            append("    phone entry: ${pm.getLaunchIntentForPackage(name)?.component?.className}\n")
            append("    TV entry: ${pm.getLeanbackLaunchIntentForPackage(name)?.component?.className}")
            append(links(context, name))
        } catch (e: PackageManager.NameNotFoundException) {
            append("APP $name: not found (${e.message})")
        }
    }

    /** The links that the app says it opens, from its manifest. */
    private fun links(context: Context, name: String): String = try {
        val out = StringBuilder()
        val resources = context.packageManager.getResourcesForApplication(name)
        val assets = context.createPackageContext(name, 0).assets
        // An app from Google Play is often split into several APKs, each with a manifest, and Android's own is open too.
        // Each open APK has a number (a cookie), with no list of them.
        val manifests = (1..MOST_APKS).mapNotNull { cookie ->
            try {
                assets.openXmlResourceParser(cookie, "AndroidManifest.xml")
            } catch (_: IOException) {
                null
            }
        }
        out.append("\n    manifests read: ${manifests.size}")
        for (manifest in manifests) manifest.use { xml ->
            var screen = ""
            var own = false
            fun value(key: String): String? {
                val id = xml.getAttributeResourceValue(ANDROID, key, 0)
                return if (id != 0) resources.getString(id) else xml.getAttributeValue(ANDROID, key)
            }
            while (xml.next() != XmlPullParser.END_DOCUMENT) {
                if (xml.eventType != XmlPullParser.START_TAG) continue
                if (xml.name == "manifest") own = xml.getAttributeValue(null, "package") == name
                if (!own) continue
                when (xml.name) {
                    "activity", "activity-alias" -> screen = "${value("name")} exported=${value("exported")}"
                    "service", "receiver", "provider" -> screen = ""
                    "data" -> {
                        val parts = listOf("scheme", "host", "path", "pathPrefix", "pathPattern")
                            .mapNotNull { k -> value(k)?.let { "$k=$it" } }
                        if (screen.isNotEmpty() && parts.isNotEmpty()) out.append("\n    link: $parts -> $screen")
                    }
                }
            }
        }
        out.toString()
    } catch (e: Exception) { // A spike: whatever fails goes into the report.
        "\n    links: could not read (${e.javaClass.simpleName}: ${e.message})"
    }

    /** Each screen that came to the front since [since]: on a TV, this says which app iPlayer runs in. */
    fun shownSince(context: Context, since: Long): List<Pair<String, String>> {
        val events = context.getSystemService(UsageStatsManager::class.java).queryEvents(since, System.currentTimeMillis())
        val shown = mutableListOf<Pair<String, String>>()
        val event = UsageEvents.Event()
        while (events.getNextEvent(event)) {
            if (event.eventType != UsageEvents.Event.ACTIVITY_RESUMED || event.packageName == context.packageName) continue
            shown += event.packageName to event.className.orEmpty()
        }
        return shown.distinct()
    }
}
