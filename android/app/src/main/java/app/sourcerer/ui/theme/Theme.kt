package app.sourcerer.ui.theme

import android.provider.Settings
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.sourcerer.R

private fun flex(weight: Int, style: FontStyle = FontStyle.Normal) = Font(
    R.font.roboto_flex,
    weight = FontWeight(weight),
    style = style,
    variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
)

private val RobotoFlex = FontFamily(
    flex(400), flex(500), flex(600), flex(700), flex(800), flex(900),
    flex(400, FontStyle.Italic), flex(700, FontStyle.Italic),
)

private val Light = lightColorScheme(
    primary = Color(0xFF6442D6), onPrimary = Color.White,
    primaryContainer = Color(0xFFE7DEFF), onPrimaryContainer = Color(0xFF21005D),
    secondary = Color(0xFF00696E), onSecondary = Color.White,
    secondaryContainer = Color(0xFFBDEBEE), onSecondaryContainer = Color(0xFF002022),
    tertiary = Color(0xFF8A5100), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFDDB8), onTertiaryContainer = Color(0xFF2C1700),
    error = Color(0xFFBA1A1A), onError = Color.White,
    errorContainer = Color(0xFFFFDAD6), onErrorContainer = Color(0xFF410002),
    background = Color(0xFFFDF8FF), onBackground = Color(0xFF1D1B24),
    surface = Color(0xFFFDF8FF), onSurface = Color(0xFF1D1B24),
    surfaceVariant = Color(0xFFE8E0F0), onSurfaceVariant = Color(0xFF49454F),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF7F2FA),
    surfaceContainer = Color(0xFFF1ECF6), surfaceContainerHigh = Color(0xFFEBE6F1),
    surfaceContainerHighest = Color(0xFFE5E0EB),
    outline = Color(0xFF7A7582), outlineVariant = Color(0xFFCBC4D2),
    inverseSurface = Color(0xFF322F38), inverseOnSurface = Color(0xFFF5EFF7),
    inversePrimary = Color(0xFFCFBDFF),
)

private val Dark = darkColorScheme(
    primary = Color(0xFFCFBDFF), onPrimary = Color(0xFF381E72),
    primaryContainer = Color(0xFF4F378B), onPrimaryContainer = Color(0xFFE7DEFF),
    secondary = Color(0xFF8CD4D8), onSecondary = Color(0xFF003739),
    secondaryContainer = Color(0xFF004F52), onSecondaryContainer = Color(0xFFBDEBEE),
    tertiary = Color(0xFFFFB868), onTertiary = Color(0xFF4A2800),
    tertiaryContainer = Color(0xFF6A3C00), onTertiaryContainer = Color(0xFFFFDDB8),
    error = Color(0xFFFFB4AB), onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A), onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF15121B), onBackground = Color(0xFFE7E0EC),
    surface = Color(0xFF15121B), onSurface = Color(0xFFE7E0EC),
    surfaceVariant = Color(0xFF49454F), onSurfaceVariant = Color(0xFFCBC4D2),
    surfaceContainerLowest = Color(0xFF100D16), surfaceContainerLow = Color(0xFF1D1A24),
    surfaceContainer = Color(0xFF221F2A), surfaceContainerHigh = Color(0xFF2C2933),
    surfaceContainerHighest = Color(0xFF37343E),
    outline = Color(0xFF948F9C), outlineVariant = Color(0xFF49454F),
    inverseSurface = Color(0xFFE7E0EC), inverseOnSurface = Color(0xFF322F38),
    inversePrimary = Color(0xFF6442D6),
)

val ExpressiveShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    largeIncreased = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(32.dp),
    extraLargeIncreased = RoundedCornerShape(40.dp),
    extraExtraLarge = RoundedCornerShape(48.dp),
)

@Composable
fun rememberReducedMotion(): Boolean {
    val resolver = LocalContext.current.contentResolver
    return remember(resolver) {
        Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SourcererTheme(dark: Boolean = isSystemInDarkTheme(), dynamic: Boolean = false, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val colors = if (dynamic) {
        if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else if (dark) Dark else Light
    MaterialExpressiveTheme(
        colorScheme = colors,
        motionScheme = MotionScheme.expressive(),
        typography = Typography(fontFamily = RobotoFlex),
        shapes = ExpressiveShapes,
        content = content,
    )
}