package ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.platform.Font

// Purpose: Applies Material theme colors and JetBrains Mono typography for casmon.

private val casmonColorScheme = lightColorScheme(
    primary = CasmonColors.accent,
    onPrimary = CasmonColors.bg,
    secondary = CasmonColors.light,
    onSecondary = CasmonColors.text,
    background = CasmonColors.bg,
    onBackground = CasmonColors.text,
    surface = CasmonColors.panel,
    onSurface = CasmonColors.text,
    outline = CasmonColors.border
)

private val mono = FontFamily(Font("fonts/JetBrainsMono.ttf"))

private val casmonTypography = Typography(
    bodyLarge = Typography().bodyLarge.copy(fontFamily = mono),
    bodyMedium = Typography().bodyMedium.copy(fontFamily = mono),
    bodySmall = Typography().bodySmall.copy(fontFamily = mono),
    titleLarge = Typography().titleLarge.copy(fontFamily = mono),
    titleMedium = Typography().titleMedium.copy(fontFamily = mono),
    titleSmall = Typography().titleSmall.copy(fontFamily = mono),
    labelLarge = Typography().labelLarge.copy(fontFamily = mono),
    labelMedium = Typography().labelMedium.copy(fontFamily = mono),
    labelSmall = Typography().labelSmall.copy(fontFamily = mono),
)

@Composable
fun CasmonTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = casmonColorScheme,
        typography = casmonTypography,
        content = content
    )
}
