package com.attendance.tracker.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Extra soft-UI colours not covered by Material's scheme. */
@Immutable
data class SoftColors(
    val background: Color,
    val card: Color,
    val cardMuted: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val hairline: Color,
    val shadow: Color,
    val accent: Color,
    val accentSoft: Color,
    val success: Color,
    val successSoft: Color,
    val warning: Color,
    val warningSoft: Color,
    val danger: Color,
    val dangerSoft: Color,
)

private val LightSoft = SoftColors(
    background = Color(0xFFF5F6FB),
    card = Color(0xFFFFFFFF),
    cardMuted = Color(0xFFF0F2F8),
    textPrimary = Color(0xFF1C2033),
    textSecondary = Color(0xFF5B627C),
    hairline = Color(0xFFE3E6F0),
    shadow = Color(0xFF3C4BB8).copy(alpha = 0.10f),
    accent = Color(0xFF4A5AF0),
    accentSoft = Color(0xFFEBEDFF),
    success = Color(0xFF0A8F66),
    successSoft = Color(0xFFE3F8F1),
    warning = Color(0xFFB86E00),
    warningSoft = Color(0xFFFFF1D6),
    danger = Color(0xFFD63A57),
    dangerSoft = Color(0xFFFFE8EC),
)

private val DarkSoft = SoftColors(
    background = Color(0xFF0E1016),
    card = Color(0xFF181B24),
    cardMuted = Color(0xFF20242F),
    textPrimary = Color(0xFFECEEF6),
    textSecondary = Color(0xFFA3AAC2),
    hairline = Color(0xFF262A36),
    shadow = Color.Black.copy(alpha = 0.35f),
    accent = Color(0xFF8C98FF),
    accentSoft = Color(0xFF262B4D),
    success = Color(0xFF3DD6A3),
    successSoft = Color(0xFF16332A),
    warning = Color(0xFFFFC14D),
    warningSoft = Color(0xFF3A2F16),
    danger = Color(0xFFFF7A93),
    dangerSoft = Color(0xFF3D1F27),
)

val LocalSoft = staticCompositionLocalOf { LightSoft }

object Soft {
    val colors: SoftColors @Composable get() = LocalSoft.current
    val cardShape = RoundedCornerShape(24.dp)
    val tileShape = RoundedCornerShape(18.dp)
    /** Smallest comfortable touch target (dp). */
    val minTouch = 44.dp
    val pillShape = RoundedCornerShape(50)
}

private val AppTypography = Typography(
    displaySmall = TextStyle(fontSize = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp, lineHeight = 40.sp, fontFeatureSettings = "tnum"),
    headlineMedium = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp, lineHeight = 32.sp, fontFeatureSettings = "tnum"),
    headlineSmall = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp),
    titleLarge = TextStyle(fontSize = 19.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold, lineHeight = 22.sp, fontFeatureSettings = "tnum"),
    titleSmall = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold, lineHeight = 20.sp, fontFeatureSettings = "tnum"),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontSize = 13.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.2.sp),
    labelMedium = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.3.sp),
    labelSmall = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.6.sp),
)

/** Theme choice: 0 follow phone, 1 light, 2 dark, 3 dark from 7 PM to 7 AM. */
object ThemeMode {
    var mode by androidx.compose.runtime.mutableIntStateOf(0)
}

@Composable
fun AttendanceTheme(content: @Composable () -> Unit) {
    val system = isSystemInDarkTheme()
    // Re-check the clock every minute for the evening schedule.
    val hour by androidx.compose.runtime.produceState(java.time.LocalTime.now().hour) {
        while (true) { kotlinx.coroutines.delay(60_000); value = java.time.LocalTime.now().hour }
    }
    val dark = when (ThemeMode.mode) {
        1 -> false
        2 -> true
        3 -> hour >= 19 || hour < 7
        else -> system
    }
    val soft = if (dark) DarkSoft else LightSoft
    val scheme = if (dark) darkColorScheme(
        primary = soft.accent, onPrimary = Color(0xFF0E1016),
        primaryContainer = soft.accentSoft, onPrimaryContainer = soft.textPrimary,
        background = soft.background, surface = soft.card, surfaceVariant = soft.cardMuted,
        onBackground = soft.textPrimary, onSurface = soft.textPrimary, onSurfaceVariant = soft.textSecondary,
        outline = soft.hairline, outlineVariant = soft.hairline, error = soft.danger,
        surfaceContainer = soft.card, surfaceContainerHigh = soft.card, surfaceContainerHighest = soft.cardMuted,
    ) else lightColorScheme(
        primary = soft.accent, onPrimary = Color.White,
        primaryContainer = soft.accentSoft, onPrimaryContainer = soft.textPrimary,
        background = soft.background, surface = soft.card, surfaceVariant = soft.cardMuted,
        onBackground = soft.textPrimary, onSurface = soft.textPrimary, onSurfaceVariant = soft.textSecondary,
        outline = soft.hairline, outlineVariant = soft.hairline, error = soft.danger,
        surfaceContainer = soft.card, surfaceContainerHigh = soft.card, surfaceContainerHighest = soft.cardMuted,
    )
    // Honour the phone's text size, but cap it so cards and tiles keep their layout.
    val d = androidx.compose.ui.platform.LocalDensity.current
    val capped = androidx.compose.ui.unit.Density(d.density, d.fontScale.coerceIn(0.85f, 1.3f))
    androidx.compose.runtime.CompositionLocalProvider(LocalSoft provides soft, androidx.compose.ui.platform.LocalDensity provides capped) {
        MaterialTheme(
            colorScheme = scheme,
            typography = AppTypography,
            shapes = Shapes(
                small = RoundedCornerShape(12.dp),
                medium = RoundedCornerShape(18.dp),
                large = RoundedCornerShape(24.dp),
                extraLarge = RoundedCornerShape(28.dp),
            ),
            content = content,
        )
    }
}

/** Named hues for things that keep one colour everywhere (instead of repeating the literal on every screen). */
object Hue {
    /** On duty / overtime / claims. */
    val Duty = Color(0xFF6A4FE8)
    /** Leave, holidays, day marks. */
    val Leave = Color(0xFF8E63E0)
    /** Permission time. */
    val Permission = Color(0xFF0E8C8C)
}
