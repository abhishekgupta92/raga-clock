package org.navgurukul.ragaclock.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * The palette follows the hour, exactly as the web app's does: each prahar has
 * an accent and an ambient glow, and the whole surface shifts through dawn,
 * midday, dusk and night.
 */
val PraharAccents = listOf(
    Color(0xFFFF9A6B), // 0 Early Morning
    Color(0xFFFFC24B), // 1 Morning
    Color(0xFF57C7FF), // 2 Late Morning
    Color(0xFF4FD1C5), // 3 Afternoon
    Color(0xFFFF7241), // 4 Dusk
    Color(0xFFB58CFF), // 5 Evening
    Color(0xFF6F8CFF), // 6 Night
    Color(0xFF8A7DFF), // 7 Late Night
)

val PraharGlows = listOf(
    Color(0xFF2A1E22), Color(0xFF2E2716), Color(0xFF16232E), Color(0xFF14261F),
    Color(0xFF2E1C16), Color(0xFF211A2E), Color(0xFF161C2E), Color(0xFF16162A),
)

val Bg = Color(0xFF0D0D10)
val Panel = Color(0xFF17171C)
val Panel2 = Color(0xFF1F1F26)
val TextPrimary = Color(0xFFF2EFE9)
val TextMuted = Color(0xFFA6A3AB)
val BorderColor = Color(0xFF2A2A33)

fun accentFor(prahar: Int): Color =
    PraharAccents.getOrElse(prahar) { PraharAccents[5] }

fun glowFor(prahar: Int): Color =
    PraharGlows.getOrElse(prahar) { PraharGlows[5] }

private val AppTypography = Typography(
    headlineLarge = TextStyle(fontSize = 30.sp, fontWeight = FontWeight.Bold, lineHeight = 36.sp),
    headlineSmall = TextStyle(fontSize = 21.sp, fontWeight = FontWeight.Bold, lineHeight = 27.sp),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontSize = 13.5.sp, lineHeight = 20.sp),
    labelLarge = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
    labelSmall = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.8.sp),
)

@Composable
fun RagaClockTheme(
    prahar: Int = 5,
    content: @Composable () -> Unit,
) {
    val accent = accentFor(prahar)
    // Always dark: this is a night-and-dawn app and a light scheme would fight
    // the artwork. isSystemInDarkTheme is read so the choice is explicit.
    @Suppress("UNUSED_VARIABLE")
    val systemDark = isSystemInDarkTheme()

    val scheme = remember(accent) {
        darkColorScheme(
            primary = accent,
            onPrimary = Color(0xFF1A0D06),
            secondary = accent,
            background = Bg,
            onBackground = TextPrimary,
            surface = Panel,
            onSurface = TextPrimary,
            surfaceVariant = Panel2,
            onSurfaceVariant = TextMuted,
            outline = BorderColor,
        )
    }

    MaterialTheme(colorScheme = scheme, typography = AppTypography, content = content)
}
