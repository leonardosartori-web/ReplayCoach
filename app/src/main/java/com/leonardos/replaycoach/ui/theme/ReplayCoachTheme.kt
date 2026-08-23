package com.leonardos.replaycoach.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.googlefonts.Font
import androidx.compose.ui.text.googlefonts.GoogleFont
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.leonardos.replaycoach.R

@Immutable
data class ReplayCoachBrand(
    val name: String,
    val accent: Color,
    val accentSubtle: Color,
    val onAccent: Color,
    val background: Color,
    val surface: Color,
    val elevatedSurface: Color,
    val outline: Color,
    val text: Color,
    val mutedText: Color,
    val success: Color,
    val warning: Color,
    val danger: Color,
    val videoScrim: Color,
)

object ReplayCoachBrands {
    val IgniteLight = ReplayCoachBrand(
        name           = "IgniteLight",
        accent         = Color(0xFFFACC15),
        accentSubtle   = Color(0x26FACC15),
        onAccent       = Color(0xFF000000),
        background     = Color(0xFFF9FAFB),
        surface        = Color(0xFFFFFFFF),
        elevatedSurface = Color(0xFFF3F4F6),
        outline        = Color(0xFFE5E7EB),
        text           = Color(0xFF111827),
        mutedText      = Color(0xFF6B7280),
        success        = Color(0xFF10B981),
        warning        = Color(0xFFFF2A2A),
        danger         = Color(0xFFEF4444),
        videoScrim     = Color.Transparent,
    )
    val IgniteDark = ReplayCoachBrand(
        name           = "IgniteDark",
        accent         = Color(0xFFFACC15),
        accentSubtle   = Color(0x26FACC15),
        onAccent       = Color(0xFF000000),
        background     = Color(0xFF09090B),
        surface        = Color(0xF018181B),
        elevatedSurface = Color(0xFF27272A),
        outline        = Color(0xFF3F3F46),
        text           = Color(0xFFFAFAFA),
        mutedText      = Color(0xFFA1A1AA),
        success        = Color(0xFF22C55E),
        warning        = Color(0xFFFF2A2A),
        danger         = Color(0xFFEF4444),
        videoScrim     = Color.Transparent,
    )
}

@Immutable
data class ReplayCoachSpacing(
    val xs: Dp = 4.dp,
    val sm: Dp = 8.dp,
    val md: Dp = 12.dp,
    val lg: Dp = 16.dp,
    val xl: Dp = 24.dp,
    val xxl: Dp = 32.dp,
)

val provider = GoogleFont.Provider(
    providerAuthority = "com.google.android.gms.fonts",
    providerPackage = "com.google.android.gms",
    certificates = R.array.com_google_android_gms_fonts_certs
)

private val AppFontFamily = FontFamily(
    Font(googleFont = GoogleFont("Inter"), fontProvider = provider, weight = FontWeight.Normal),
    Font(googleFont = GoogleFont("Inter"), fontProvider = provider, weight = FontWeight.Medium),
    Font(googleFont = GoogleFont("Inter"), fontProvider = provider, weight = FontWeight.SemiBold),
    Font(googleFont = GoogleFont("Inter"), fontProvider = provider, weight = FontWeight.Bold),
)

private val LocalReplayCoachBrand = staticCompositionLocalOf { ReplayCoachBrands.IgniteLight }
private val LocalReplayCoachSpacing = staticCompositionLocalOf { ReplayCoachSpacing() }

object ReplayCoachTheme {
    val brand: ReplayCoachBrand
        @Composable
        @ReadOnlyComposable
        get() = LocalReplayCoachBrand.current

    val spacing: ReplayCoachSpacing
        @Composable
        @ReadOnlyComposable
        get() = LocalReplayCoachSpacing.current
}

private val AppTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = AppFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 36.sp,
        lineHeight = 40.sp,
        letterSpacing = (-1).sp,
        fontFeatureSettings = "tnum",
    ),
    titleLarge = TextStyle(
        fontFamily = AppFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp,
        lineHeight = 28.sp,
        letterSpacing = (-0.5).sp,
    ),
    titleMedium = TextStyle(
        fontFamily = AppFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 21.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = AppFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = AppFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 17.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = AppFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        letterSpacing = 0.5.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = AppFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 11.sp,
        letterSpacing = 1.sp,
    ),
)

private val AppShapes = Shapes(
    small  = RoundedCornerShape(4.dp),
    medium = RoundedCornerShape(8.dp),
    large  = RoundedCornerShape(12.dp),
)

@Composable
fun ReplayCoachTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val brand = if (darkTheme) ReplayCoachBrands.IgniteDark else ReplayCoachBrands.IgniteLight
    val darkColors = darkColorScheme(
        primary          = brand.accent,
        onPrimary        = brand.onAccent,
        secondary        = brand.warning,
        onSecondary      = brand.surface,
        background       = brand.background,
        onBackground     = brand.text,
        surface          = brand.surface,
        onSurface        = brand.text,
        surfaceVariant   = brand.elevatedSurface,
        onSurfaceVariant = brand.mutedText,
        outline          = brand.outline,
        error            = brand.danger,
    )
    val lightColors = lightColorScheme(
        primary          = brand.accent,
        onPrimary        = brand.onAccent,
        secondary        = brand.warning,
        onSecondary      = brand.surface,
        background       = brand.background,
        onBackground     = brand.text,
        surface          = brand.surface,
        onSurface        = brand.text,
        surfaceVariant   = brand.elevatedSurface,
        onSurfaceVariant = brand.mutedText,
        outline          = brand.outline,
        error            = brand.danger,
    )

    androidx.compose.runtime.CompositionLocalProvider(
        LocalReplayCoachBrand provides brand,
        LocalReplayCoachSpacing provides ReplayCoachSpacing(),
    ) {
        MaterialTheme(
            colorScheme = if (darkTheme) darkColors else lightColors,
            typography  = AppTypography,
            shapes      = AppShapes,
            content     = content,
        )
    }
}
