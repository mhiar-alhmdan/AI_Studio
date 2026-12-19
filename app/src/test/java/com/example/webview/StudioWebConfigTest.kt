package com.example.webview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StudioWebConfigTest {

    @Test
    fun `allows all six strictly permitted HTTPS domains`() {
        val allowedUrls = listOf(
            "https://aistudio.google.com",
            "https://aistudio.google.com/prompts/new_chat?model=gemini&scope=a|b",
            "https://AISTUDIO.GOOGLE.COM:443/app/apikey",
            "https://accounts.google.com/v3/signin/identifier?continue=https://aistudio.google.com",
            "https://accounts.youtube.com/accounts/SetSID?ssdc=1",
            "https://gds.google.com/web/chip",
            "https://consent.google.com/m?continue=https://aistudio.google.com",
            "https://myaccount.google.com/security",
        )

        allowedUrls.forEach { url ->
            assertEquals("Expected $url to be allowed", DomainDecision.Allowed, StudioWebConfig.evaluateNavigation(url))
        }
    }

    @Test
    fun `blocks disallowed domains, subdomains, lookalikes, and unsafe schemes`() {
        val blockedUrls = listOf(
            null,
            "",
            "   ",
            "http://aistudio.google.com",
            "https://www.google.com",
            "https://google.com",
            "https://youtube.com",
            "https://sub.aistudio.google.com",
            "https://aistudio.google.com.evil.com",
            "https://evil-aistudio.google.com",
            "https://aistudio.google.com@evil.com/login",
            "https://aistudio.google.com\\@evil.com/login",
            "https://aistudio.google.com\\evil.com/login",
            "https://aistudio.google.com:8443/app",
            "javascript:alert(1)",
            "file:///etc/passwd",
            "intent://aistudio.google.com/#Intent;scheme=https;end",
            "https://example.org/docs",
        )

        blockedUrls.forEach { url ->
            val decision = StudioWebConfig.evaluateNavigation(url)
            assertTrue("Expected $url to be blocked, got $decision", decision is DomainDecision.Blocked)
        }
    }

    @Test
    fun `allows embedded code preview subframes only under allowed top-level host`() {
        val studioParent = "https://aistudio.google.com/apps/drive/123"
        val previewUrls = listOf(
            "https://abc123.scf.usercontent.goog/index.html",
            "https://ais-dev-demo.europe-west1.run.app/",
            "blob:https://aistudio.google.com/uuid-1234",
            "data:text/html;charset=utf-8,<h1>Preview</h1>",
            "about:srcdoc",
            "about:blank",
        )

        previewUrls.forEach { iframeUrl ->
            assertEquals(
                "Expected preview iframe $iframeUrl to be allowed",
                DomainDecision.Allowed,
                StudioWebConfig.evaluateSubframeNavigation(iframeUrl, studioParent),
            )
        }

        // Unsafe subframe schemes or unauthorized parent pages remain blocked.
        assertTrue(StudioWebConfig.evaluateSubframeNavigation("http://example.com", studioParent) is DomainDecision.Blocked)
        assertTrue(StudioWebConfig.evaluateSubframeNavigation("javascript:alert(1)", studioParent) is DomainDecision.Blocked)
        assertTrue(StudioWebConfig.evaluateSubframeNavigation("file:///etc/passwd", studioParent) is DomainDecision.Blocked)
        assertTrue(
            StudioWebConfig.evaluateSubframeNavigation(
                "https://abc123.scf.usercontent.goog/",
                "https://evil.com",
            ) is DomainDecision.Blocked,
        )
    }

    @Test
    fun `sanitizes WebView tokens from mobile and desktop user agent strings`() {
        val rawUa =
            "Mozilla/5.0 (Linux; Android 15; Pixel 9 Build/AP3A.241005.015; wv) " +
                "AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/131.0.6778.135 Mobile Safari/537.36"

        val mobileUa = StudioWebConfig.sanitizeUserAgent(rawUa)
        assertEquals(
            "Mozilla/5.0 (Linux; Android 15; Pixel 9 Build/AP3A.241005.015) " +
                "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.6778.135 Mobile Safari/537.36",
            mobileUa,
        )

        val desktopUa = StudioWebConfig.buildDesktopUserAgent(rawUa)
        assertTrue(desktopUa.contains("X11; Linux x86_64"))
        assertTrue(desktopUa.contains("Chrome/131.0.6778.135"))
        assertFalse(desktopUa.contains("; wv"))
        assertFalse(desktopUa.contains("Version/4.0 "))
    }

    @Test
    fun `sanitizes download filenames against traversal and preserves extension`() {
        assertEquals(
            "my_project.zip",
            StudioDownloadHandler.sanitizeFileName("../../my project.zip", "application/zip"),
        )
        assertEquals(
            "image/png",
            StudioDownloadHandler.extractMimeFromDataHeader("data:image/png;base64"),
        )
    }
}
