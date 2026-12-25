package com.replyai.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.replyai.R

/** Tokens de color de la maqueta ReplyAI (azul claro primario, verde éxito, naranja para CTAs). */
@Immutable
data class ReplyColors(
    val primary: Color,
    val primaryStrong: Color,
    val primarySoft: Color,
    val sky: Color,
    val green: Color,
    val greenSoft: Color,
    val greenText: Color,
    val orange: Color,
    val orangeSoft: Color,
    val orangeText: Color,
    val blueSoft: Color,
    val blueText: Color,
    val background: Color,
    val surface: Color,
    val surfaceAlt: Color,
    val border: Color,
    val text: Color,
    val textMuted: Color,
    val onAccent: Color,
    val danger: Color,
    val dangerSoft: Color,
    val heroStart: Color,
    val heroEnd: Color,
    val heroText: Color,
    val shadow: Color,
    val isDark: Boolean
)

val LightReplyColors = ReplyColors(
    primary = Color(0xFF29B6F6), primaryStrong = Color(0xFF0277BD), primarySoft = Color(0xFFE1F5FE), sky = Color(0xFF81D4FA),
    green = Color(0xFF2ECC71), greenSoft = Color(0xFFDFF7E8), greenText = Color(0xFF0B6B3A),
    orange = Color(0xFFFB923C), orangeSoft = Color(0xFFFFEBD6), orangeText = Color(0xFF9A4A06),
    blueSoft = Color(0xFFE1F5FE), blueText = Color(0xFF0277BD),
    background = Color(0xFFF5FAFF), surface = Color(0xFFFFFFFF), surfaceAlt = Color(0xFFF0F7FC), border = Color(0xFFCFE8F7),
    text = Color(0xFF0F1B2D), textMuted = Color(0xFF4A5B73), onAccent = Color(0xFF0F1B2D),
    danger = Color(0xFFB42318), dangerSoft = Color(0xFFFDE7E5),
    heroStart = Color(0xFF29B6F6), heroEnd = Color(0xFFB3E5FC), heroText = Color(0xFF0F3A57),
    shadow = Color(0x1F0F1B2D), isDark = false
)

val DarkReplyColors = ReplyColors(
    primary = Color(0xFF4FC3F7), primaryStrong = Color(0xFF81D4FA), primarySoft = Color(0xFF12324A), sky = Color(0xFF4FC3F7),
    green = Color(0xFF34D399), greenSoft = Color(0xFF0F3B2A), greenText = Color(0xFF6EE7B7),
    orange = Color(0xFFFB923C), orangeSoft = Color(0xFF3F2614), orangeText = Color(0xFFFDBA74),
    blueSoft = Color(0xFF12324A), blueText = Color(0xFF81D4FA),
    background = Color(0xFF0B1220), surface = Color(0xFF131C2E), surfaceAlt = Color(0xFF1A2538), border = Color(0xFF26354D),
    text = Color(0xFFEAF2FB), textMuted = Color(0xFF9FB0C7), onAccent = Color(0xFF0F1B2D),
    danger = Color(0xFFF97066), dangerSoft = Color(0xFF3A1714),
    heroStart = Color(0xFF0E4D75), heroEnd = Color(0xFF1B6FA0), heroText = Color(0xFFD6EEFF),
    shadow = Color(0x66000000), isDark = true
)

val LocalReplyColors = staticCompositionLocalOf { LightReplyColors }

object RA {
    val c: ReplyColors @Composable get() = LocalReplyColors.current
}

@OptIn(ExperimentalTextApi::class)
private fun jakarta(weight: Int) = Font(
    R.font.plus_jakarta_sans,
    FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight))
)

@OptIn(ExperimentalTextApi::class)
val Jakarta = FontFamily(jakarta(400), jakarta(500), jakarta(600), jakarta(700), jakarta(800))

private val base = TextStyle(fontFamily = Jakarta)

val ReplyTypography = Typography(
    displaySmall = base.copy(fontWeight = FontWeight.ExtraBold, fontSize = 30.sp, lineHeight = 36.sp),
    headlineMedium = base.copy(fontWeight = FontWeight.ExtraBold, fontSize = 26.sp, lineHeight = 30.sp),
    headlineSmall = base.copy(fontWeight = FontWeight.ExtraBold, fontSize = 24.sp, lineHeight = 28.sp),
    titleLarge = base.copy(fontWeight = FontWeight.ExtraBold, fontSize = 20.sp, lineHeight = 26.sp),
    titleMedium = base.copy(fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, lineHeight = 20.sp),
    titleSmall = base.copy(fontWeight = FontWeight.ExtraBold, fontSize = 14.sp, lineHeight = 18.sp),
    bodyLarge = base.copy(fontWeight = FontWeight.Medium, fontSize = 15.sp, lineHeight = 22.sp),
    bodyMedium = base.copy(fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = base.copy(fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = base.copy(fontWeight = FontWeight.ExtraBold, fontSize = 15.sp),
    labelMedium = base.copy(fontWeight = FontWeight.Bold, fontSize = 12.sp),
    labelSmall = base.copy(fontWeight = FontWeight.Bold, fontSize = 11.sp)
)

@Composable
fun ReplyAITheme(themeMode: String = "system", content: @Composable () -> Unit) {
    val dark = when (themeMode) {
        "dark" -> true
        "light" -> false
        else -> isSystemInDarkTheme()
    }
    val rc = if (dark) DarkReplyColors else LightReplyColors
    val scheme = if (dark) darkColorScheme(
        primary = rc.primary, onPrimary = rc.onAccent, secondary = rc.green, tertiary = rc.orange,
        background = rc.background, onBackground = rc.text, surface = rc.surface, onSurface = rc.text,
        surfaceVariant = rc.surfaceAlt, onSurfaceVariant = rc.textMuted, outline = rc.border, error = rc.danger
    ) else lightColorScheme(
        primary = rc.primary, onPrimary = rc.onAccent, secondary = rc.green, tertiary = rc.orange,
        background = rc.background, onBackground = rc.text, surface = rc.surface, onSurface = rc.text,
        surfaceVariant = rc.surfaceAlt, onSurfaceVariant = rc.textMuted, outline = rc.border, error = rc.danger
    )
    CompositionLocalProvider(LocalReplyColors provides rc) {
        MaterialTheme(colorScheme = scheme, typography = ReplyTypography, content = content)
    }
}
