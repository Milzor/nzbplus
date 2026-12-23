package nl.milzor.nzbplus.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

private val DarkColors =
  darkColorScheme(
    primary = Amber,
    onPrimary = Color(0xFF1C1300),
    primaryContainer = AmberContainer,
    onPrimaryContainer = OnAmberContainer,
    inversePrimary = AmberDark,
    secondary = SteelBlue,
    onSecondary = Color(0xFF00213F),
    secondaryContainer = SteelBlueContainer,
    onSecondaryContainer = Color(0xFFD5E3FF),
    tertiary = Color(0xFF5DD39E),
    onTertiary = Color(0xFF00391F),
    tertiaryContainer = Color(0xFF0F4D33),
    onTertiaryContainer = Color(0xFFB4F1CF),
    background = Navy,
    onBackground = White,
    surface = Navy,
    onSurface = White,
    surfaceVariant = NavyRaised3,
    onSurfaceVariant = Mist,
    surfaceTint = Amber,
    inverseSurface = Color(0xFFE6ECF5),
    inverseOnSurface = Navy,
    error = Color(0xFFFF8A80),
    onError = Color(0xFF450006),
    errorContainer = Color(0xFF5C1118),
    onErrorContainer = Color(0xFFFFDAD6),
    outline = Slate,
    outlineVariant = SlateDark,
    scrim = Color.Black,
    surfaceBright = NavyRaised4,
    surfaceDim = NavyDeep,
    surfaceContainerLowest = NavyDeep,
    surfaceContainerLow = NavyRaised1,
    surfaceContainer = NavyRaised2,
    surfaceContainerHigh = NavyRaised3,
    surfaceContainerHighest = NavyRaised4,
  )

private val LightColors =
  lightColorScheme(
    primary = Color(0xFF7A5300),
    onPrimary = White,
    primaryContainer = Color(0xFFFFDDA0),
    onPrimaryContainer = Color(0xFF271900),
    secondary = Navy,
    onSecondary = White,
    secondaryContainer = Color(0xFFD5E3FF),
    onSecondaryContainer = Navy,
    tertiary = Color(0xFF1B7F4F),
    background = Color(0xFFF5F7FB),
    onBackground = Navy,
    surface = Color(0xFFF5F7FB),
    onSurface = Navy,
    surfaceVariant = Color(0xFFDCE3EE),
    onSurfaceVariant = Color(0xFF3D4B60),
    outline = Color(0xFF6C7A90),
    outlineVariant = Color(0xFFC3CCDA),
    surfaceContainerLowest = White,
    surfaceContainerLow = Color(0xFFEFF2F8),
    surfaceContainer = Color(0xFFE8EDF5),
    surfaceContainerHigh = Color(0xFFE1E7F0),
    surfaceContainerHighest = Color(0xFFDAE1EC),
  )

private val LocalStatusColors = staticCompositionLocalOf { DarkStatusColors }

/** NZB+ theme. Dark (navy) by default, independent of the system setting. */
@Composable
fun NzbTheme(darkTheme: Boolean = true, content: @Composable () -> Unit) {
  CompositionLocalProvider(LocalStatusColors provides if (darkTheme) DarkStatusColors else LightStatusColors) {
    MaterialTheme(
      colorScheme = if (darkTheme) DarkColors else LightColors,
      typography = Typography,
      content = content,
    )
  }
}

object NzbTheme {
  val statusColors: NzbStatusColors
    @Composable @ReadOnlyComposable get() = LocalStatusColors.current
}
