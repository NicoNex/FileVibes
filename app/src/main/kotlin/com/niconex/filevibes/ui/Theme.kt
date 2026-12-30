package com.niconex.filevibes.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import com.niconex.filevibes.R
import com.niconex.filevibes.data.Theme

// The desk a paper file lived on: ink blue, manila folders, a red rubber stamp.
private val InkLight = lightColorScheme(
    primary = Color(0xFF335AB1),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFDAE2FF),
    onPrimaryContainer = Color(0xFF001847),
    secondary = Color(0xFF765300),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFFFDEA7),
    onSecondaryContainer = Color(0xFF271900),
    tertiary = Color(0xFFA43B39),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFFDAD7),
    onTertiaryContainer = Color(0xFF410004),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    background = Color(0xFFFBF8FE),
    onBackground = Color(0xFF1B1B20),
    surface = Color(0xFFFBF8FE),
    onSurface = Color(0xFF1B1B20),
    surfaceVariant = Color(0xFFE1E1EF),
    onSurfaceVariant = Color(0xFF444651),
    outline = Color(0xFF757682),
    outlineVariant = Color(0xFFC5C5D3),
    inverseSurface = Color(0xFF303035),
    inverseOnSurface = Color(0xFFF2F0F6),
    inversePrimary = Color(0xFFB1C5FF),
    surfaceTint = Color(0xFF335AB1),
    surfaceDim = Color(0xFFDBD9DF),
    surfaceBright = Color(0xFFFBF8FE),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF5F3F9),
    surfaceContainer = Color(0xFFEFEDF3),
    surfaceContainerHigh = Color(0xFFE9E7ED),
    surfaceContainerHighest = Color(0xFFE4E1E7),
)

private val InkDark = darkColorScheme(
    primary = Color(0xFFB1C5FF),
    onPrimary = Color(0xFF002C72),
    primaryContainer = Color(0xFF124298),
    onPrimaryContainer = Color(0xFFDAE2FF),
    secondary = Color(0xFFF4BE55),
    onSecondary = Color(0xFF412D00),
    secondaryContainer = Color(0xFF5E4200),
    onSecondaryContainer = Color(0xFFFFDEA7),
    tertiary = Color(0xFFFFB3AE),
    onTertiary = Color(0xFF640A10),
    tertiaryContainer = Color(0xFF842324),
    onTertiaryContainer = Color(0xFFFFDAD7),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF121317),
    onBackground = Color(0xFFE4E1E7),
    surface = Color(0xFF121317),
    onSurface = Color(0xFFE4E1E7),
    surfaceVariant = Color(0xFF444651),
    onSurfaceVariant = Color(0xFFC5C5D3),
    outline = Color(0xFF8F909C),
    outlineVariant = Color(0xFF444651),
    inverseSurface = Color(0xFFE4E1E7),
    inverseOnSurface = Color(0xFF303035),
    inversePrimary = Color(0xFF335AB1),
    surfaceTint = Color(0xFFB1C5FF),
    surfaceDim = Color(0xFF121317),
    surfaceBright = Color(0xFF39393D),
    surfaceContainerLowest = Color(0xFF0D0E12),
    surfaceContainerLow = Color(0xFF1B1B20),
    surfaceContainer = Color(0xFF1F1F24),
    surfaceContainerHigh = Color(0xFF292A2E),
    surfaceContainerHighest = Color(0xFF343439),
)

@OptIn(ExperimentalTextApi::class)
private fun face(weight: Int, width: Float, round: Float) = Font(
    R.font.google_sans_flex, FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight), FontVariation.width(width), FontVariation.Setting("ROND", round)),
)

private val Body = FontFamily(face(400, 100f, 0f), face(500, 100f, 0f), face(700, 100f, 0f))

/** Titles set wide and round, as on a folder's tab; names and figures stay plain. */
private val Display = FontFamily(face(500, 112f, 100f), face(600, 112f, 100f), face(700, 118f, 100f))

private val Type = Typography().run {
    fun TextStyle.body() = copy(fontFamily = Body)
    fun TextStyle.display(weight: Int = 600) = copy(fontFamily = Display, fontWeight = FontWeight(weight))
    copy(
        displayLarge = displayLarge.display(), displayMedium = displayMedium.display(), displaySmall = displaySmall.display(),
        headlineLarge = headlineLarge.display(), headlineMedium = headlineMedium.display(), headlineSmall = headlineSmall.display(),
        titleLarge = titleLarge.display(), titleMedium = titleMedium.body(), titleSmall = titleSmall.body(),
        bodyLarge = bodyLarge.body(), bodyMedium = bodyMedium.body(), bodySmall = bodySmall.body(),
        labelLarge = labelLarge.body(), labelMedium = labelMedium.body(), labelSmall = labelSmall.body(),
        displaySmallEmphasized = displaySmallEmphasized.display(700), headlineLargeEmphasized = headlineLargeEmphasized.display(700),
        headlineMediumEmphasized = headlineMediumEmphasized.display(700), headlineSmallEmphasized = headlineSmallEmphasized.display(700),
        titleLargeEmphasized = titleLargeEmphasized.display(700), titleMediumEmphasized = titleMediumEmphasized.body(),
        bodyLargeEmphasized = bodyLargeEmphasized.body(), labelLargeEmphasized = labelLargeEmphasized.body(),
    )
}

@Composable
fun isDark(theme: Theme) = when (theme) {
    Theme.System -> isSystemInDarkTheme()
    Theme.Light -> false
    Theme.Dark -> true
}

@Composable
fun FileVibesTheme(theme: Theme, wallpaper: Boolean, content: @Composable () -> Unit) {
    val dark = isDark(theme)
    val context = LocalContext.current
    MaterialExpressiveTheme(
        colorScheme = when {
            wallpaper && Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            dark -> InkDark
            else -> InkLight
        },
        motionScheme = MotionScheme.expressive(),
        typography = Type,
        content = content,
    )
}
