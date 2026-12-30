package com.marcusrosado.uchi.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.LocalActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.marcusrosado.uchi.R

/**
 * Google Sans Flex at one setting of its axes. [round] goes from 0 to 100, [width] from 25 to
 * 151, [size] is the optical size the letters are drawn for.
 */
fun flexFont(
    round: Float = 100f,
    width: Float = 100f,
    size: Float = 18f,
    slant: Float = 0f,
    weights: List<Int> = listOf(400, 500, 600, 700, 800),
): FontFamily = FontFamily(
    weights.map { weight ->
        Font(
            resId = R.font.google_sans_flex,
            weight = FontWeight(weight),
            variationSettings = FontVariation.Settings(
                FontVariation.Setting("wght", weight.toFloat()),
                FontVariation.Setting("wdth", width),
                FontVariation.Setting("ROND", round),
                FontVariation.Setting("opsz", size),
                FontVariation.Setting("slnt", slant),
            ),
        )
    },
)

private val DisplayFont = flexFont(round = 100f, size = 57f)
private val HeadlineFont = flexFont(round = 100f, size = 28f)
private val LabelFont = flexFont(round = 100f, size = 14f)
private val BodyFont = flexFont(round = 0f, size = 14f)

private val UchiType: Typography = Typography().let { t ->
    fun TextStyle.display(w: Int = 400) = copy(fontFamily = DisplayFont, fontWeight = FontWeight(w))
    fun TextStyle.headline(w: Int = 500) = copy(fontFamily = HeadlineFont, fontWeight = FontWeight(w))
    fun TextStyle.label(w: Int = 500) = copy(fontFamily = LabelFont, fontWeight = FontWeight(w))
    fun TextStyle.body(w: Int = 400) = copy(fontFamily = BodyFont, fontWeight = FontWeight(w))
    Typography(
        displayLarge = t.displayLarge.display(),
        displayMedium = t.displayMedium.display(),
        displaySmall = t.displaySmall.display(),
        headlineLarge = t.headlineLarge.headline(400),
        headlineMedium = t.headlineMedium.headline(400),
        headlineSmall = t.headlineSmall.headline(400),
        titleLarge = t.titleLarge.headline(400),
        titleMedium = t.titleMedium.label(),
        titleSmall = t.titleSmall.label(),
        bodyLarge = t.bodyLarge.body(),
        bodyMedium = t.bodyMedium.body(),
        bodySmall = t.bodySmall.body(),
        labelLarge = t.labelLarge.label(),
        labelMedium = t.labelMedium.label(),
        labelSmall = t.labelSmall.label(),
        displayLargeEmphasized = t.displayLargeEmphasized.display(700),
        displayMediumEmphasized = t.displayMediumEmphasized.display(700),
        displaySmallEmphasized = t.displaySmallEmphasized.display(700),
        headlineLargeEmphasized = t.headlineLargeEmphasized.headline(700),
        headlineMediumEmphasized = t.headlineMediumEmphasized.headline(700),
        headlineSmallEmphasized = t.headlineSmallEmphasized.headline(700),
        titleLargeEmphasized = t.titleLargeEmphasized.headline(600),
        titleMediumEmphasized = t.titleMediumEmphasized.label(700),
        titleSmallEmphasized = t.titleSmallEmphasized.label(700),
        bodyLargeEmphasized = t.bodyLargeEmphasized.body(500),
        bodyMediumEmphasized = t.bodyMediumEmphasized.body(500),
        bodySmallEmphasized = t.bodySmallEmphasized.body(500),
        labelLargeEmphasized = t.labelLargeEmphasized.label(700),
        labelMediumEmphasized = t.labelMediumEmphasized.label(700),
        labelSmallEmphasized = t.labelSmallEmphasized.label(700),
    )
}

/** The big line at the top of home: wide, heavy and round. */
val LoudType = TextStyle(
    fontFamily = flexFont(round = 100f, width = 118f, size = 57f, weights = listOf(850)), fontWeight = FontWeight(850), fontSize = 48.sp, lineHeight = 50.sp, letterSpacing = (-1).sp,
)

/** Ink on paper under a blue sky. What is pressed is ink. The colour comes from the sky and the apps. */
private val Light = lightColorScheme(
    primary = Color(0xFF0D0E11), onPrimary = Color(0xFFFFFFFF), primaryContainer = Color(0xFF9BDBFF), onPrimaryContainer = Color(0xFF0D0E11),
    secondary = Color(0xFF1F5E8C), onSecondary = Color(0xFFFFFFFF), secondaryContainer = Color(0xFFCDE8FB), onSecondaryContainer = Color(0xFF0C2C44),
    background = Color(0xFFE9F3FA), onBackground = Color(0xFF0D0E11), surface = Color(0xFFFBFDFF), onSurface = Color(0xFF0D0E11),
    surfaceVariant = Color(0xFFDCE8F1), onSurfaceVariant = Color(0xFF3E4C57), outline = Color(0xFF6E7E8A), outlineVariant = Color(0xFFBFCDD8),
    surfaceContainerLowest = Color(0xFFFFFFFF), surfaceContainerLow = Color(0xFFF2F8FC), surfaceContainer = Color(0xFFE9F3FA),
    surfaceContainerHigh = Color(0xFFE0ECF5), surfaceContainerHighest = Color(0xFFD7E5F0), error = Color(0xFFB3261E),
)
private val Dark = darkColorScheme(
    primary = Color(0xFF7CCBFF), onPrimary = Color(0xFF0D0E11), primaryContainer = Color(0xFF17496E), onPrimaryContainer = Color(0xFFD3ECFF),
    secondary = Color(0xFFA5CBE6), onSecondary = Color(0xFF0D2233), secondaryContainer = Color(0xFF223B50), onSecondaryContainer = Color(0xFFD0E7F8),
    background = Color(0xFF0A1220), onBackground = Color(0xFFEDF4FA), surface = Color(0xFF142033), onSurface = Color(0xFFF1F6FB),
    surfaceVariant = Color(0xFF22324A), onSurfaceVariant = Color(0xFFB4C4D4), outline = Color(0xFF7F90A2), outlineVariant = Color(0xFF34465C),
    surfaceContainerLowest = Color(0xFF070D18), surfaceContainerLow = Color(0xFF0E1828), surfaceContainer = Color(0xFF0A1220),
    surfaceContainerHigh = Color(0xFF1A283D), surfaceContainerHighest = Color(0xFF223249), error = Color(0xFFFFB4AB),
)

/** What the app is drawn on. Rows are plain surface on top of it. */
val ColorScheme.page: Color get() = surfaceContainer

@Composable
fun UchiTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val activity = LocalActivity.current as? ComponentActivity
    val scheme = if (dark) Dark else Light
    // Again after every fold: the new screen comes up with the icons the system would pick.
    LaunchedEffect(dark, activity, LocalConfiguration.current) {
        val bars = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT) { dark }
        activity?.enableEdgeToEdge(bars, bars)
    }
    MaterialExpressiveTheme(colorScheme = scheme, motionScheme = MotionScheme.expressive(), typography = UchiType, content = content)
}
