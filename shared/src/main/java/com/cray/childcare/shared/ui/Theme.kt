package com.cray.childcare.shared.ui

import android.content.Context
import android.graphics.Typeface
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.core.content.res.ResourcesCompat
import com.cray.childcare.shared.R

/**
 * Bundled open-source Noto Sans Myanmar Unicode font family so Myanmar Unicode
 * (and other Unicode scripts via system fallback) renders cleanly on all devices,
 * including Honor/Xiaomi tablets with custom or Zawgyi system themes.
 */
val CRayUnicodeFontFamily = FontFamily(
    Font(R.font.noto_sans_myanmar_regular, FontWeight.Normal),
    Font(R.font.noto_sans_myanmar_regular, FontWeight.Medium),
    Font(R.font.noto_sans_myanmar_bold, FontWeight.SemiBold),
    Font(R.font.noto_sans_myanmar_bold, FontWeight.Bold)
)

object UnicodeFonts {
    @Volatile
    private var regularCache: Typeface? = null

    @Volatile
    private var boldCache: Typeface? = null

    fun regular(context: Context): Typeface {
        return regularCache ?: try {
            ResourcesCompat.getFont(context, R.font.noto_sans_myanmar_regular) ?: Typeface.DEFAULT
        } catch (_: Exception) {
            Typeface.DEFAULT
        }.also { regularCache = it }
    }

    fun bold(context: Context): Typeface {
        return boldCache ?: try {
            ResourcesCompat.getFont(context, R.font.noto_sans_myanmar_bold) ?: Typeface.DEFAULT_BOLD
        } catch (_: Exception) {
            Typeface.DEFAULT_BOLD
        }.also { boldCache = it }
    }
}

private val DefaultTypography = Typography()

private val CRayTypography = Typography(
    displayLarge = DefaultTypography.displayLarge.copy(fontFamily = CRayUnicodeFontFamily),
    displayMedium = DefaultTypography.displayMedium.copy(fontFamily = CRayUnicodeFontFamily),
    displaySmall = DefaultTypography.displaySmall.copy(fontFamily = CRayUnicodeFontFamily),
    headlineLarge = DefaultTypography.headlineLarge.copy(fontFamily = CRayUnicodeFontFamily),
    headlineMedium = DefaultTypography.headlineMedium.copy(fontFamily = CRayUnicodeFontFamily),
    headlineSmall = DefaultTypography.headlineSmall.copy(fontFamily = CRayUnicodeFontFamily),
    titleLarge = DefaultTypography.titleLarge.copy(fontFamily = CRayUnicodeFontFamily),
    titleMedium = DefaultTypography.titleMedium.copy(fontFamily = CRayUnicodeFontFamily),
    titleSmall = DefaultTypography.titleSmall.copy(fontFamily = CRayUnicodeFontFamily),
    bodyLarge = DefaultTypography.bodyLarge.copy(fontFamily = CRayUnicodeFontFamily),
    bodyMedium = DefaultTypography.bodyMedium.copy(fontFamily = CRayUnicodeFontFamily),
    bodySmall = DefaultTypography.bodySmall.copy(fontFamily = CRayUnicodeFontFamily),
    labelLarge = DefaultTypography.labelLarge.copy(fontFamily = CRayUnicodeFontFamily),
    labelMedium = DefaultTypography.labelMedium.copy(fontFamily = CRayUnicodeFontFamily),
    labelSmall = DefaultTypography.labelSmall.copy(fontFamily = CRayUnicodeFontFamily)
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF5B4FE8),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE5E2FF),
    secondary = Color(0xFFFF7043),
    onSecondary = Color.White,
    tertiary = Color(0xFF00A896),
    background = Color(0xFFF7F8FC),
    surface = Color.White,
    error = Color(0xFFD32F2F)
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFBDB6FF),
    onPrimary = Color(0xFF1F166E),
    secondary = Color(0xFFFFAB91),
    tertiary = Color(0xFF4DD0E1),
    background = Color(0xFF12131A),
    surface = Color(0xFF1B1D27)
)

@Composable
fun CRayTheme(
    darkTheme: Boolean = false,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = CRayTypography,
        content = content
    )
}
