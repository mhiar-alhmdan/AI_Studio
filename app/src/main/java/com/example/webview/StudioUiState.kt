package com.example.webview

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class WebErrorInfo(
    val errorCode: Int,
    val description: String,
    val failingUrl: String?,
)

enum class ToastBannerKind {
    BlockedDomain,
    DownloadSaved,
    DownloadFailed,
}

data class StudioToastBanner(
    val id: Long,
    val kind: ToastBannerKind,
    val detail: String?,
)

data class StudioUiState(
    val loadProgress: Int = 0,
    val isLoading: Boolean = true,
    val hasCommittedFirstPaint: Boolean = false,
    val error: WebErrorInfo? = null,
    val toastBanner: StudioToastBanner? = null,
    val isControlsSheetOpen: Boolean = false,
    val keepAliveEnabled: Boolean = true,
    val isKeepAliveServiceRunning: Boolean = false,
    val touchRevealEnabled: Boolean = true,
    val desktopModeEnabled: Boolean = false,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val isInFullscreenMedia: Boolean = false,
)

class StudioViewModel : ViewModel() {
    private val _uiState = MutableStateFlow(StudioUiState())
    val uiState: StateFlow<StudioUiState> = _uiState.asStateFlow()

    private var bannerCounter: Long = 0L

    fun syncPreferences(
        keepAliveEnabled: Boolean,
        touchRevealEnabled: Boolean,
        desktopModeEnabled: Boolean,
    ) {
        _uiState.update { state ->
            state.copy(
                keepAliveEnabled = keepAliveEnabled,
                touchRevealEnabled = touchRevealEnabled,
                desktopModeEnabled = desktopModeEnabled,
            )
        }
    }

    fun setKeepAliveServiceRunning(running: Boolean) {
        _uiState.update { state ->
            state.copy(isKeepAliveServiceRunning = running)
        }
    }

    fun setKeepAliveEnabled(enabled: Boolean) {
        _uiState.update { state ->
            state.copy(keepAliveEnabled = enabled)
        }
    }

    fun setTouchRevealEnabled(enabled: Boolean) {
        _uiState.update { state ->
            state.copy(touchRevealEnabled = enabled)
        }
    }

    fun setDesktopModeEnabled(enabled: Boolean) {
        _uiState.update { state ->
            state.copy(desktopModeEnabled = enabled)
        }
    }

    fun setControlsSheetOpen(open: Boolean) {
        _uiState.update { state ->
            state.copy(isControlsSheetOpen = open)
        }
    }

    fun setFullscreenMedia(inFullscreen: Boolean) {
        _uiState.update { state ->
            state.copy(isInFullscreenMedia = inFullscreen)
        }
    }

    fun updateNavigationCapabilities(canGoBack: Boolean, canGoForward: Boolean) {
        _uiState.update { state ->
            state.copy(canGoBack = canGoBack, canGoForward = canGoForward)
        }
    }

    fun onPageStarted() {
        _uiState.update { state ->
            state.copy(
                isLoading = true,
                error = null,
            )
        }
    }

    fun onProgressChanged(progress: Int) {
        val clamped = progress.coerceIn(0, 100)
        _uiState.update { state ->
            state.copy(
                loadProgress = clamped,
                isLoading = clamped < 100,
                hasCommittedFirstPaint = state.hasCommittedFirstPaint || clamped >= 35,
            )
        }
    }

    fun onPageCommitVisible() {
        _uiState.update { state ->
            state.copy(hasCommittedFirstPaint = true)
        }
    }

    fun onPageFinished(canGoBack: Boolean, canGoForward: Boolean) {
        _uiState.update { state ->
            state.copy(
                loadProgress = 100,
                isLoading = false,
                hasCommittedFirstPaint = true,
                canGoBack = canGoBack,
                canGoForward = canGoForward,
            )
        }
    }

    fun onMainFrameError(errorCode: Int, description: String, failingUrl: String?) {
        _uiState.update { state ->
            state.copy(
                isLoading = false,
                hasCommittedFirstPaint = true,
                error = WebErrorInfo(
                    errorCode = errorCode,
                    description = description,
                    failingUrl = failingUrl,
                ),
            )
        }
    }

    fun clearError() {
        _uiState.update { state ->
            state.copy(
                error = null,
                isLoading = true,
            )
        }
    }

    fun onDomainBlocked(host: String?) {
        emitBanner(ToastBannerKind.BlockedDomain, host)
    }

    fun onDownloadSaved(fileName: String) {
        emitBanner(ToastBannerKind.DownloadSaved, fileName)
    }

    fun onDownloadFailed() {
        emitBanner(ToastBannerKind.DownloadFailed, null)
    }

    fun dismissToastBanner(bannerId: Long) {
        _uiState.update { state ->
            if (state.toastBanner?.id == bannerId) {
                state.copy(toastBanner = null)
            } else {
                state
            }
        }
    }

    private fun emitBanner(kind: ToastBannerKind, detail: String?) {
        bannerCounter += 1L
        _uiState.update { state ->
            state.copy(
                toastBanner = StudioToastBanner(
                    id = bannerCounter,
                    kind = kind,
                    detail = detail,
                ),
            )
        }
    }
}
