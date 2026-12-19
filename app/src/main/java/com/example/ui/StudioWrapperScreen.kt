package com.example.ui

import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.R
import com.example.webview.StudioToastBanner
import com.example.webview.StudioUiState
import com.example.webview.ToastBannerKind
import com.example.webview.WebErrorInfo
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

@Composable
fun StudioWrapperScreen(
    webView: WebView?,
    fullscreenView: View?,
    uiState: StudioUiState,
    onRetry: () -> Unit,
    onGoBack: () -> Unit,
    onGoForward: () -> Unit,
    onGoHome: () -> Unit,
    onOpenControls: () -> Unit,
    onDismissControls: () -> Unit,
    onToggleKeepAlive: (Boolean) -> Unit,
    onToggleTouchReveal: (Boolean) -> Unit,
    onToggleDesktopMode: (Boolean) -> Unit,
    onOpenBatterySettings: () -> Unit,
    onDismissToastBanner: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val activeBanner = uiState.toastBanner
    LaunchedEffect(activeBanner?.id) {
        if (activeBanner != null) {
            delay(3000L)
            onDismissToastBanner(activeBanner.id)
        }
    }

    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing),
        ) {
            val density = LocalDensity.current
            val maxHeightPx = with(density) { maxHeight.toPx() }
            val handleHeightPx = with(density) { 48.dp.toPx() }
            val topMarginPx = with(density) { 56.dp.toPx() }
            val bottomMarginPx = with(density) { 104.dp.toPx() }
            var handleOffsetY by remember { mutableFloatStateOf(-1f) }
            val effectiveOffsetY = if (handleOffsetY < 0f) {
                (maxHeightPx * 0.35f).coerceIn(topMarginPx, (maxHeightPx - bottomMarginPx).coerceAtLeast(topMarginPx))
            } else {
                handleOffsetY.coerceIn(topMarginPx, (maxHeightPx - handleHeightPx - bottomMarginPx).coerceAtLeast(topMarginPx))
            }

            if (webView != null) {
                key(webView) {
                    AndroidView(
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("studio_webview"),
                        factory = {
                            (webView.parent as? ViewGroup)?.removeView(webView)
                            webView.layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT,
                            )
                            webView
                        },
                    )
                }
            }

            // Fullscreen video / media container when WebChromeClient enters custom view mode.
            if (fullscreenView != null) {
                key(fullscreenView) {
                    AndroidView(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black)
                            .testTag("fullscreen_media_view"),
                        factory = {
                            (fullscreenView.parent as? ViewGroup)?.removeView(fullscreenView)
                            fullscreenView.layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT,
                            )
                            fullscreenView
                        },
                    )
                }
            }

            // Initial connecting veil prevents a blank frame before first paint.
            AnimatedVisibility(
                visible = !uiState.hasCommittedFirstPaint && uiState.error == null,
                enter = fadeIn(),
                exit = fadeOut(),
            ) {
                InitialConnectingOverlay()
            }

            // Native offline / main-frame error overlay.
            AnimatedVisibility(
                visible = uiState.error != null,
                enter = fadeIn(),
                exit = fadeOut(),
            ) {
                uiState.error?.let { errorInfo ->
                    StudioErrorOverlay(
                        error = errorInfo,
                        onRetry = onRetry,
                        onGoHome = onGoHome,
                    )
                }
            }

            // Slim cobalt-to-cyan progress rail pinned to the top safe area.
            AnimatedVisibility(
                visible = uiState.isLoading && uiState.error == null && uiState.hasCommittedFirstPaint && fullscreenView == null,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.TopCenter),
            ) {
                SlimLoadingProgressRail(progress = uiState.loadProgress)
            }

            // Draggable right-edge translucent handle for Studio Controls (48.dp touch target).
            if (fullscreenView == null && uiState.error == null) {
                EdgeControlsHandle(
                    onClick = onOpenControls,
                    onDragDelta = { delta ->
                        val minY = topMarginPx
                        val maxY = (maxHeightPx - handleHeightPx - bottomMarginPx).coerceAtLeast(minY)
                        val base = if (handleOffsetY < 0f) effectiveOffsetY else handleOffsetY
                        handleOffsetY = (base + delta).coerceIn(minY, maxY)
                    },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset { IntOffset(x = 0, y = effectiveOffsetY.roundToInt()) },
                )
            }

            // Subtle floating feedback pill for downloads and blocked external links.
            AnimatedVisibility(
                visible = activeBanner != null && fullscreenView == null,
                enter = slideInVertically(
                    animationSpec = spring(dampingRatio = 0.85f, stiffness = 420f),
                    initialOffsetY = { it },
                ) + fadeIn(),
                exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 16.dp, vertical = 16.dp),
            ) {
                activeBanner?.let { banner ->
                    StudioFeedbackPill(
                        banner = banner,
                        onDismiss = { onDismissToastBanner(banner.id) },
                    )
                }
            }
        }
    }

    if (uiState.isControlsSheetOpen) {
        StudioControlsSheet(
            uiState = uiState,
            onDismiss = onDismissControls,
            onGoBack = onGoBack,
            onGoForward = onGoForward,
            onReload = onRetry,
            onGoHome = onGoHome,
            onToggleKeepAlive = onToggleKeepAlive,
            onToggleTouchReveal = onToggleTouchReveal,
            onToggleDesktopMode = onToggleDesktopMode,
            onOpenBatterySettings = onOpenBatterySettings,
        )
    }
}

@Composable
private fun EdgeControlsHandle(
    onClick: () -> Unit,
    onDragDelta: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val handleLabel = stringResource(R.string.cd_open_studio_controls)

    Box(
        modifier = modifier
            .size(width = 48.dp, height = 48.dp)
            .pointerInput(Unit) {
                detectVerticalDragGestures { change, dragAmount ->
                    change.consume()
                    onDragDelta(dragAmount)
                }
            }
            .clickable(onClick = onClick)
            .semantics { contentDescription = handleLabel }
            .testTag("studio_controls_handle"),
        contentAlignment = Alignment.CenterEnd,
    ) {
        Surface(
            modifier = Modifier
                .size(width = 28.dp, height = 42.dp)
                .border(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
                    shape = RoundedCornerShape(topStart = 14.dp, bottomStart = 14.dp),
                ),
            shape = RoundedCornerShape(topStart = 14.dp, bottomStart = 14.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.86f),
            tonalElevation = 6.dp,
            shadowElevation = 4.dp,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Rounded.Tune,
                    contentDescription = stringResource(R.string.cd_controls_handle_icon),
                    tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f),
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@Composable
private fun SlimLoadingProgressRail(progress: Int) {
    val animatedFraction by animateFloatAsState(
        targetValue = (progress / 100f).coerceIn(0.06f, 1f),
        animationSpec = spring(stiffness = 380f),
        label = "webview_loading_progress",
    )
    val primaryColor = MaterialTheme.colorScheme.primary
    val accentColor = MaterialTheme.colorScheme.secondary
    val progressLabel = stringResource(R.string.cd_loading_progress)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(2.5.dp)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
            .semantics { contentDescription = progressLabel }
            .testTag("loading_progress_bar"),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(animatedFraction)
                .height(2.5.dp)
                .background(
                    brush = Brush.horizontalGradient(
                        colors = listOf(primaryColor, accentColor),
                    ),
                ),
        )
    }
}

@Composable
private fun InitialConnectingOverlay() {
    val glowPrimary = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
    val glowSecondary = MaterialTheme.colorScheme.secondary.copy(alpha = 0.08f)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .drawBehind {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(glowPrimary, glowSecondary, Color.Transparent),
                        center = Offset(size.width * 0.5f, size.height * 0.44f),
                        radius = size.minDimension * 0.52f,
                    ),
                )
            }
            .testTag("initial_connecting_overlay"),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(20.dp),
            modifier = Modifier.padding(horizontal = 32.dp),
        ) {
            Image(
                painter = painterResource(id = R.drawable.ai_studio_mono_icon_1797672739844),
                contentDescription = stringResource(R.string.app_name),
                modifier = Modifier
                    .size(72.dp)
                    .clip(RoundedCornerShape(20.dp)),
            )
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(R.string.loading_studio_label),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                CircularProgressIndicator(
                    modifier = Modifier.size(24.dp),
                    strokeWidth = 2.5.dp,
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun StudioErrorOverlay(
    error: WebErrorInfo,
    onRetry: () -> Unit,
    onGoHome: () -> Unit,
) {
    val auraColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .drawBehind {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(auraColor, Color.Transparent),
                        center = Offset(size.width * 0.5f, size.height * 0.36f),
                        radius = size.minDimension * 0.58f,
                    ),
                )
            }
            .padding(24.dp)
            .testTag("error_overlay"),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 440.dp)
                .border(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
                    shape = RoundedCornerShape(24.dp),
                ),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 4.dp,
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CloudOff,
                        contentDescription = stringResource(R.string.cd_error_icon),
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(30.dp),
                    )
                }

                Text(
                    text = stringResource(R.string.error_title_offline),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                )

                Text(
                    text = stringResource(R.string.error_subtitle_generic),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )

                if (error.description.isNotBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text(
                            text = error.description,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))

                Button(
                    onClick = onRetry,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("retry_button"),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = stringResource(R.string.cd_retry_icon),
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.action_retry),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }

                OutlinedButton(
                    onClick = onGoHome,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("go_home_button"),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Home,
                        contentDescription = stringResource(R.string.cd_home_icon),
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.action_go_home),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        }
    }
}

@Composable
private fun StudioFeedbackPill(
    banner: StudioToastBanner,
    onDismiss: () -> Unit,
) {
    val icon = when (banner.kind) {
        ToastBannerKind.BlockedDomain -> Icons.Rounded.Block
        ToastBannerKind.DownloadSaved -> Icons.Rounded.DownloadDone
        ToastBannerKind.DownloadFailed -> Icons.Rounded.ErrorOutline
    }
    val iconTint = when (banner.kind) {
        ToastBannerKind.BlockedDomain -> MaterialTheme.colorScheme.error
        ToastBannerKind.DownloadSaved -> MaterialTheme.colorScheme.primary
        ToastBannerKind.DownloadFailed -> MaterialTheme.colorScheme.error
    }
    val iconDescription = when (banner.kind) {
        ToastBannerKind.BlockedDomain -> stringResource(R.string.cd_blocked_icon)
        ToastBannerKind.DownloadSaved, ToastBannerKind.DownloadFailed -> stringResource(R.string.cd_download_icon)
    }
    val message = when (banner.kind) {
        ToastBannerKind.BlockedDomain -> if (!banner.detail.isNullOrBlank()) {
            stringResource(R.string.blocked_domain_message, banner.detail)
        } else {
            stringResource(R.string.blocked_unknown_scheme_message)
        }
        ToastBannerKind.DownloadSaved -> stringResource(
            R.string.download_started_message,
            banner.detail.orEmpty(),
        )
        ToastBannerKind.DownloadFailed -> stringResource(R.string.download_failed_message)
    }

    Surface(
        modifier = Modifier
            .widthIn(max = 460.dp)
            .border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f),
                shape = RoundedCornerShape(16.dp),
            )
            .testTag("studio_feedback_banner"),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 6.dp,
        shadowElevation = 8.dp,
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = iconDescription,
                tint = iconTint,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("dismiss_feedback_banner_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.action_dismiss),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}
