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
    /** Gradient pair for hero cards, taken from the chosen accent. */
    val heroA: Color,
    val heroB: Color,
)

/** The accent colour choices (Settings → Appearance). 0 is the original indigo. */
class AccentStyle(val name: String, val lightAccent: Color, val lightSoft: Color, val darkAccent: Color, val darkSoft: Color,
                  val heroA: Color, val heroB: Color, val heroDark: Color) {
    companion object {
        val all = listOf(
            AccentStyle("Indigo", Color(0xFF4A5AF0), Color(0xFFEBEDFF), Color(0xFF8C98FF), Color(0xFF262B4D), Color(0xFF6C7BFF), Color(0xFF3F4FD8), Color(0xFF2B37A8)),
            AccentStyle("Ocean", Color(0xFF0B7A75), Color(0xFFDDF3F1), Color(0xFF4FD1C5), Color(0xFF123332), Color(0xFF2BB5A8), Color(0xFF0B7A75), Color(0xFF085A56)),
            AccentStyle("Violet", Color(0xFF6D4AE0), Color(0xFFEFE9FF), Color(0xFFB197FC), Color(0xFF2A2347), Color(0xFF8E6CF5), Color(0xFF5B3BC9), Color(0xFF402A94)),
            AccentStyle("Rose", Color(0xFFC72A63), Color(0xFFFFE6EF), Color(0xFFFF8FB3), Color(0xFF3D1F2D), Color(0xFFEE5A8D), Color(0xFFC72A63), Color(0xFF8F1C47)),
        )
        fun of(i: Int) = all.getOrElse(i) { all[1] }
    }
}

private fun lightSoft(st: Int): SoftColors { val p = AccentStyle.of(st); return SoftColors(
    // iOS "grouped" look: light grey canvas, white rounded groups, near-black text.
    background = Color(0xFFF2F2F7),
    card = Color(0xFFFFFFFF),
    cardMuted = Color(0xFFEBEBF0),
    textPrimary = Color(0xFF1C1C1E),
    textSecondary = Color(0xFF636366),
    hairline = Color(0xFFE5E5EA),
    shadow = Color.Black.copy(alpha = 0.07f),
    accent = p.lightAccent,
    accentSoft = p.lightSoft,
    success = Color(0xFF0A8F66),
    successSoft = Color(0xFFE3F8F1),
    warning = Color(0xFFB86E00),
    warningSoft = Color(0xFFFFF1D6),
    danger = Color(0xFFD63A57),
    dangerSoft = Color(0xFFFFE8EC),
    heroA = p.heroA, heroB = p.heroB,
) }

private fun darkSoft(st: Int): SoftColors { val p = AccentStyle.of(st); return SoftColors(
    background = Color(0xFF000000),
    card = Color(0xFF1C1C1E),
    cardMuted = Color(0xFF2C2C2E),
    textPrimary = Color(0xFFF5F5F7),
    textSecondary = Color(0xFF9A9AA1),
    hairline = Color(0xFF38383A),
    shadow = Color.Black.copy(alpha = 0.35f),
    accent = p.darkAccent,
    accentSoft = p.darkSoft,
    success = Color(0xFF3DD6A3),
    successSoft = Color(0xFF16332A),
    warning = Color(0xFFFFC14D),
    warningSoft = Color(0xFF3A2F16),
    danger = Color(0xFFFF7A93),
    dangerSoft = Color(0xFF3D1F27),
    heroA = p.heroB, heroB = p.heroDark,
) }

val LocalSoft = staticCompositionLocalOf { lightSoft(1) }

object Soft {
    val colors: SoftColors @Composable get() = LocalSoft.current
    val cardShape = RoundedCornerShape(26.dp)
    val tileShape = RoundedCornerShape(20.dp)
    /** Smallest comfortable touch target (dp). */
    val minTouch = 44.dp
    val pillShape = RoundedCornerShape(50)
}

/** Inter, bundled, so the app looks the same on every phone whatever the system font is. */
private val Inter = androidx.compose.ui.text.font.FontFamily(
    androidx.compose.ui.text.font.Font(com.attendance.tracker.R.font.inter_regular, FontWeight.Normal),
    androidx.compose.ui.text.font.Font(com.attendance.tracker.R.font.inter_medium, FontWeight.Medium),
    androidx.compose.ui.text.font.Font(com.attendance.tracker.R.font.inter_semibold, FontWeight.SemiBold),
    androidx.compose.ui.text.font.Font(com.attendance.tracker.R.font.inter_bold, FontWeight.Bold),
)

private val BaseTypography = Typography(
    displaySmall = TextStyle(fontSize = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp, lineHeight = 40.sp, fontFeatureSettings = "tnum"),
    headlineMedium = TextStyle(fontSize = 30.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.6).sp, lineHeight = 36.sp, fontFeatureSettings = "tnum"),
    headlineSmall = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp),
    titleLarge = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp),
    titleMedium = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold, lineHeight = 22.sp, fontFeatureSettings = "tnum"),
    titleSmall = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold, lineHeight = 20.sp, fontFeatureSettings = "tnum"),
    bodyLarge = TextStyle(fontSize = 17.sp, lineHeight = 23.sp),
    bodyMedium = TextStyle(fontSize = 15.sp, lineHeight = 21.sp),
    bodySmall = TextStyle(fontSize = 13.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.2.sp),
    labelMedium = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.3.sp),
    labelSmall = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.6.sp),
)

private val AppTypography = BaseTypography.let { t ->
    // Every digit has the same width, so ticking times and rolling figures do not wobble.
    fun TextStyle.f() = copy(fontFamily = Inter, fontFeatureSettings = "tnum")
    t.copy(displaySmall = t.displaySmall.f(), headlineMedium = t.headlineMedium.f(), headlineSmall = t.headlineSmall.f(),
        titleLarge = t.titleLarge.f(), titleMedium = t.titleMedium.f(), titleSmall = t.titleSmall.f(),
        bodyLarge = t.bodyLarge.f(), bodyMedium = t.bodyMedium.f(), bodySmall = t.bodySmall.f(),
        labelLarge = t.labelLarge.f(), labelMedium = t.labelMedium.f(), labelSmall = t.labelSmall.f(),
        displayLarge = t.displayLarge.f(), displayMedium = t.displayMedium.f(), headlineLarge = t.headlineLarge.f())
}

/** Theme choice: 0 follow phone, 1 light, 2 dark, 3 dark from 7 PM to 7 AM. */
object ThemeMode {
    var mode by androidx.compose.runtime.mutableIntStateOf(0)
    /** Index into [AccentStyle.all]; the new default is Ocean (1). */
    var accent by androidx.compose.runtime.mutableIntStateOf(1)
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
    // The status / navigation bar icons must contrast with the app's own theme, not the phone's.
    val view = androidx.compose.ui.platform.LocalView.current
    if (!view.isInEditMode) androidx.compose.runtime.SideEffect {
        val w = (view.context as? android.app.Activity)?.window
        if (w != null) {
            val ic = androidx.core.view.WindowCompat.getInsetsController(w, view)
            ic.isAppearanceLightStatusBars = !dark
            ic.isAppearanceLightNavigationBars = !dark
        }
    }
    val soft = if (dark) darkSoft(ThemeMode.accent) else lightSoft(ThemeMode.accent)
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
    // Honour the phone's text size, but cap it (1.5x) so cards and tiles keep their layout.
    val d = androidx.compose.ui.platform.LocalDensity.current
    val capped = androidx.compose.ui.unit.Density(d.density, d.fontScale.coerceIn(0.85f, 1.5f))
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
