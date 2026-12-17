package com.example.ui.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

object AnoteColors {
    var isDark by mutableStateOf(false)
        internal set

    val Amber: Color
        get() = if (isDark) Color(0xFFF5B82E) else Color(0xFFE49F13)

    val AmberDark: Color
        get() = if (isDark) Color(0xFFF59E0B) else Color(0xFFD97706)

    val AmberLight: Color
        get() = if (isDark) Color(0xFF423212) else Color(0xFFFEF3C7)

    val BgGrouped: Color
        get() = if (isDark) Color(0xFF0E0E12) else Color(0xFFE3E5EC)

    val BgCard: Color
        get() = if (isDark) Color(0xFF1C1C1E) else Color(0xFFFFFFFF)

    val BgSearch: Color
        get() = if (isDark) Color(0xFF2C2C2E) else Color(0xFFD7DAE3)

    val BgToolbar: Color
        get() = if (isDark) Color(0xFF161618) else Color(0xFFEEEFF4)

    val BgAccessory: Color
        get() = if (isDark) Color(0xFF2C2C2E) else Color(0xFFD4D7DE)

    val TextPrimary: Color
        get() = if (isDark) Color(0xFFF2F2F7) else Color(0xFF000000)

    val TextSecondary: Color
        get() = if (isDark) Color(0xFFA1A1AA) else Color(0xFF76767D)

    val TextTertiary: Color
        get() = if (isDark) Color(0xFF7C7C84) else Color(0xFF8C8E98)

    val Divider: Color
        get() = if (isDark) Color(0xFF3E3E46) else Color(0xFFC2C5CE)

    val BgSelection: Color
        get() = if (isDark) Color(0xFF2B2412) else Color(0xFFFFFBF0)

    val BgFolderActiveCustom: Color
        get() = if (isDark) Color(0xFF16261D) else Color(0xFFF3F8F5)

    val OrangePin = Color(0xFFFF9500)

    val RedDelete: Color
        get() = if (isDark) Color(0xFFFF453A) else Color(0xFFFF3B30)

    val BrandGreen: Color
        get() = if (isDark) Color(0xFF4E9F6E) else Color(0xFF1E3A2B)

    val BrandTagline: Color
        get() = if (isDark) Color(0xFFC49A7E) else Color(0xFF8A6248)

    val FolderSystemGold = Color(0xFFFFD13B)
    val FolderSystemGoldBack = Color(0xFFE59D00)
    val FolderSystemGoldHighlight = Color(0xFFFFE57F)
    val FolderSystemCardBg = Color(0xFFFFFDF5)
    val FolderSystemCardBorder = Color(0xFFEAD9A4)
}

private val LightColorScheme = lightColorScheme(
    primary = Color(0xFFD97706),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFEF3C7),
    onPrimaryContainer = Color(0xFF000000),
    secondary = Color(0xFFE49F13),
    onSecondary = Color.White,
    background = Color(0xFFE3E5EC),
    onBackground = Color(0xFF000000),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF000000),
    surfaceVariant = Color(0xFFE3E5EC),
    onSurfaceVariant = Color(0xFF76767D),
    outline = Color(0xFFC2C5CE),
    error = Color(0xFFFF3B30),
    onError = Color.White
)

private val DarkColorScheme = darkColorScheme(
    primary = Color(0xFFF59E0B),
    onPrimary = Color.Black,
    primaryContainer = Color(0xFF423212),
    onPrimaryContainer = Color(0xFFF2F2F7),
    secondary = Color(0xFFF5B82E),
    onSecondary = Color.Black,
    background = Color(0xFF0E0E12),
    onBackground = Color(0xFFF2F2F7),
    surface = Color(0xFF1C1C1E),
    onSurface = Color(0xFFF2F2F7),
    surfaceVariant = Color(0xFF2C2C2E),
    onSurfaceVariant = Color(0xFFA1A1AA),
    outline = Color(0xFF3E3E46),
    error = Color(0xFFFF453A),
    onError = Color.White
)

private val AnoteTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 34.sp,
        lineHeight = 40.sp,
        letterSpacing = (-0.4).sp
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 22.sp,
        lineHeight = 28.sp
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 20.sp,
        lineHeight = 25.sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 17.sp,
        lineHeight = 22.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 17.sp,
        lineHeight = 24.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 20.sp
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 18.sp
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 16.sp
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp
    )
)

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
fun AnoteVoceTheme(
    darkTheme: Boolean = false,
    content: @Composable () -> Unit
) {
    if (AnoteColors.isDark != darkTheme) {
        AnoteColors.isDark = darkTheme
    }
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val activity = view.context.findActivity() ?: return@SideEffect
            val window = activity.window ?: return@SideEffect
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !darkTheme
            controller.isAppearanceLightNavigationBars = !darkTheme
        }
    }

    MaterialTheme(
        colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme,
        typography = AnoteTypography,
        content = content
    )
}
