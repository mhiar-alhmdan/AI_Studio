package com.example.webview

import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.view.View
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.annotation.RequiresApi

class StudioWebViewClient(
    private val onPageStartedCallback: () -> Unit,
    private val onPageCommitVisibleCallback: (url: String?) -> Unit,
    private val onPageFinishedCallback: (view: WebView?, url: String?) -> Unit,
    private val onMainFrameErrorCallback: (errorCode: Int, description: String, failingUrl: String?) -> Unit,
    private val onDomainBlockedCallback: (host: String?) -> Unit,
    private val onRenderProcessGoneCallback: () -> Unit,
) : WebViewClient() {

    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
        val url = request?.url?.toString()
        val isMainFrame = request?.isForMainFrame != false

        return if (isMainFrame) {
            when (val decision = StudioWebConfig.evaluateNavigation(url)) {
                DomainDecision.Allowed -> false
                is DomainDecision.Blocked -> {
                    onDomainBlockedCallback(decision.displayTarget)
                    true
                }
            }
        } else {
            // Allow embedded code preview / sandbox iframes (e.g. *.usercontent.goog, blob:, about:srcdoc)
            // while still enforcing HTTPS / safe schemes and top-level domain lock.
            when (StudioWebConfig.evaluateSubframeNavigation(url, view?.url)) {
                DomainDecision.Allowed -> false
                is DomainDecision.Blocked -> true
            }
        }
    }

    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
        super.onPageStarted(view, url, favicon)
        onPageStartedCallback()
    }

    override fun onPageCommitVisible(view: WebView?, url: String?) {
        super.onPageCommitVisible(view, url)
        onPageCommitVisibleCallback(url)
    }

    override fun onPageFinished(view: WebView?, url: String?) {
        super.onPageFinished(view, url)
        onPageFinishedCallback(view, url)
    }

    override fun onReceivedError(
        view: WebView?,
        request: WebResourceRequest?,
        error: WebResourceError?,
    ) {
        super.onReceivedError(view, request, error)
        if (request?.isForMainFrame == true && error != null) {
            onMainFrameErrorCallback(
                error.errorCode,
                error.description?.toString().orEmpty(),
                request.url?.toString(),
            )
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    override fun onRenderProcessGone(
        view: WebView?,
        detail: RenderProcessGoneDetail?,
    ): Boolean {
        onRenderProcessGoneCallback()
        return true
    }
}

class StudioWebChromeClient(
    private val onProgressChangedCallback: (Int) -> Unit,
    private val onShowFileChooserCallback: (
        filePathCallback: ValueCallback<Array<Uri>>,
        fileChooserParams: FileChooserParams?,
    ) -> Boolean,
    private val onWebPermissionRequestCallback: (PermissionRequest) -> Unit,
    private val onShowCustomViewCallback: (view: View?, callback: CustomViewCallback?) -> Unit,
    private val onHideCustomViewCallback: () -> Unit,
) : WebChromeClient() {

    override fun onProgressChanged(view: WebView?, newProgress: Int) {
        super.onProgressChanged(view, newProgress)
        onProgressChangedCallback(newProgress)
    }

    override fun onShowFileChooser(
        webView: WebView?,
        filePathCallback: ValueCallback<Array<Uri>>?,
        fileChooserParams: FileChooserParams?,
    ): Boolean {
        if (filePathCallback == null) return false
        return onShowFileChooserCallback(filePathCallback, fileChooserParams)
    }

    override fun onPermissionRequest(request: PermissionRequest?) {
        if (request == null) return
        onWebPermissionRequestCallback(request)
    }

    override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
        super.onShowCustomView(view, callback)
        onShowCustomViewCallback(view, callback)
    }

    override fun onHideCustomView() {
        super.onHideCustomView()
        onHideCustomViewCallback()
    }
}
