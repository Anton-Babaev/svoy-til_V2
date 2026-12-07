package ru.svoytil.v2.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * Палитра-токены из 07-UI-UX-дизайн-система.md §1.2.
 * Единый primary #4355B9 (светлая), семантические токены статусов — success/warning/info.
 * Экраны ссылаются ТОЛЬКО на роли, не на HEX (урок v1: без Color.White на карточках).
 */

// ---------- Светлая тема ----------
object LightTokens {
    val Primary = Color(0xFF4355B9)
    val OnPrimary = Color(0xFFFFFFFF)
    val PrimaryContainer = Color(0xFFDEE0FF)
    val OnPrimaryContainer = Color(0xFF00105C)

    val Secondary = Color(0xFF5B5D72)
    val OnSecondary = Color(0xFFFFFFFF)
    val SecondaryContainer = Color(0xFFE0E1F9)
    val OnSecondaryContainer = Color(0xFF181A2C)

    val Tertiary = Color(0xFF745470)
    val OnTertiary = Color(0xFFFFFFFF)
    val TertiaryContainer = Color(0xFFFFD7F4)
    val OnTertiaryContainer = Color(0xFF2B1229)

    val Error = Color(0xFFBA1A1A)
    val OnError = Color(0xFFFFFFFF)
    val ErrorContainer = Color(0xFFFFDAD6)
    val OnErrorContainer = Color(0xFF410002)

    val Background = Color(0xFFFBF8FF)
    val OnBackground = Color(0xFF1B1B21)
    val Surface = Color(0xFFFBF8FF)
    val OnSurface = Color(0xFF1B1B21)
    val SurfaceVariant = Color(0xFFE3E1EC)
    val OnSurfaceVariant = Color(0xFF46464F)

    val SurfaceContainerLowest = Color(0xFFFFFFFF)
    val SurfaceContainerLow = Color(0xFFF5F2FA)
    val SurfaceContainer = Color(0xFFEFEDF4)
    val SurfaceContainerHigh = Color(0xFFE9E6EF)
    val SurfaceContainerHighest = Color(0xFFE3E1EC)

    val InverseSurface = Color(0xFF303036)
    val InverseOnSurface = Color(0xFFF2F0F7)
    val InversePrimary = Color(0xFFBBC3FF)

    val Outline = Color(0xFF767680)
    val OutlineVariant = Color(0xFFC6C5D0)
    val Scrim = Color(0xFF000000)

    // Семантические токены статусов
    val Success = Color(0xFF2E7D32)
    val Warning = Color(0xFF8A4B00)
    val Info = Color(0xFF0B57D0)
}

// ---------- Тёмная тема ----------
object DarkTokens {
    val Primary = Color(0xFFBBC3FF)
    val OnPrimary = Color(0xFF122368)
    val PrimaryContainer = Color(0xFF2B3B92)
    val OnPrimaryContainer = Color(0xFFDEE0FF)

    val Secondary = Color(0xFFC4C5DD)
    val OnSecondary = Color(0xFF2D2F42)
    val SecondaryContainer = Color(0xFF434559)
    val OnSecondaryContainer = Color(0xFFE0E1F9)

    val Tertiary = Color(0xFFE2BAD9)
    val OnTertiary = Color(0xFF422A3E)
    val TertiaryContainer = Color(0xFF5A4056)
    val OnTertiaryContainer = Color(0xFFFFD7F4)

    val Error = Color(0xFFFFB4AB)
    val OnError = Color(0xFF690005)
    val ErrorContainer = Color(0xFF93000A)
    val OnErrorContainer = Color(0xFFFFDAD6)

    val Background = Color(0xFF131318)
    val OnBackground = Color(0xFFE4E1E9)
    val Surface = Color(0xFF131318)
    val OnSurface = Color(0xFFE4E1E9)
    val SurfaceVariant = Color(0xFF46464F)
    val OnSurfaceVariant = Color(0xFFC6C5D0)

    val SurfaceContainerLowest = Color(0xFF0E0E13)
    val SurfaceContainerLow = Color(0xFF1B1B21)
    val SurfaceContainer = Color(0xFF1F1F25)
    val SurfaceContainerHigh = Color(0xFF292930)
    val SurfaceContainerHighest = Color(0xFF34343B)

    val InverseSurface = Color(0xFFE4E1E9)
    val InverseOnSurface = Color(0xFF303036)
    val InversePrimary = Color(0xFF4355B9)

    val Outline = Color(0xFF90909A)
    val OutlineVariant = Color(0xFF46464F)
    val Scrim = Color(0xFF000000)

    // Семантические токены статусов
    val Success = Color(0xFF81C784)
    val Warning = Color(0xFFFFB74D)
    val Info = Color(0xFFA8C7FA)
}
