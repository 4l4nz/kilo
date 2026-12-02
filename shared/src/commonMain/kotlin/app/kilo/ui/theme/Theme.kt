package app.kilo.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.kilo.resources.Res
import app.kilo.resources.space_grotesk_bold
import app.kilo.resources.space_grotesk_medium
import org.jetbrains.compose.resources.Font

/** Tokens from the "Ink & Lime" UI canvas. */
@Immutable
data class KiloColors(
    val background: Color,
    val surface: Color,
    val surfaceMuted: Color,
    val hero: Color,
    val heroRaised: Color,
    val heroTrack: Color,
    val onHero: Color,
    val onHeroMuted: Color,
    val ink: Color,
    val inkMuted: Color,
    val navInactive: Color,
    val line: Color,
    val border: Color,
    val lime: Color,
    val limeSoft: Color,
    val onLime: Color,
    val primaryButton: Color,
    val onPrimaryButton: Color,
    val protein: Color,
    val carbs: Color,
    val fat: Color,
    val bmr: Color,
    val burn: Color,
    val burnStrong: Color,
    val water: Color,
    val positive: Color,
    val warningBg: Color,
    val warningText: Color,
    val danger: Color,
    val isDark: Boolean,
)

val LightKiloColors = KiloColors(
    background = Color(0xFFF3F4EF),
    surface = Color(0xFFFFFFFF),
    surfaceMuted = Color(0xFFF3F4EF),
    hero = Color(0xFF15171B),
    heroRaised = Color(0xFF212328),
    heroTrack = Color(0xFF2A2D33),
    onHero = Color(0xFFF3F4EF),
    onHeroMuted = Color(0xFFA4A8AE),
    ink = Color(0xFF14161A),
    inkMuted = Color(0xFF5C6169),
    navInactive = Color(0xFF6B7078),
    line = Color(0xFFEEEFEA),
    border = Color(0xFFD5D7D0),
    lime = Color(0xFFC6F432),
    limeSoft = Color(0xFFE3F5A8),
    onLime = Color(0xFF14161A),
    primaryButton = Color(0xFF14161A),
    onPrimaryButton = Color(0xFFFFFFFF),
    protein = Color(0xFF4D7CFE),
    carbs = Color(0xFFFFB21E),
    fat = Color(0xFFF2557F),
    bmr = Color(0xFFD9DBD3),
    burn = Color(0xFFFF8A3D),
    burnStrong = Color(0xFFFF5C39),
    water = Color(0xFF19A7CE),
    positive = Color(0xFF0B7A55),
    warningBg = Color(0xFFFFF0C7),
    warningText = Color(0xFF7A4F00),
    danger = Color(0xFFC2341F),
    isDark = false,
)

val DarkKiloColors = KiloColors(
    background = Color(0xFF0E0F12),
    surface = Color(0xFF1A1C20),
    surfaceMuted = Color(0xFF24272C),
    hero = Color(0xFF22252B),
    heroRaised = Color(0xFF2C3036),
    heroTrack = Color(0xFF363A41),
    onHero = Color(0xFFF3F4EF),
    onHeroMuted = Color(0xFFA4A8AE),
    ink = Color(0xFFF3F4EF),
    inkMuted = Color(0xFFA4A8AE),
    navInactive = Color(0xFF8C9097),
    line = Color(0xFF2A2D33),
    border = Color(0xFF3A3E45),
    lime = Color(0xFFC6F432),
    limeSoft = Color(0xFF3B4A10),
    onLime = Color(0xFF14161A),
    primaryButton = Color(0xFFF3F4EF),
    onPrimaryButton = Color(0xFF14161A),
    protein = Color(0xFF6E95FF),
    carbs = Color(0xFFFFB21E),
    fat = Color(0xFFF2557F),
    bmr = Color(0xFFD9DBD3),
    burn = Color(0xFFFF8A3D),
    burnStrong = Color(0xFFFF5C39),
    water = Color(0xFF19A7CE),
    positive = Color(0xFF4FD39A),
    warningBg = Color(0xFF3A2E0A),
    warningText = Color(0xFFFFD27A),
    danger = Color(0xFFFF6B57),
    isDark = true,
)

val LocalKiloColors = staticCompositionLocalOf { LightKiloColors }
val LocalNumFont = staticCompositionLocalOf<FontFamily> { FontFamily.Default }

object KiloTheme {
    val colors: KiloColors
        @Composable get() = LocalKiloColors.current
    val numFont: FontFamily
        @Composable get() = LocalNumFont.current
}

object KiloType {
    val display = TextStyle(fontSize = 28.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp)
    val title = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold)
    val section = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.Bold)
    val cardTitle = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Bold)
    val body = TextStyle(fontSize = 15.sp)
    val bodyMedium = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Medium)
    val label = TextStyle(fontSize = 13.sp)
    val caption = TextStyle(fontSize = 12.sp)
    val nav = TextStyle(fontSize = 11.sp)
}

@Composable
fun numStyle(size: TextUnit, weight: FontWeight = FontWeight.SemiBold): TextStyle = TextStyle(
    fontFamily = KiloTheme.numFont,
    fontSize = size,
    fontWeight = weight,
    letterSpacing = (-0.02).em,
    fontFeatureSettings = "tnum",
)

@Composable
fun KiloTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val colors = if (dark) DarkKiloColors else LightKiloColors
    val numFont = FontFamily(
        Font(Res.font.space_grotesk_medium, FontWeight.Medium),
        Font(Res.font.space_grotesk_bold, FontWeight.Bold),
    )
    val scheme = if (dark) {
        darkColorScheme(
            primary = colors.lime,
            onPrimary = colors.onLime,
            background = colors.background,
            onBackground = colors.ink,
            surface = colors.surface,
            onSurface = colors.ink,
            error = colors.danger,
            surfaceVariant = colors.surfaceMuted,
            onSurfaceVariant = colors.inkMuted,
            surfaceContainerLowest = colors.surface,
            surfaceContainerLow = colors.surface,
            surfaceContainer = colors.surface,
            surfaceContainerHigh = colors.surface,
            surfaceContainerHighest = colors.surfaceMuted,
            primaryContainer = colors.lime,
            onPrimaryContainer = colors.onLime,
            secondaryContainer = colors.surfaceMuted,
            onSecondaryContainer = colors.ink,
            tertiaryContainer = colors.lime,
            onTertiaryContainer = colors.onLime,
            outline = colors.border,
            outlineVariant = colors.border,
        )
    } else {
        lightColorScheme(
            primary = colors.ink,
            onPrimary = colors.surface,
            background = colors.background,
            onBackground = colors.ink,
            surface = colors.surface,
            onSurface = colors.ink,
            error = colors.danger,
            surfaceVariant = colors.surfaceMuted,
            onSurfaceVariant = colors.inkMuted,
            surfaceContainerLowest = colors.surface,
            surfaceContainerLow = colors.surface,
            surfaceContainer = colors.surface,
            surfaceContainerHigh = colors.surface,
            surfaceContainerHighest = colors.surfaceMuted,
            primaryContainer = colors.lime,
            onPrimaryContainer = colors.onLime,
            secondaryContainer = colors.surfaceMuted,
            onSecondaryContainer = colors.ink,
            tertiaryContainer = colors.lime,
            onTertiaryContainer = colors.onLime,
            outline = colors.border,
            outlineVariant = colors.border,
        )
    }
    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(
            LocalKiloColors provides colors,
            LocalNumFont provides numFont,
            LocalContentColor provides colors.ink,
            // Press feedback for every clickable instead of Material's square ripple.
            androidx.compose.foundation.LocalIndication provides PressIndication(if (dark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.06f)),
            content = content,
        )
    }
}
