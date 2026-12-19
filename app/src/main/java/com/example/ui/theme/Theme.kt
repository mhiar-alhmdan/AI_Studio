package com.example.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val StudioDarkColorScheme = darkColorScheme(
    primary = StudioCobaltLight,
    onPrimary = StudioObsidian,
    primaryContainer = Color(0xFF173664),
    onPrimaryContainer = Color(0xFFD6E6FF),
    secondary = StudioCyanAccent,
    onSecondary = StudioObsidian,
    tertiary = StudioCyanAccent,
    background = StudioObsidian,
    onBackground = StudioOnDark,
    surface = StudioSurfaceDark,
    onSurface = StudioOnDark,
    surfaceVariant = StudioSurfaceHighDark,
    onSurfaceVariant = StudioOnDarkMuted,
    outline = StudioOutlineDark,
    error = StudioErrorDark,
    errorContainer = StudioErrorContainerDark,
    onErrorContainer = Color(0xFFFFDAD6),
)

private val StudioLightColorScheme = lightColorScheme(
    primary = StudioCobalt,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCE8FF),
    onPrimaryContainer = Color(0xFF0A2A66),
    secondary = StudioCyanDeep,
    onSecondary = Color.White,
    tertiary = StudioCyanDeep,
    background = StudioSnow,
    onBackground = StudioOnLight,
    surface = StudioSurfaceLight,
    onSurface = StudioOnLight,
    surfaceVariant = StudioSurfaceHighLight,
    onSurfaceVariant = StudioOnLightMuted,
    outline = StudioOutlineLight,
    error = StudioErrorLight,
    errorContainer = StudioErrorContainerLight,
    onErrorContainer = Color(0xFF690005),
)

@Composable
fun AIStudioWrapperTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> StudioDarkColorScheme
        else -> StudioLightColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = StudioTypography,
        content = content,
    )
}
