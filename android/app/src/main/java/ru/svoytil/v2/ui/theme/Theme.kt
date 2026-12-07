package ru.svoytil.v2.ui.theme

import androidx.compose.foundation.Image
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import ru.svoytil.v2.R

/**
 * Тема «Свой тыл» v2. Единый primary #4355B9, светлая + тёмная (07 §1.7).
 * Тёмная тема — полноправная отдельная палитра, а не инверсия.
 *
 * @param darkTheme явный флаг; null — следовать системной настройке (theme = SYSTEM).
 */
@Composable
fun SvoyTilTheme(
    darkTheme: Boolean? = null,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val useDark = darkTheme ?: isSystemInDarkTheme()

    val colorScheme = when {
        dynamicColor -> if (useDark) darkColorScheme() else lightColorScheme()
        useDark -> darkColorScheme(
            primary = DarkTokens.Primary,
            onPrimary = DarkTokens.OnPrimary,
            primaryContainer = DarkTokens.PrimaryContainer,
            onPrimaryContainer = DarkTokens.OnPrimaryContainer,
            secondary = DarkTokens.Secondary,
            onSecondary = DarkTokens.OnSecondary,
            secondaryContainer = DarkTokens.SecondaryContainer,
            onSecondaryContainer = DarkTokens.OnSecondaryContainer,
            tertiary = DarkTokens.Tertiary,
            onTertiary = DarkTokens.OnTertiary,
            tertiaryContainer = DarkTokens.TertiaryContainer,
            onTertiaryContainer = DarkTokens.OnTertiaryContainer,
            error = DarkTokens.Error,
            onError = DarkTokens.OnError,
            errorContainer = DarkTokens.ErrorContainer,
            onErrorContainer = DarkTokens.OnErrorContainer,
            background = DarkTokens.Background,
            onBackground = DarkTokens.OnBackground,
            surface = DarkTokens.Surface,
            onSurface = DarkTokens.OnSurface,
            surfaceVariant = DarkTokens.SurfaceVariant,
            onSurfaceVariant = DarkTokens.OnSurfaceVariant,
            surfaceContainerLowest = DarkTokens.SurfaceContainerLowest,
            surfaceContainerLow = DarkTokens.SurfaceContainerLow,
            surfaceContainer = DarkTokens.SurfaceContainer,
            surfaceContainerHigh = DarkTokens.SurfaceContainerHigh,
            surfaceContainerHighest = DarkTokens.SurfaceContainerHighest,
            inverseSurface = DarkTokens.InverseSurface,
            inverseOnSurface = DarkTokens.InverseOnSurface,
            inversePrimary = DarkTokens.InversePrimary,
            outline = DarkTokens.Outline,
            outlineVariant = DarkTokens.OutlineVariant,
            scrim = DarkTokens.Scrim,
        )
        else -> lightColorScheme(
            primary = LightTokens.Primary,
            onPrimary = LightTokens.OnPrimary,
            primaryContainer = LightTokens.PrimaryContainer,
            onPrimaryContainer = LightTokens.OnPrimaryContainer,
            secondary = LightTokens.Secondary,
            onSecondary = LightTokens.OnSecondary,
            secondaryContainer = LightTokens.SecondaryContainer,
            onSecondaryContainer = LightTokens.OnSecondaryContainer,
            tertiary = LightTokens.Tertiary,
            onTertiary = LightTokens.OnTertiary,
            tertiaryContainer = LightTokens.TertiaryContainer,
            onTertiaryContainer = LightTokens.OnTertiaryContainer,
            error = LightTokens.Error,
            onError = LightTokens.OnError,
            errorContainer = LightTokens.ErrorContainer,
            onErrorContainer = LightTokens.OnErrorContainer,
            background = LightTokens.Background,
            onBackground = LightTokens.OnBackground,
            surface = LightTokens.Surface,
            onSurface = LightTokens.OnSurface,
            surfaceVariant = LightTokens.SurfaceVariant,
            onSurfaceVariant = LightTokens.OnSurfaceVariant,
            surfaceContainerLowest = LightTokens.SurfaceContainerLowest,
            surfaceContainerLow = LightTokens.SurfaceContainerLow,
            surfaceContainer = LightTokens.SurfaceContainer,
            surfaceContainerHigh = LightTokens.SurfaceContainerHigh,
            surfaceContainerHighest = LightTokens.SurfaceContainerHighest,
            inverseSurface = LightTokens.InverseSurface,
            inverseOnSurface = LightTokens.InverseOnSurface,
            inversePrimary = LightTokens.InversePrimary,
            outline = LightTokens.Outline,
            outlineVariant = LightTokens.OutlineVariant,
            scrim = LightTokens.Scrim,
        )
    }

    val statusColors = if (useDark) DarkStatusColors else LightStatusColors

    CompositionLocalProvider(LocalStatusColors provides statusColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = AppTypography,
            shapes = AppShapes,
        ) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = colorScheme.background,
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    // Водяной знак (логотип) — в обеих темах, в тёмной заметнее.
                    Image(
                        painter = painterResource(R.drawable.ic_logo),
                        contentDescription = null,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(280.dp)
                            .alpha(if (useDark) 0.12f else 0.10f),
                    )
                    content()
                }
            }
        }
    }
}
