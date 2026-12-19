package com.example.webview

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.webkit.CookieManager
import android.webkit.MimeTypeMap
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import java.util.Locale

sealed interface DomainDecision {
    data object Allowed : DomainDecision
    data class Blocked(val displayTarget: String?) : DomainDecision
}

object StudioWebConfig {
    const val INITIAL_URL = "https://aistudio.google.com"
    const val AI_STUDIO_HOST = "aistudio.google.com"

    val ALLOWED_HOSTS: Set<String> = setOf(
        "aistudio.google.com",
        "accounts.google.com",
        "accounts.youtube.com",
        "gds.google.com",
        "consent.google.com",
        "myaccount.google.com",
    )

    private val CHROME_VERSION_REGEX = Regex("Chrome/([0-9.]+)")

    /**
     * Removes WebView tokens (`; wv` and `Version/4.0 `) from the default user-agent string
     * so Google Sign-In does not reject the embedded WebView with Error 403.
     */
    fun sanitizeUserAgent(rawUserAgent: String): String {
        return rawUserAgent
            .replace("; wv", "")
            .replace(";wv", "")
            .replace("Version/4.0 ", "")
            .replace(Regex(" {2,}"), " ")
            .trim()
    }

    /**
     * Builds a clean Desktop Chrome user-agent preserving the device WebView's Chromium version
     * without `; wv` or `Version/4.0 `, keeping Google Sign-In working in Desktop Layout mode.
     */
    fun buildDesktopUserAgent(rawUserAgent: String): String {
        val chromeVersion = CHROME_VERSION_REGEX.find(rawUserAgent)?.groupValues?.getOrNull(1)
            ?: "131.0.0.0"
        return "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/$chromeVersion Safari/537.36"
    }

    /**
     * Strictly enforces HTTPS and exact host allowlisting against [ALLOWED_HOSTS] for top-level
     * navigations. Parses only the scheme and authority prefix so valid OAuth/Studio query
     * characters (such as `|` or brackets) are never rejected, while blocking all non-HTTPS
     * schemes, userinfo tricks (`allowed@evil.com`), backslash authority confusion, non-443 ports,
     * and subdomains or lookalike domains.
     */
    fun evaluateNavigation(rawUrl: String?): DomainDecision {
        val candidate = rawUrl?.trim().orEmpty()
        if (candidate.isEmpty() || candidate.any { it == '\r' || it == '\n' || it == '\t' }) {
            return DomainDecision.Blocked(displayTarget = null)
        }

        val schemeEnd = candidate.indexOf("://")
        if (schemeEnd <= 0) {
            return DomainDecision.Blocked(displayTarget = null)
        }

        val scheme = candidate.substring(0, schemeEnd).lowercase(Locale.US)
        val afterScheme = candidate.substring(schemeEnd + 3)
        val delimiterIndex = afterScheme.indexOfFirst { it == '/' || it == '?' || it == '#' }
        val rawAuthority = if (delimiterIndex >= 0) {
            afterScheme.substring(0, delimiterIndex)
        } else {
            afterScheme
        }

        if (rawAuthority.isEmpty() ||
            rawAuthority.contains('\\') ||
            rawAuthority.contains('@') ||
            rawAuthority.any { it.isWhitespace() }
        ) {
            return DomainDecision.Blocked(displayTarget = null)
        }

        val colonIndex = rawAuthority.indexOf(':')
        val hostPart: String
        val portPart: String?
        if (colonIndex >= 0) {
            hostPart = rawAuthority.substring(0, colonIndex)
            portPart = rawAuthority.substring(colonIndex + 1)
        } else {
            hostPart = rawAuthority
            portPart = null
        }

        val normalizedHost = hostPart.lowercase(Locale.US)
        if (normalizedHost.isEmpty()) {
            return DomainDecision.Blocked(displayTarget = null)
        }

        if (scheme != "https") {
            return DomainDecision.Blocked(displayTarget = normalizedHost)
        }

        if (portPart != null && portPart != "443") {
            return DomainDecision.Blocked(displayTarget = "$normalizedHost:$portPart")
        }

        return if (normalizedHost in ALLOWED_HOSTS) {
            DomainDecision.Allowed
        } else {
            DomainDecision.Blocked(displayTarget = normalizedHost)
        }
    }

    /**
     * Evaluates embedded iframe / subframe navigations (such as AI Studio's live Code Preview
     * sandbox on `*.usercontent.goog`, `*.run.app`, `blob:`, `data:`, or `about:srcdoc`).
     * Only permits safe preview/iframe schemes when the parent page itself is on an allowed host,
     * while blocking `http://`, `javascript:`, `file:`, `content:`, and `intent:`.
     */
    fun evaluateSubframeNavigation(rawUrl: String?, topLevelUrl: String?): DomainDecision {
        if (topLevelUrl != null && evaluateNavigation(topLevelUrl) != DomainDecision.Allowed) {
            return DomainDecision.Blocked(displayTarget = null)
        }

        val candidate = rawUrl?.trim().orEmpty()
        if (candidate.isEmpty() || candidate.any { it == '\r' || it == '\n' || it == '\t' }) {
            return DomainDecision.Blocked(displayTarget = null)
        }

        val lowered = candidate.lowercase(Locale.US)
        if (lowered == "about:blank" ||
            lowered == "about:srcdoc" ||
            lowered.startsWith("blob:") ||
            lowered.startsWith("data:")
        ) {
            return DomainDecision.Allowed
        }

        val schemeEnd = candidate.indexOf("://")
        if (schemeEnd <= 0) {
            return DomainDecision.Blocked(displayTarget = null)
        }
        val scheme = candidate.substring(0, schemeEnd).lowercase(Locale.US)
        val afterScheme = candidate.substring(schemeEnd + 3)
        val delimiterIndex = afterScheme.indexOfFirst { it == '/' || it == '?' || it == '#' }
        val rawAuthority = if (delimiterIndex >= 0) {
            afterScheme.substring(0, delimiterIndex)
        } else {
            afterScheme
        }

        if (scheme != "https" ||
            rawAuthority.isEmpty() ||
            rawAuthority.contains('\\') ||
            rawAuthority.contains('@') ||
            rawAuthority.any { it.isWhitespace() }
        ) {
            return DomainDecision.Blocked(displayTarget = rawAuthority.ifEmpty { null })
        }

        return DomainDecision.Allowed
    }

    fun isAiStudioUrl(rawUrl: String?): Boolean {
        if (evaluateNavigation(rawUrl) != DomainDecision.Allowed) return false
        val afterScheme = rawUrl?.trim()?.substringAfter("://").orEmpty()
        val authority = afterScheme.substringBefore('/').substringBefore('?').substringBefore('#')
        val host = authority.substringBefore(':').lowercase(Locale.US)
        return host == AI_STUDIO_HOST
    }

    /**
     * Configures WebView settings and cookies for full AI Studio functionality, including
     * Google Sign-In, code preview iframes, system Light/Dark mode adherence, and pinch zoom.
     */
    @SuppressLint("SetJavaScriptEnabled")
    @Suppress("DEPRECATION")
    fun configureWebView(webView: WebView, desktopMode: Boolean = false) {
        val defaultUserAgent = WebSettings.getDefaultUserAgent(webView.context)
        with(webView.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            allowFileAccess = true
            allowContentAccess = true
            allowFileAccessFromFileURLs = false
            allowUniversalAccessFromFileURLs = false
            cacheMode = WebSettings.LOAD_DEFAULT
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            mediaPlaybackRequiresUserGesture = false
            useWideViewPort = true
            loadWithOverviewMode = true
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            setSupportMultipleWindows(false)
            javaScriptCanOpenWindowsAutomatically = false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                isAlgorithmicDarkeningAllowed = false
            }
            userAgentString = if (desktopMode) {
                buildDesktopUserAgent(defaultUserAgent)
            } else {
                sanitizeUserAgent(defaultUserAgent)
            }
        }

        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(webView, true)

        webView.isVerticalScrollBarEnabled = true
        webView.isHorizontalScrollBarEnabled = false
        webView.overScrollMode = WebView.OVER_SCROLL_NEVER
    }

    fun updateDesktopMode(webView: WebView, desktopMode: Boolean) {
        val defaultUserAgent = WebSettings.getDefaultUserAgent(webView.context)
        webView.settings.userAgentString = if (desktopMode) {
            buildDesktopUserAgent(defaultUserAgent)
        } else {
            sanitizeUserAgent(defaultUserAgent)
        }
        webView.settings.useWideViewPort = true
        webView.settings.loadWithOverviewMode = true
    }

    /**
     * Builds a zero-permission Storage Access Framework intent tailored to [fileChooserParams].
     */
    fun buildFileChooserIntent(fileChooserParams: WebChromeClient.FileChooserParams?): Intent {
        val allowMultiple = fileChooserParams?.mode == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE
        val normalizedMimeTypes = normalizeMimeTypes(fileChooserParams?.acceptTypes)

        return Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, allowMultiple)
            if (normalizedMimeTypes.size == 1) {
                type = normalizedMimeTypes.first()
            } else {
                type = "*/*"
                if (normalizedMimeTypes.size > 1) {
                    putExtra(Intent.EXTRA_MIME_TYPES, normalizedMimeTypes.toTypedArray())
                }
            }
        }
    }

    /**
     * Converts raw HTML `accept` tokens (MIME types or dot extensions like `.pdf`) into valid MIME types.
     */
    fun normalizeMimeTypes(acceptTypes: Array<String>?): List<String> {
        if (acceptTypes.isNullOrEmpty()) return emptyList()
        val mimeTypeMap = MimeTypeMap.getSingleton()
        val resolved = linkedSetOf<String>()

        for (rawEntry in acceptTypes) {
            for (token in rawEntry.split(',')) {
                val cleaned = token.trim().lowercase(Locale.US)
                if (cleaned.isEmpty() || cleaned == "*/*") {
                    return emptyList()
                }
                if (cleaned.contains('/')) {
                    resolved.add(cleaned)
                } else {
                    val ext = cleaned.removePrefix(".")
                    val mapped = mimeTypeMap.getMimeTypeFromExtension(ext)
                    if (!mapped.isNullOrBlank()) {
                        resolved.add(mapped)
                    } else {
                        return emptyList()
                    }
                }
            }
        }
        return resolved.toList()
    }

    /**
     * Extracts single or multiple selected document URIs from an ActivityResult.
     */
    fun extractFileChooserResults(resultCode: Int, data: Intent?): Array<Uri>? {
        if (resultCode != Activity.RESULT_OK || data == null) return null

        val clipData = data.clipData
        if (clipData != null && clipData.itemCount > 0) {
            val uris = buildList {
                for (index in 0 until clipData.itemCount) {
                    clipData.getItemAt(index)?.uri?.let { add(it) }
                }
            }
            return if (uris.isNotEmpty()) uris.toTypedArray() else null
        }

        val singleUri = data.data
        return if (singleUri != null) arrayOf(singleUri) else null
    }
}
