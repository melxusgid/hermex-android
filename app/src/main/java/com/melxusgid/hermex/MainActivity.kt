package com.melxusgid.hermex

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.app.DownloadManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.text.InputType
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.DownloadListener
import android.webkit.URLUtil
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlin.math.abs
import kotlin.math.max

/**
 * Hermex for Android — a standalone shell around hermes-webui.
 *
 * Loads the full Hermes WebUI (chat, sessions, files, kanban) in a native
 * WebView shell. Login cookies persist across launches so you sign in once.
 * Default server is the Mac's Tailscale address; change it from the gear.
 */
class MainActivity : Activity() {

    companion object {
        private const val TAG = "Hermex"
    }

    private lateinit var webView: WebView
    private lateinit var progressBar: ProgressBar
    private lateinit var errorOverlay: LinearLayout
    private lateinit var errorText: TextView
    private lateinit var prefs: android.content.SharedPreferences
    private lateinit var settingsBtn: ImageButton
    private val handler = Handler(Looper.getMainLooper())
    private var loadWatchdog: Runnable? = null
    private var gearIdleRunnable: Runnable? = null
    private var gearDragging = false
    private var gearMoved = false
    private var startRawX = 0f
    private var startRawY = 0f
    private var startX = 0f
    private var startY = 0f
    private var systemTopInset = 0
    private var touchSlop = 8
    private val gearActiveAlpha = 0.85f
    private val gearIdleAlpha = 0.22f

    private val savedUrlKey = "server_url"
    private val defaultUrl = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("hermex", MODE_PRIVATE)
        touchSlop = ViewConfiguration.get(this).scaledTouchSlop

        // Force the legacy decor-fit layout: keep WebView content inside the
        // safe area instead of under the status/nav bars. Android 15+ enforces
        // edge-to-edge for targetSdk 35+ and the theme opt-out alone is not
        // honored on all versions, so do it programmatically too.
        WindowCompat.setDecorFitsSystemWindows(window, true)

        buildUi()
        setupWebView()

        if (savedInstanceState != null) {
            webView.restoreState(savedInstanceState)
        } else {
            loadServer()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        webView.saveState(outState)
    }

    override fun onResume() {
        super.onResume()
        webView.onResume()
        hideSystemUi()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            hideSystemUi()
        }
    }

    /** Hide the bottom navigation bar for full-screen; swipe reveals it
     *  transiently and it auto-hides again. The status bar stays visible. */
    private fun hideSystemUi() {
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.navigationBars())
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }

    override fun onPause() {
        webView.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        loadWatchdog?.let { handler.removeCallbacks(it) }
        webView.destroy()
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (webView.canGoBack()) {
            webView.goBack()
        } else {
            super.onBackPressed()
        }
    }

    private fun buildUi() {
        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#121212"))
        }

        webView = WebView(this)
        root.addView(
            webView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        // Android 15+ enforces edge-to-edge for targetSdk 35+ and Android 16
        // ignores both the theme opt-out and setDecorFitsSystemWindows(true),
        // so the WebView paints under the system bars and the WebUI's header
        // and composer get covered. Shrink the WebView by the top and bottom
        // system-bar insets so page content sits inside the safe area. A
        // margin (not padding) is used because WebView ignores padding when
        // laying out the page. When the nav bar is hidden (immersive mode) the
        // bottom inset honestly reports 0, so the page goes full-screen.
        ViewCompat.setOnApplyWindowInsetsListener(webView) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            systemTopInset = bars.top
            Log.d(TAG, "insets top=${bars.top} bottom=${bars.bottom} ime=${ime.bottom}")
            // Android 15/16 enforces edge-to-edge and ignores adjustResize, so
            // the window does NOT shrink for the soft keyboard. Apply the IME
            // inset ourselves: when the keyboard is up, its height becomes the
            // bottom margin so the composer stays visible above it. When it
            // closes, ime() reports 0 and we fall back to the nav bar inset
            // (also 0 while hidden — full screen).
            val bottom = max(bars.bottom, ime.bottom)
            val lp = v.layoutParams as FrameLayout.LayoutParams
            if (lp.topMargin != bars.top || lp.bottomMargin != bottom) {
                lp.topMargin = bars.top
                lp.bottomMargin = bottom
                v.layoutParams = lp
            }
            // Don't leave the settings gear floating over the keyboard.
            if (::settingsBtn.isInitialized) {
                settingsBtn.visibility = if (ime.bottom > 0) View.GONE else View.VISIBLE
            }
            val plp = progressBar.layoutParams as FrameLayout.LayoutParams
            if (plp.topMargin != bars.top) {
                plp.topMargin = bars.top
                progressBar.layoutParams = plp
            }
            WindowInsetsCompat.CONSUMED
        }

        progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            visibility = View.GONE
        }
        root.addView(
            progressBar,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(3)
            ).apply { gravity = Gravity.TOP }
        )

        // Draggable, auto-dimming gear for server settings / sign-out. Drag it
        // anywhere (it docks to the top/bottom edges), it fades when idle and
        // brightens on touch, and its position persists across launches.
        settingsBtn = ImageButton(this).apply {
            setImageResource(R.drawable.ic_gear)
            setBackgroundResource(R.drawable.bg_gear)
            contentDescription = "Server settings"
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setPadding(dp(11), dp(11), dp(11), dp(11))
            elevation = dp(4).toFloat()
            alpha = gearActiveAlpha
            setOnClickListener { showSettingsDialog() }
            setOnTouchListener { _, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        gearDragging = false
                        gearMoved = false
                        startRawX = event.rawX
                        startRawY = event.rawY
                        startX = settingsBtn.x
                        startY = settingsBtn.y
                        setGearActive(true)
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = event.rawX - startRawX
                        val dy = event.rawY - startRawY
                        if (!gearMoved && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                            gearMoved = true
                        }
                        if (gearMoved) {
                            gearDragging = true
                            val parent = settingsBtn.parent as ViewGroup
                            val maxX = (parent.width - settingsBtn.width).coerceAtLeast(0)
                            val maxY = (parent.height - settingsBtn.height).coerceAtLeast(0)
                            settingsBtn.x = (startX + dx).coerceIn(0f, maxX.toFloat())
                            settingsBtn.y = (startY + dy).coerceIn(0f, maxY.toFloat())
                        }
                        true
                    }
                    MotionEvent.ACTION_UP -> {
                        if (gearDragging) {
                            dockGear()
                            true
                        } else {
                            settingsBtn.performClick()
                            true
                        }
                    }
                    else -> true
                }
            }
        }
        root.addView(settingsBtn, FrameLayout.LayoutParams(dp(36), dp(36)))
        root.post {
            // Clamp against the real display size, not transient window
            // metrics — Samsung cold-start frames can report doubled sizes
            // (root 2x real), which would park the gear off-screen.
            val screenW = resources.displayMetrics.widthPixels
            val screenH = resources.displayMetrics.heightPixels
            if (screenW <= 0 || screenH <= 0) return@post
            val maxX = (screenW - settingsBtn.width - dp(6)).coerceAtLeast(0)
            val maxY = (screenH - settingsBtn.height - dp(6)).coerceAtLeast(0)
            val sx = prefs.getInt("gear_x", -1)
            val sy = prefs.getInt("gear_y", -1)
            val valid = sx in 0..maxX && sy in 0..maxY
            if (valid) {
                settingsBtn.x = sx.toFloat()
                settingsBtn.y = sy.toFloat()
            } else {
                settingsBtn.x = (screenW - settingsBtn.width - dp(10)).toFloat()
                settingsBtn.y = (screenH * 0.40f).toFloat()
                prefs.edit().remove("gear_x").remove("gear_y").apply()
            }
            persistGearPosition()
            setGearActive(false)
        }

        errorOverlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            visibility = View.GONE
            setPadding(dp(32), dp(32), dp(32), dp(32))
            setBackgroundColor(Color.parseColor("#121212"))
        }
        errorText = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 16f
            gravity = Gravity.CENTER
        }
        errorOverlay.addView(
            errorText,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        val retryBtn = Button(this).apply {
            text = "Retry"
            setOnClickListener {
                errorOverlay.visibility = View.GONE
                loadServer()
            }
        }
        errorOverlay.addView(
            retryBtn,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(20) }
        )
        root.addView(
            errorOverlay,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        setContentView(root)
        // Force an insets pass after attach — some edge-to-edge builds skip the
        // initial dispatch to views that register their listener pre-attach.
        webView.post { webView.requestApplyInsets() }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView() {
        val settings = webView.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.databaseEnabled = true
        settings.loadWithOverviewMode = true
        settings.useWideViewPort = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        settings.cacheMode = WebSettings.LOAD_DEFAULT

        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)

        webView.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                progressBar.visibility = View.VISIBLE
                // If the server never answers (Tailscale off, Mac asleep), a
                // stalled load shows nothing — surface the error overlay so it
                // is not a silent black screen.
                loadWatchdog?.let { handler.removeCallbacks(it) }
                loadWatchdog = Runnable {
                    if (webView.progress < 100) {
                        progressBar.visibility = View.GONE
                        errorOverlay.visibility = View.VISIBLE
                        errorText.text = "Still can't reach ${serverUrl()}\n\n" +
                            "Check that Tailscale is connected on this phone and " +
                            "that the Mac is awake and the WebUI is running."
                    }
                }
                handler.postDelayed(loadWatchdog!!, 15000)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                loadWatchdog?.let { handler.removeCallbacks(it) }
                progressBar.visibility = View.GONE
                errorOverlay.visibility = View.GONE
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                if (request?.isForMainFrame == true) {
                    progressBar.visibility = View.GONE
                    errorOverlay.visibility = View.VISIBLE
                    errorText.text = "Can't reach ${serverUrl()}\n\n" +
                        "Make sure your Mac is awake, Tailscale is on, " +
                        "and the WebUI is running.\n\n(${error?.description})"
                }
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                progressBar.progress = newProgress
            }
        }

        webView.setDownloadListener(DownloadListener { url, userAgent, contentDisposition, mimetype, _ ->
            try {
                val request = DownloadManager.Request(Uri.parse(url)).apply {
                    setMimeType(mimetype)
                    addRequestHeader("User-Agent", userAgent)
                    setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                    setDestinationInExternalPublicDir(
                        Environment.DIRECTORY_DOWNLOADS,
                        URLUtil.guessFileName(url, contentDisposition, mimetype)
                    )
                }
                val dm = getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
                dm.enqueue(request)
                Toast.makeText(this, "Download started", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(this, "Download failed: ${e.message}", Toast.LENGTH_LONG).show()
            }
        })
    }

    private fun serverUrl(): String =
        prefs.getString(savedUrlKey, defaultUrl) ?: defaultUrl

    private fun loadServer() {
        val url = serverUrl()
        if (url.isBlank()) {
            // No server configured yet — prompt for the URL on first launch.
            showSettingsDialog()
        } else {
            webView.loadUrl(url)
        }
    }

    private fun showSettingsDialog() {
        val input = EditText(this).apply {
            setText(serverUrl())
            hint = "http://<mac-tailscale-ip>:8787"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        }
        AlertDialog.Builder(this)
            .setTitle("Hermes server")
            .setMessage("Change the server URL, then reload. Use your Mac's Tailscale IP so it works off WiFi.")
            .setView(input)
            .setPositiveButton("Save & reload") { _, _ ->
                val url = input.text.toString().trim().trimEnd('/')
                if (url.isNotBlank()) {
                    prefs.edit().putString(savedUrlKey, url).apply()
                    errorOverlay.visibility = View.GONE
                    webView.loadUrl(url)
                }
            }
            .setNegativeButton("Cancel", null)
            .setNeutralButton("Sign out") { _, _ ->
                CookieManager.getInstance().removeAllCookies(null)
                CookieManager.getInstance().flush()
                webView.clearCache(true)
                loadServer()
            }
            .show()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun setGearActive(active: Boolean) {
        gearIdleRunnable?.let { handler.removeCallbacks(it) }
        settingsBtn.animate()
            .alpha(if (active) gearActiveAlpha else gearIdleAlpha)
            .setDuration(200)
            .start()
        if (active) {
            gearIdleRunnable = Runnable { setGearActive(false) }
            handler.postDelayed(gearIdleRunnable!!, 3500)
        }
    }

    private fun dockGear() {
        val parent = settingsBtn.parent as ViewGroup
        val dockZone = dp(48)
        val maxY = (parent.height - settingsBtn.height).coerceAtLeast(0)
        val y = when {
            settingsBtn.y < dockZone -> (systemTopInset + dp(6)).toFloat()
            settingsBtn.y > parent.height - settingsBtn.height - dockZone ->
                (parent.height - settingsBtn.height - dp(6)).toFloat()
            else -> settingsBtn.y
        }
        settingsBtn.y = y.coerceIn(0f, maxY.toFloat())
        persistGearPosition()
        setGearActive(false)
    }

    private fun persistGearPosition() {
        // Clamp to real display metrics — window/root metrics can be
        // transiently doubled on Samsung cold-start frames.
        val maxX = (resources.displayMetrics.widthPixels - settingsBtn.width).coerceAtLeast(0)
        val maxY = (resources.displayMetrics.heightPixels - settingsBtn.height).coerceAtLeast(0)
        val x = settingsBtn.x.toInt().coerceIn(0, maxX)
        val y = settingsBtn.y.toInt().coerceIn(0, maxY)
        val lp = settingsBtn.layoutParams as FrameLayout.LayoutParams
        if (lp.leftMargin != x || lp.topMargin != y) {
            lp.leftMargin = x
            lp.topMargin = y
            settingsBtn.layoutParams = lp
        }
        prefs.edit().putInt("gear_x", x).putInt("gear_y", y).apply()
    }
}
