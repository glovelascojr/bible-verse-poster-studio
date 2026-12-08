package com.catholicstudio.bibleverseposter.core.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.catholicstudio.bibleverseposter.domain.model.AppThemeMode

private val LightColorScheme = lightColorScheme(
    primary = BurgundyPrimary,
    onPrimary = IvoryOnPrimary,
    primaryContainer = RoseParchmentContainer,
    onPrimaryContainer = BurgundyDeepText,
    secondary = BronzeSecondary,
    onSecondary = LinenOnSecondary,
    secondaryContainer = LinenGoldContainer,
    onSecondaryContainer = WalnutDeepText,
    tertiary = AntiqueGold,
    onTertiary = GoldOnTertiary,
    tertiaryContainer = ChampagneGoldContainer,
    onTertiaryContainer = GoldDeepText,
    background = IvoryBackground,
    onBackground = EspressoInk,
    surface = CreamSurface,
    onSurface = EspressoInk,
    surfaceVariant = ParchmentVariant,
    onSurfaceVariant = UmberMuted,
    surfaceContainerLowest = SurfaceLowestLight,
    surfaceContainerLow = SurfaceLowLight,
    surfaceContainer = SurfaceContainerLight,
    surfaceContainerHigh = SurfaceHighLight,
    surfaceContainerHighest = SurfaceHighestLight,
    outline = OutlineWarm,
    outlineVariant = OutlineSubtle,
    error = ErrorLight
)

private val DarkColorScheme = darkColorScheme(
    primary = BurgundySoftDark,
    onPrimary = BurgundyInkDark,
    primaryContainer = BurgundyRichContainer,
    onPrimaryContainer = RoseLightText,
    secondary = SandGoldDark,
    onSecondary = SandInkDark,
    secondaryContainer = WalnutDarkContainer,
    onSecondaryContainer = LinenLightText,
    tertiary = BrushedGoldDark,
    onTertiary = GoldInkDark,
    tertiaryContainer = GoldDarkContainer,
    onTertiaryContainer = ChampagneLightText,
    background = NocturneBackground,
    onBackground = IvoryInk,
    surface = NocturneSurface,
    onSurface = IvoryInk,
    surfaceVariant = NocturneVariant,
    onSurfaceVariant = RoseTaupeMuted,
    surfaceContainerLowest = SurfaceLowestDark,
    surfaceContainerLow = SurfaceLowDark,
    surfaceContainer = SurfaceContainerDark,
    surfaceContainerHigh = SurfaceHighDark,
    surfaceContainerHighest = SurfaceHighestDark,
    outline = OutlineDark,
    outlineVariant = OutlineSubtleDark,
    error = ErrorDark
)

@Composable
fun BibleVersePosterTheme(
    themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    content: @Composable () -> Unit
) {
    val useDarkTheme = when (themeMode) {
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
        AppThemeMode.LIGHT -> false
        AppThemeMode.DARK -> true
    }

    val colorScheme = if (useDarkTheme) DarkColorScheme else LightColorScheme

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = !useDarkTheme
                    isAppearanceLightNavigationBars = !useDarkTheme
                }
            }
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = StudioTypography,
        shapes = StudioShapes,
        content = content
    )
}
