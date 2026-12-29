package com.biskyt.iplayercheck

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.Toast

/**
 * The BBC's own iPlayer website in Android's own browser view, with nothing changed: the user signs in and plays on the
 * BBC's pages, and the view says honestly what it is. Every 5 seconds, it notes the page's address and title and the
 * place of the video on the screen. On a TV, the arrows move a pointer and OK taps.
 */
class WebActivity : Activity() {
    private lateinit var root: FrameLayout
    private lateinit var web: WebView
    private lateinit var pointer: View
    private var full: View? = null
    private var fullEnds: WebChromeClient.CustomViewCallback? = null
    private val handler = Handler(Looper.getMainLooper())
    private var last = ""
    private var lastAt = 0L
    private var lastPlace = 0
    private var played = 0
    private val failures = mutableSetOf<String>()

    private val look = object : Runnable {
        override fun run() {
            web.evaluateJavascript(VIDEO) { found ->
                val now = "PAGE ${Report.plain(web.url)} \"${web.title}\"\n    video: $found"
                // The place moves all the time: it alone gives a new entry only now and then.
                val still = now.replace(Regex("\"at\":\\d+"), "")
                val time = SystemClock.elapsedRealtime()
                if (still != last || time - lastAt > PLACE_EVERY_MS) {
                    Report.add(this@WebActivity, now)
                    last = still
                    lastAt = time
                }
                countPlay(found)
            }
            handler.postDelayed(this, 5_000)
        }
    }

    /** Counts the looks in which the video moved on. After a minute of play, the check is done. */
    private fun countPlay(found: String?) {
        val place = found?.let { Regex("\"at\":(\\d+)").find(it) }?.groupValues?.get(1)?.toInt() ?: return
        if (place > lastPlace) {
            played++
            // At each look: a trailer on another page can play first.
            Run.episodeIn(web.url)?.let { with(Run) { applicationContext.episode = it } }
        }
        lastPlace = place
        if (played >= ENOUGH && !isFinishing) {
            Toast.makeText(this, "The website check is done", Toast.LENGTH_LONG).show()
            finish()
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        root = FrameLayout(this).apply { fitsSystemWindows = true }
        web = WebView(this)
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            useWideViewPort = true
            loadWithOverviewMode = true
        }
        web.webViewClient = object : WebViewClient() {
            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) =
                failed(request, error.description.toString())

            override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) =
                failed(request, "HTTP ${response.statusCode}")
        }
        web.webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(request: PermissionRequest) {
                // Protected playback only: the page gets no camera and no microphone.
                val drm = request.resources.filter { it == PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID }
                Report.add(this@WebActivity, "The page asks for ${request.resources.toList()}")
                if (drm.isEmpty()) request.deny() else request.grant(drm.toTypedArray())
            }

            override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                full = view
                fullEnds = callback
                root.addView(view, 1)
                Report.add(this@WebActivity, "Full screen works")
            }

            override fun onHideCustomView() {
                full?.let(root::removeView)
                full = null
                fullEnds = null
            }
        }
        root.addView(web)
        val size = (22 * resources.displayMetrics.density).toInt()
        pointer = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0x99FF4C98.toInt())
                setStroke(size / 8, Color.WHITE)
            }
            visibility = if (Apps.isTv(this@WebActivity)) View.VISIBLE else View.GONE
        }
        root.addView(pointer, FrameLayout.LayoutParams(size, size))
        setContentView(root)
        root.post {
            pointer.x = root.width / 2f
            pointer.y = root.height / 2f
        }
        web.loadUrl("https://www.bbc.co.uk/iplayer")
    }

    /** Each failure once for each server and reason: which addresses the player uses is not known before the test. */
    private fun failed(request: WebResourceRequest, why: String) {
        if (failures.add("${request.url.host} $why")) Report.add(this, "FAILED ${Report.plain(request.url.toString())}: $why")
    }

    override fun onResume() {
        super.onResume()
        web.onResume()
        handler.post(look)
    }

    override fun onPause() {
        handler.removeCallbacks(look)
        web.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        val result = if (played >= ENOUGH) "plays, and the app sees its place" else "ended after $played looks with play"
        Report.add(this, "RESULT website: $result")
        root.removeView(web)
        web.destroy()
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            full != null -> fullEnds?.onCustomViewHidden()
            web.canGoBack() -> web.goBack()
            else -> finish()
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (pointer.visibility != View.VISIBLE) return super.dispatchKeyEvent(event)
        val step = (if (event.repeatCount > 5) 40 else 14) * resources.displayMetrics.density
        val down = event.action == KeyEvent.ACTION_DOWN
        when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> if (down) move(-step, 0f)
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (down) move(step, 0f)
            KeyEvent.KEYCODE_DPAD_UP -> if (down) move(0f, -step)
            KeyEvent.KEYCODE_DPAD_DOWN -> if (down) move(0f, step)
            KeyEvent.KEYCODE_DPAD_CENTER -> if (down && event.repeatCount == 0) tap()
            else -> return super.dispatchKeyEvent(event)
        }
        return true
    }

    /** Moves the pointer; at the top or bottom edge, the page scrolls instead. */
    private fun move(dx: Float, dy: Float) {
        val y = pointer.y + dy
        if (full == null && (y < 0 || y > root.height - pointer.height)) web.scrollBy(0, (dy * 3).toInt())
        pointer.x = (pointer.x + dx).coerceIn(0f, (root.width - pointer.width).toFloat())
        pointer.y = y.coerceIn(0f, (root.height - pointer.height).toFloat())
    }

    private fun tap() {
        val x = pointer.x + pointer.width / 2
        val y = pointer.y + pointer.height / 2
        val at = SystemClock.uptimeMillis()
        // The pointer is not in the way: a plain View does not take a touch.
        for ((action, time) in listOf(MotionEvent.ACTION_DOWN to at, MotionEvent.ACTION_UP to at + 60)) {
            val touch = MotionEvent.obtain(at, time, action, x, y, 0)
            root.dispatchTouchEvent(touch)
            touch.recycle()
        }
    }

    private companion object {
        /** The looks with play that are enough: a minute. */
        const val ENOUGH = 12
        const val PLACE_EVERY_MS = 30_000L

        /** The largest video on the page, also inside web components, and the frames that the page cannot look into. */
        val VIDEO = """
            (function () {
              var videos = [], hidden = [];
              function look(node) {
                node.querySelectorAll('*').forEach(function (e) {
                  if (e.tagName === 'VIDEO') videos.push(e);
                  if (e.shadowRoot) look(e.shadowRoot);
                  if (e.tagName === 'IFRAME') {
                    var inside = null;
                    try { inside = e.contentDocument; } catch (x) {}
                    if (inside) look(inside); else if (e.src) hidden.push(e.src.split('/')[2]);
                  }
                });
              }
              look(document);
              videos.sort(function (a, b) { return b.clientWidth - a.clientWidth; });
              var v = videos[0];
              return {
                videos: videos.length,
                at: v ? Math.round(v.currentTime) : null,
                length: v && isFinite(v.duration) ? Math.round(v.duration) : null,
                paused: v ? v.paused : null,
                size: v ? v.videoWidth + 'x' + v.videoHeight : null,
                protected: v ? !!v.mediaKeys : null,
                error: v && v.error ? v.error.code : null,
                otherFrames: hidden
              };
            })()
        """.trimIndent()
    }
}
