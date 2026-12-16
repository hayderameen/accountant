package com.hayderameen.accountant.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** Same palette as the web app (Apple dark-mode system colors). */
object Palette {
    val ink = Color(0xFF000000)
    val raised = Color(0xFF1C1C1E)
    val soft = Color(0xFF2C2C2E)
    val paper = Color(0xFFFFFFFF)
    val paperMuted = Color(0x99EBEBF5)
    val mist = Color(0x4DEBEBF5)
    val blue = Color(0xFF0A84FF)
    val blueBright = Color(0xFF409CFF)
    val green = Color(0xFF30D158)
    val red = Color(0xFFFF453A)
    val cyan = Color(0xFF64D2FF)
    val orange = Color(0xFFFF9F0A)
    val rowFill = Color(0x0EFFFFFF)
    val rowBorder = Color(0x14FFFFFF)
}

/** Motion timings, matched to the my-pr app. */
object Motion {
    /** Screen-to-screen slide: long enough to read the motion, short enough to feel instant. */
    const val NAV_MS = 380
    /** Tab change when tapping the bottom bar (a swipe follows the finger instead). */
    const val PAGE_MS = 280
    val enterEasing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    /** Eases in gently, then settles; the slow first frames hide the new screen being built. */
    val navEasing = CubicBezierEasing(0.4f, 0f, 0.2f, 1f)
}

private val colors = darkColorScheme(
    primary = Palette.blue,
    onPrimary = Color.White,
    primaryContainer = Color(0x2E0A84FF),
    onPrimaryContainer = Palette.blueBright,
    secondary = Palette.cyan,
    background = Palette.ink,
    onBackground = Palette.paper,
    surface = Palette.ink,
    onSurface = Palette.paper,
    surfaceVariant = Palette.raised,
    onSurfaceVariant = Palette.paperMuted,
    surfaceContainer = Palette.raised,
    surfaceContainerHigh = Palette.soft,
    surfaceContainerLow = Palette.raised,
    outline = Color(0x33FFFFFF),
    outlineVariant = Color(0x1FFFFFFF),
    error = Palette.red,
)

private val typography = Typography(
    headlineMedium = TextStyle(fontSize = 28.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.6).sp),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 15.sp),
    bodyMedium = TextStyle(fontSize = 14.sp),
    bodySmall = TextStyle(fontSize = 12.5.sp),
    labelSmall = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.1.sp),
)

@Composable
fun AccountantTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = colors, typography = typography, content = content)
}
