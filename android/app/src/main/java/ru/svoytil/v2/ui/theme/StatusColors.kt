package ru.svoytil.v2.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Семантические токены статусов (07 §1.2) — расширяют стандартный Material3 ColorScheme,
 * т.к. в M3 нет ролей success/warning/info.
 */
@Immutable
data class StatusColors(
    val success: Color,
    val successContainer: Color,
    val warning: Color,
    val warningContainer: Color,
    val info: Color,
    val infoContainer: Color,
)

val LightStatusColors = StatusColors(
    success = LightTokens.Success,
    successContainer = Color(0xFFE6F4E6),
    warning = LightTokens.Warning,
    warningContainer = Color(0xFFFFEEDB),
    info = LightTokens.Info,
    infoContainer = Color(0xFFD8E7FF),
)

val DarkStatusColors = StatusColors(
    success = DarkTokens.Success,
    successContainer = Color(0xFF1E3A22),
    warning = DarkTokens.Warning,
    warningContainer = Color(0xFF4A2F0A),
    info = DarkTokens.Info,
    infoContainer = Color(0xFF1B3B63),
)

/** Локальная точка доступа к статусным токенам текущей темы. */
val LocalStatusColors = staticCompositionLocalOf { LightStatusColors }
