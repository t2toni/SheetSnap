package com.sheetsnap.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.sheetsnap.app.model.ThemeMode

val ExcelGreen = Color(0xFF107C41)
val ExcelGreenDark = Color(0xFF0B5A2F)
val ExcelGreenLight = Color(0xFF21A366)
val ExcelMintTint = Color(0xFFE8F5E9)
val ExcelMintDarkTint = Color(0xFF133322)
val UncertainAmber = Color(0xFFD97706)
val UncertainAmberLightBg = Color(0xFFFFF7ED)
val UncertainAmberDarkBg = Color(0xFF43280B)

private val LightColors = lightColorScheme(
    primary = ExcelGreen,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD1FAE5),
    onPrimaryContainer = Color(0xFF064E3B),
    secondary = Color(0xFF1D6F42),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE6F4EA),
    onSecondaryContainer = Color(0xFF0D3B22),
    tertiary = Color(0xFF0284C7),
    onTertiary = Color.White,
    background = Color(0xFFF7FAF8),
    onBackground = Color(0xFF111814),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF111814),
    surfaceVariant = Color(0xFFEDF3EF),
    onSurfaceVariant = Color(0xFF43534A),
    outline = Color(0xFFC5D2CA),
    error = Color(0xFFDC2626),
    onError = Color.White
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF34D399),
    onPrimary = Color(0xFF003822),
    primaryContainer = Color(0xFF0F5132),
    onPrimaryContainer = Color(0xFFD1FAE5),
    secondary = Color(0xFF6EE7B7),
    onSecondary = Color(0xFF052E1A),
    secondaryContainer = Color(0xFF163D2A),
    onSecondaryContainer = Color(0xFFD1FAE5),
    tertiary = Color(0xFF38BDF8),
    onTertiary = Color(0xFF003549),
    background = Color(0xFF0D1410),
    onBackground = Color(0xFFE5EFE9),
    surface = Color(0xFF141D18),
    onSurface = Color(0xFFE5EFE9),
    surfaceVariant = Color(0xFF1D2922),
    onSurfaceVariant = Color(0xFFB3C4BA),
    outline = Color(0xFF34473D),
    error = Color(0xFFF87171),
    onError = Color(0xFF450A0A)
)

private val SheetSnapTypography = Typography(
    headlineMedium = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp,
        lineHeight = 30.sp
    ),
    titleLarge = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    labelMedium = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp
    )
)

@Composable
fun SheetSnapTheme(
    themeMode: ThemeMode,
    content: @Composable () -> Unit
) {
    val darkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = SheetSnapTypography,
        content = content
    )
}
