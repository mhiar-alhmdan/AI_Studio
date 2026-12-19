package com.example.webview

import android.content.Context
import android.content.MutableContextWrapper
import android.view.ViewGroup
import android.webkit.WebView

/**
 * Persists user-selected native wrapper settings across launches.
 */
class StudioPreferences(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var keepAliveEnabled: Boolean
        get() = prefs.getBoolean(KEY_KEEP_ALIVE, true)
        set(value) {
            prefs.edit().putBoolean(KEY_KEEP_ALIVE, value).apply()
        }

    var touchRevealActionsEnabled: Boolean
        get() = prefs.getBoolean(KEY_TOUCH_REVEAL, true)
        set(value) {
            prefs.edit().putBoolean(KEY_TOUCH_REVEAL, value).apply()
        }

    var desktopModeEnabled: Boolean
        get() = prefs.getBoolean(KEY_DESKTOP_MODE, false)
        set(value) {
            prefs.edit().putBoolean(KEY_DESKTOP_MODE, value).apply()
        }

    companion object {
        private const val PREFS_NAME = "ai_studio_wrapper_prefs"
        private const val KEY_KEEP_ALIVE = "keep_alive_enabled"
        private const val KEY_TOUCH_REVEAL = "touch_reveal_actions_enabled"
        private const val KEY_DESKTOP_MODE = "desktop_mode_enabled"
    }
}

/**
 * Process-scoped WebView holder backed by a [MutableContextWrapper] so the WebView instance
 * survives backgrounding, screen rotation, and Activity detachment without ever reloading the page.
 */
object StudioSessionHolder {
    private var contextWrapper: MutableContextWrapper? = null
    private var retainedWebView: WebView? = null
    var hasLoadedInitialUrl: Boolean = false
        private set

    fun obtainWebView(
        activityContext: Context,
        desktopMode: Boolean,
        configure: (WebView) -> Unit,
    ): WebView {
        val existing = retainedWebView
        if (existing != null) {
            contextWrapper?.baseContext = activityContext
            (existing.parent as? ViewGroup)?.removeView(existing)
            return existing
        }

        val wrapper = MutableContextWrapper(activityContext)
        contextWrapper = wrapper
        val created = WebView(wrapper)
        StudioWebConfig.configureWebView(created, desktopMode = desktopMode)
        configure(created)
        retainedWebView = created
        return created
    }

    fun markInitialLoadStarted() {
        hasLoadedInitialUrl = true
    }

    fun detachFromActivity(appContext: Context) {
        retainedWebView?.let { webView ->
            (webView.parent as? ViewGroup)?.removeView(webView)
        }
        contextWrapper?.baseContext = appContext.applicationContext
    }

    fun recreateAfterRendererCrash(
        activityContext: Context,
        desktopMode: Boolean,
        configure: (WebView) -> Unit,
    ): WebView {
        destroyCompletely()
        return obtainWebView(activityContext, desktopMode, configure)
    }

    fun destroyCompletely() {
        retainedWebView?.let { webView ->
            (webView.parent as? ViewGroup)?.removeView(webView)
            webView.webChromeClient = null
            webView.destroy()
        }
        retainedWebView = null
        contextWrapper = null
        hasLoadedInitialUrl = false
    }
}
