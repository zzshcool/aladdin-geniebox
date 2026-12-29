package com.aladdin.geniebox.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import com.aladdin.geniebox.domain.model.PlatformType

// 簡約主機暗色基準（中性深炭，無藍紫冷調）
val ConsoleCharcoal = Color(0xFF1B1C20)
val ConsoleRailDark = Color(0xFF141518)
val ConsoleSurfaceDark = Color(0xFF25272C)
val ConsoleSurfaceVariantDark = Color(0xFF31343C)
val ConsoleAccentDark = Color(0xFF00C9B7)
val ConsoleOnAccentDark = Color(0xFF0A1918)
val ConsoleTextDark = Color(0xFFF3F4F6)
val ConsoleTextMutedDark = Color(0xFF9EA4B0)
val ConsoleOutlineDark = Color(0xFF3C404A)

// 簡約主機亮色基準（清爽霧灰紙感）
val ConsolePaper = Color(0xFFECEEF1)
val ConsoleRailLight = Color(0xFFE2E5EA)
val ConsoleSurfaceLight = Color(0xFFFFFFFF)
val ConsoleSurfaceVariantLight = Color(0xFFDFE3E9)
val ConsoleAccentLight = Color(0xFF007367)
val ConsoleTextLight = Color(0xFF1A1C20)
val ConsoleTextMutedLight = Color(0xFF5D6370)
val ConsoleOutlineLight = Color(0xFFCFD4DC)

val BgDark: Color
    @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.background
val RailBg: Color
    @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.surfaceContainerLow
val CardDark: Color
    @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.surface
val CardDarkFocused: Color
    @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.surfaceVariant
val AladdinGold: Color
    @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.primary
val AladdinGoldLight: Color
    @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.primary
val TextPrimary: Color
    @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.onSurface
val TextSecondary: Color
    @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.onSurfaceVariant
val TextTertiary: Color
    @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f)
val DividerDark: Color
    @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.outline

val AccentRed: Color
    @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.error
val AccentGreen: Color
    @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.tertiary
val AccentBlue = Color(0xFF3B82C4)

// 主機硬體識別色（實色、低霓虹感）
fun platformBrandColor(platform: PlatformType): Color = when (platform) {
    PlatformType.NES -> Color(0xFFD13B3B)
    PlatformType.GB -> Color(0xFF558B43)
    PlatformType.GBA -> Color(0xFF5852A2)
    PlatformType.SFC -> Color(0xFF6B52A8)
    PlatformType.PS1 -> Color(0xFF476F95)
    PlatformType.PSP -> Color(0xFF2B7DA8)
}

fun platformShortCode(platform: PlatformType): String = when (platform) {
    PlatformType.NES -> "NES"
    PlatformType.GB -> "GB"
    PlatformType.GBA -> "GBA"
    PlatformType.SFC -> "SFC"
    PlatformType.PS1 -> "PS1"
    PlatformType.PSP -> "PSP"
}
