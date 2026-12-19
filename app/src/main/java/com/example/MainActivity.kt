package com.example

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.example.service.StudioKeepAliveService
import com.example.ui.StudioWrapperScreen
import com.example.ui.theme.AIStudioWrapperTheme
import com.example.webview.DomainDecision
import com.example.webview.StudioDownloadHandler
import com.example.webview.StudioPreferences
import com.example.webview.StudioSessionHolder
import com.example.webview.StudioTouchEnhancer
import com.example.webview.StudioViewModel
import com.example.webview.StudioWebChromeClient
import com.example.webview.StudioWebConfig
import com.example.webview.StudioWebViewClient
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val viewModel: StudioViewModel by viewModels()
    private lateinit var preferences: StudioPreferences
    private lateinit var downloadHandler: StudioDownloadHandler

    private var retainedWebView by mutableStateOf<WebView?>(null)
    private var fullscreenCustomView by mutableStateOf<View?>(null)
    private var fullscreenCustomViewCallback: WebChromeClient.CustomViewCallback? = null
    private var isSystemDarkTheme by mutableStateOf(false)

    private var pendingFilePathCallback: ValueCallback<Array<Uri>>? = null
    private var pendingWebPermissionRequest: PermissionRequest? = null

    private val fileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val callback = pendingFilePathCallback
        pendingFilePathCallback = null
        val selectedUris = StudioWebConfig.extractFileChooserResults(result.resultCode, result.data)
        callback?.onReceiveValue(selectedUris)
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { _ ->
        // Foreground service works even if notification is hidden, so start whenever enabled.
        if (preferences.keepAliveEnabled) {
            StudioKeepAliveService.start(this)
        }
    }

    private val webMediaPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        val request = pendingWebPermissionRequest
        pendingWebPermissionRequest = null
        if (request == null) return@registerForActivityResult

        val grantedResources = request.resources.filter { resource ->
            when (resource) {
                PermissionRequest.RESOURCE_AUDIO_CAPTURE ->
                    grants[Manifest.permission.RECORD_AUDIO] == true ||
                        hasPermission(Manifest.permission.RECORD_AUDIO)
                PermissionRequest.RESOURCE_VIDEO_CAPTURE ->
                    grants[Manifest.permission.CAMERA] == true ||
                        hasPermission(Manifest.permission.CAMERA)
                else -> false
            }
        }

        if (grantedResources.isNotEmpty()) {
            request.grant(grantedResources.toTypedArray())
        } else {
            request.deny()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        preferences = StudioPreferences(this)
        isSystemDarkTheme = isNightMode(resources.configuration)
        applyEdgeToEdgeSystemBars(resources.configuration)

        viewModel.syncPreferences(
            keepAliveEnabled = preferences.keepAliveEnabled,
            touchRevealEnabled = preferences.touchRevealActionsEnabled,
            desktopModeEnabled = preferences.desktopModeEnabled,
        )

        downloadHandler = StudioDownloadHandler(
            appContext = applicationContext,
            currentUrlProvider = { retainedWebView?.url },
            onDownloadSuccess = viewModel::onDownloadSaved,
            onDownloadFailure = viewModel::onDownloadFailed,
        )

        val webView = StudioSessionHolder.obtainWebView(
            activityContext = this,
            desktopMode = preferences.desktopModeEnabled,
        ) { created ->
            bindWebViewClients(created)
        }
        // Re-bind callbacks so they always point to the current Activity & ViewModel instance.
        bindWebViewClients(webView)
        updateWebViewBackground(webView, isSystemDarkTheme)
        retainedWebView = webView

        if (!StudioSessionHolder.hasLoadedInitialUrl) {
            val savedWebState = savedInstanceState?.getBundle(KEY_WEBVIEW_STATE)
            val restored = savedWebState != null && webView.restoreState(savedWebState) != null
            StudioSessionHolder.markInitialLoadStarted()
            if (!restored) {
                webView.loadUrl(StudioWebConfig.INITIAL_URL)
            } else {
                viewModel.onPageCommitVisible()
            }
        } else {
            viewModel.onPageCommitVisible()
            viewModel.updateNavigationCapabilities(
                canGoBack = webView.canGoBack(),
                canGoForward = webView.canGoForward(),
            )
            StudioTouchEnhancer.inject(webView, webView.url, preferences.touchRevealActionsEnabled)
        }

        lifecycleScope.launch {
            StudioKeepAliveService.isRunning.collect { running ->
                viewModel.setKeepAliveServiceRunning(running)
            }
        }

        if (preferences.keepAliveEnabled) {
            startKeepAliveIfPermitted()
        }

        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (fullscreenCustomView != null) {
                        exitFullscreenCustomView()
                        return
                    }
                    if (viewModel.uiState.value.isControlsSheetOpen) {
                        viewModel.setControlsSheetOpen(false)
                        return
                    }
                    val currentWebView = retainedWebView
                    if (currentWebView != null && currentWebView.canGoBack()) {
                        currentWebView.goBack()
                    } else {
                        moveTaskToBack(true)
                    }
                }
            },
        )

        setContent {
            AIStudioWrapperTheme(darkTheme = isSystemDarkTheme) {
                val uiState by viewModel.uiState.collectAsStateWithLifecycle()
                StudioWrapperScreen(
                    webView = retainedWebView,
                    fullscreenView = fullscreenCustomView,
                    uiState = uiState,
                    onRetry = ::reloadCurrentPage,
                    onGoBack = { retainedWebView?.takeIf { it.canGoBack() }?.goBack() },
                    onGoForward = { retainedWebView?.takeIf { it.canGoForward() }?.goForward() },
                    onGoHome = ::navigateHome,
                    onOpenControls = {
                        retainedWebView?.let { wv ->
                            viewModel.updateNavigationCapabilities(wv.canGoBack(), wv.canGoForward())
                        }
                        viewModel.setControlsSheetOpen(true)
                    },
                    onDismissControls = { viewModel.setControlsSheetOpen(false) },
                    onToggleKeepAlive = ::setKeepAliveEnabled,
                    onToggleTouchReveal = ::setTouchRevealEnabled,
                    onToggleDesktopMode = ::setDesktopModeEnabled,
                    onOpenBatterySettings = ::openBatteryOptimizationSettings,
                    onDismissToastBanner = viewModel::dismissToastBanner,
                )
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val darkNow = isNightMode(newConfig)
        isSystemDarkTheme = darkNow
        applyEdgeToEdgeSystemBars(newConfig)
        retainedWebView?.let { updateWebViewBackground(it, darkNow) }
    }

    override fun onResume() {
        super.onResume()
        // Never reload on resume; keep JS timers running smoothly for active generations.
        retainedWebView?.resumeTimers()
        if (preferences.keepAliveEnabled && !StudioKeepAliveService.isRunning.value) {
            StudioKeepAliveService.start(this)
        }
    }

    override fun onPause() {
        super.onPause()
        CookieManager.getInstance().flush()
    }

    override fun onStop() {
        super.onStop()
        CookieManager.getInstance().flush()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        retainedWebView?.let { activeWebView ->
            val webViewBundle = Bundle()
            activeWebView.saveState(webViewBundle)
            outState.putBundle(KEY_WEBVIEW_STATE, webViewBundle)
        }
    }

    override fun onDestroy() {
        cancelPendingFileChooser()
        pendingWebPermissionRequest?.deny()
        pendingWebPermissionRequest = null
        exitFullscreenCustomView()

        // Keep WebView alive inside StudioSessionHolder while background keep-alive is active.
        if (isFinishing && !preferences.keepAliveEnabled) {
            StudioSessionHolder.destroyCompletely()
        } else {
            StudioSessionHolder.detachFromActivity(applicationContext)
        }
        retainedWebView = null
        super.onDestroy()
    }

    private fun bindWebViewClients(webView: WebView) {
        webView.removeJavascriptInterface(StudioDownloadHandler.BRIDGE_NAME)
        webView.addJavascriptInterface(downloadHandler, StudioDownloadHandler.BRIDGE_NAME)

        webView.setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            downloadHandler.handleWebViewDownload(
                webView = webView,
                url = url,
                userAgent = userAgent,
                contentDisposition = contentDisposition,
                mimeType = mimeType,
            )
        }

        webView.webViewClient = StudioWebViewClient(
            onPageStartedCallback = viewModel::onPageStarted,
            onPageCommitVisibleCallback = { url ->
                viewModel.onPageCommitVisible()
                StudioTouchEnhancer.inject(webView, url, preferences.touchRevealActionsEnabled)
            },
            onPageFinishedCallback = { view, url ->
                viewModel.onPageFinished(
                    canGoBack = view?.canGoBack() == true,
                    canGoForward = view?.canGoForward() == true,
                )
                if (view != null) {
                    StudioTouchEnhancer.inject(view, url, preferences.touchRevealActionsEnabled)
                }
            },
            onMainFrameErrorCallback = viewModel::onMainFrameError,
            onDomainBlockedCallback = viewModel::onDomainBlocked,
            onRenderProcessGoneCallback = ::recoverFromRenderProcessCrash,
        )

        webView.webChromeClient = StudioWebChromeClient(
            onProgressChangedCallback = viewModel::onProgressChanged,
            onShowFileChooserCallback = ::openFileChooser,
            onWebPermissionRequestCallback = ::handleWebPermissionRequest,
            onShowCustomViewCallback = ::enterFullscreenCustomView,
            onHideCustomViewCallback = ::exitFullscreenCustomView,
        )
    }

    private fun handleWebPermissionRequest(request: PermissionRequest) {
        val origin = request.origin?.toString()
        if (!StudioWebConfig.isAiStudioUrl(origin)) {
            request.deny()
            return
        }

        val neededPermissions = mutableListOf<String>()
        val allowedResources = mutableListOf<String>()

        for (resource in request.resources) {
            when (resource) {
                PermissionRequest.RESOURCE_AUDIO_CAPTURE -> {
                    allowedResources.add(resource)
                    if (!hasPermission(Manifest.permission.RECORD_AUDIO)) {
                        neededPermissions.add(Manifest.permission.RECORD_AUDIO)
                    }
                }
                PermissionRequest.RESOURCE_VIDEO_CAPTURE -> {
                    allowedResources.add(resource)
                    if (!hasPermission(Manifest.permission.CAMERA)) {
                        neededPermissions.add(Manifest.permission.CAMERA)
                    }
                }
            }
        }

        if (allowedResources.isEmpty()) {
            request.deny()
            return
        }

        if (neededPermissions.isEmpty()) {
            request.grant(allowedResources.toTypedArray())
        } else {
            pendingWebPermissionRequest?.deny()
            pendingWebPermissionRequest = request
            webMediaPermissionLauncher.launch(neededPermissions.toTypedArray())
        }
    }

    private fun enterFullscreenCustomView(view: View?, callback: WebChromeClient.CustomViewCallback?) {
        if (view == null) {
            callback?.onCustomViewHidden()
            return
        }
        exitFullscreenCustomView()
        fullscreenCustomView = view
        fullscreenCustomViewCallback = callback
        viewModel.setFullscreenMedia(true)
    }

    private fun exitFullscreenCustomView() {
        fullscreenCustomView = null
        fullscreenCustomViewCallback?.onCustomViewHidden()
        fullscreenCustomViewCallback = null
        viewModel.setFullscreenMedia(false)
    }

    private fun startKeepAliveIfPermitted() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !hasPermission(Manifest.permission.POST_NOTIFICATIONS)
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            StudioKeepAliveService.start(this)
        }
    }

    private fun setKeepAliveEnabled(enabled: Boolean) {
        preferences.keepAliveEnabled = enabled
        viewModel.setKeepAliveEnabled(enabled)
        if (enabled) {
            startKeepAliveIfPermitted()
        } else {
            StudioKeepAliveService.stop(this)
        }
    }

    private fun setTouchRevealEnabled(enabled: Boolean) {
        preferences.touchRevealActionsEnabled = enabled
        viewModel.setTouchRevealEnabled(enabled)
        retainedWebView?.let { webView ->
            StudioTouchEnhancer.setTouchRevealEnabled(webView, webView.url, enabled)
        }
    }

    private fun setDesktopModeEnabled(enabled: Boolean) {
        if (preferences.desktopModeEnabled == enabled) return
        preferences.desktopModeEnabled = enabled
        viewModel.setDesktopModeEnabled(enabled)
        retainedWebView?.let { webView ->
            StudioWebConfig.updateDesktopMode(webView, desktopMode = enabled)
            webView.reload()
        }
    }

    private fun openBatteryOptimizationSettings() {
        val batteryIntent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
        try {
            startActivity(batteryIntent)
        } catch (_: ActivityNotFoundException) {
            val appDetailsIntent = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", packageName, null),
            )
            try {
                startActivity(appDetailsIntent)
            } catch (_: ActivityNotFoundException) {
                // Settings activity unavailable on this device.
            }
        }
    }

    private fun applyEdgeToEdgeSystemBars(config: Configuration) {
        val dark = isNightMode(config)
        val style = if (dark) {
            SystemBarStyle.dark(COLOR_DARK_SURFACE)
        } else {
            SystemBarStyle.light(COLOR_LIGHT_SURFACE, COLOR_DARK_SURFACE)
        }
        enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
    }

    private fun updateWebViewBackground(webView: WebView, isDark: Boolean) {
        webView.setBackgroundColor(if (isDark) COLOR_DARK_SURFACE else COLOR_LIGHT_SURFACE)
    }

    private fun isNightMode(config: Configuration): Boolean {
        return (config.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    }

    private fun hasPermission(permission: String): Boolean {
        return ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
    }

    private fun openFileChooser(
        filePathCallback: ValueCallback<Array<Uri>>,
        fileChooserParams: WebChromeClient.FileChooserParams?,
    ): Boolean {
        cancelPendingFileChooser()
        val primaryIntent = StudioWebConfig.buildFileChooserIntent(fileChooserParams)
        return try {
            pendingFilePathCallback = filePathCallback
            fileChooserLauncher.launch(primaryIntent)
            true
        } catch (_: ActivityNotFoundException) {
            val fallbackIntent = Intent(Intent.ACTION_GET_CONTENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
                if (fileChooserParams?.mode == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE) {
                    putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                }
            }
            try {
                fileChooserLauncher.launch(fallbackIntent)
                true
            } catch (_: ActivityNotFoundException) {
                pendingFilePathCallback = null
                false
            }
        }
    }

    private fun cancelPendingFileChooser() {
        pendingFilePathCallback?.onReceiveValue(null)
        pendingFilePathCallback = null
    }

    private fun reloadCurrentPage() {
        val activeWebView = retainedWebView ?: return
        viewModel.clearError()
        if (activeWebView.url.isNullOrBlank()) {
            activeWebView.loadUrl(StudioWebConfig.INITIAL_URL)
        } else {
            activeWebView.reload()
        }
    }

    private fun navigateHome() {
        val activeWebView = retainedWebView ?: return
        viewModel.clearError()
        activeWebView.loadUrl(StudioWebConfig.INITIAL_URL)
    }

    private fun recoverFromRenderProcessCrash() {
        val lastUrl = retainedWebView?.url?.takeIf {
            StudioWebConfig.evaluateNavigation(it) == DomainDecision.Allowed
        } ?: StudioWebConfig.INITIAL_URL

        val freshWebView = StudioSessionHolder.recreateAfterRendererCrash(
            activityContext = this,
            desktopMode = preferences.desktopModeEnabled,
        ) { created ->
            bindWebViewClients(created)
        }
        updateWebViewBackground(freshWebView, isSystemDarkTheme)
        retainedWebView = freshWebView
        StudioSessionHolder.markInitialLoadStarted()
        viewModel.clearError()
        freshWebView.loadUrl(lastUrl)
    }

    companion object {
        private const val KEY_WEBVIEW_STATE = "studio_webview_state"
        private const val COLOR_DARK_SURFACE = 0xFF0F141E.toInt()
        private const val COLOR_LIGHT_SURFACE = 0xFFF6F9FE.toInt()
    }
}
