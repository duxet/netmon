package io.github.duxet.netmon.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import io.github.duxet.netmon.data.settings.ThemeMode

/** The colors of charts and networks, the web UI's --chart-* and --network-* in index.css. */
@Immutable
data class NetmonColors(
    val download: Color,
    val upload: Color,
    val good: Color,
    val warning: Color,
    val critical: Color,
    val networks: Map<String, Color>,
) {
    fun network(name: String?): Color = networks[name] ?: networks.getValue("blue")
}

private val LightNetmonColors = NetmonColors(
    download = Color(0xFF2A78D6),
    upload = Color(0xFFEB6834),
    good = Color(0xFF1BAF7A),
    warning = Color(0xFFEDA100),
    critical = Color(0xFFE34948),
    networks = mapOf(
        "blue" to Color(0xFF2A78D6),
        "orange" to Color(0xFFEB6834),
        "aqua" to Color(0xFF1BAF7A),
        "yellow" to Color(0xFFEDA100),
        "magenta" to Color(0xFFE87BA4),
        "green" to Color(0xFF008300),
        "violet" to Color(0xFF6250D6),
        "red" to Color(0xFFE34948),
    ),
)

private val DarkNetmonColors = NetmonColors(
    download = Color(0xFF3987E5),
    upload = Color(0xFFD95926),
    good = Color(0xFF199E70),
    warning = Color(0xFFC98500),
    critical = Color(0xFFE66767),
    networks = mapOf(
        "blue" to Color(0xFF3987E5),
        "orange" to Color(0xFFD95926),
        "aqua" to Color(0xFF199E70),
        "yellow" to Color(0xFFC98500),
        "magenta" to Color(0xFFD55181),
        "green" to Color(0xFF0CA30C),
        "violet" to Color(0xFF9085E9),
        "red" to Color(0xFFE66767),
    ),
)

// The web UI is neutral, near black on white; the app keeps that, with the
// download blue as its accent.
private val LightScheme = lightColorScheme(
    primary = Color(0xFF1F5FAE),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD6E4F8),
    onPrimaryContainer = Color(0xFF0B2A52),
    secondary = Color(0xFF525C69),
    secondaryContainer = Color(0xFFE3E7ED),
    onSecondaryContainer = Color(0xFF171C22),
    tertiary = Color(0xFFB44A1E),
    tertiaryContainer = Color(0xFFFFDBCC),
    background = Color(0xFFFFFFFF),
    onBackground = Color(0xFF171717),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF171717),
    surfaceVariant = Color(0xFFF2F3F5),
    onSurfaceVariant = Color(0xFF5C6066),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF8F8F9),
    surfaceContainer = Color(0xFFF3F3F5),
    surfaceContainerHigh = Color(0xFFEDEDEF),
    surfaceContainerHighest = Color(0xFFE7E7EA),
    outline = Color(0xFFC4C7CC),
    outlineVariant = Color(0xFFE5E5E5),
    error = Color(0xFFC62828),
    errorContainer = Color(0xFFFDE2E1),
    onErrorContainer = Color(0xFF5F1412),
)

private val DarkScheme = darkColorScheme(
    primary = Color(0xFF9DC3F5),
    onPrimary = Color(0xFF0B2A52),
    primaryContainer = Color(0xFF1F4777),
    onPrimaryContainer = Color(0xFFD6E4F8),
    secondary = Color(0xFFBCC4CF),
    secondaryContainer = Color(0xFF353B43),
    onSecondaryContainer = Color(0xFFE3E7ED),
    tertiary = Color(0xFFFFB596),
    tertiaryContainer = Color(0xFF7A2F0F),
    background = Color(0xFF0A0A0A),
    onBackground = Color(0xFFFAFAFA),
    surface = Color(0xFF0A0A0A),
    onSurface = Color(0xFFFAFAFA),
    surfaceVariant = Color(0xFF1F1F22),
    onSurfaceVariant = Color(0xFFA6A9AF),
    surfaceContainerLowest = Color(0xFF060606),
    surfaceContainerLow = Color(0xFF121213),
    surfaceContainer = Color(0xFF171718),
    surfaceContainerHigh = Color(0xFF1F1F21),
    surfaceContainerHighest = Color(0xFF29292B),
    outline = Color(0xFF4A4C50),
    outlineVariant = Color(0xFF2A2A2C),
    error = Color(0xFFF28B82),
    errorContainer = Color(0xFF5F1412),
    onErrorContainer = Color(0xFFFDE2E1),
)

val LocalNetmonColors = staticCompositionLocalOf { LightNetmonColors }

object Netmon {
    val colors: NetmonColors
        @Composable get() = LocalNetmonColors.current
}

@Composable
fun NetmonTheme(theme: ThemeMode = ThemeMode.System, dynamicColor: Boolean = false, content: @Composable () -> Unit) {
    val dark = when (theme) {
        ThemeMode.System -> isSystemInDarkTheme()
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }
    val context = LocalContext.current
    val scheme: ColorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> DarkScheme
        else -> LightScheme
    }
    CompositionLocalProvider(LocalNetmonColors provides if (dark) DarkNetmonColors else LightNetmonColors) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
