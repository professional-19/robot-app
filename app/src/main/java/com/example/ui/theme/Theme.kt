package com.example.ui.theme

import android.app.Activity
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

private val DarkColorScheme = darkColorScheme(
  primary = EmberPrimaryDark,
  onPrimary = Color(0xFF2B0B00),
  primaryContainer = EmberContainerDark,
  onPrimaryContainer = Color(0xFFFFD6C4),
  secondary = MintSecondaryDark,
  onSecondary = Color(0xFF002617),
  secondaryContainer = MintContainerDark,
  onSecondaryContainer = Color(0xFFB8FFE4),
  tertiary = OrchidTertiaryDark,
  onTertiary = Color(0xFF22003D),
  tertiaryContainer = OrchidContainerDark,
  onTertiaryContainer = Color(0xFFF0DBFF),
  background = ObsidianBgDark,
  onBackground = TextPrimaryDark,
  surface = ObsidianSurfaceDark,
  onSurface = TextPrimaryDark,
  surfaceVariant = ObsidianSurfaceElevatedDark,
  onSurfaceVariant = TextSecondaryDark,
  outline = ObsidianCardBorderDark,
  outlineVariant = ObsidianCardBorderDark,
  error = CrimsonErrorDark,
  onError = Color(0xFF38000F),
  errorContainer = CrimsonContainerDark,
  onErrorContainer = Color(0xFFFFD6DE)
)

private val LightColorScheme = lightColorScheme(
  primary = TerracottaPrimaryLight,
  onPrimary = Color.White,
  primaryContainer = TerracottaContainerLight,
  onPrimaryContainer = Color(0xFF4A1500),
  secondary = TealSecondaryLight,
  onSecondary = Color.White,
  secondaryContainer = TealContainerLight,
  onSecondaryContainer = Color(0xFF042F2E),
  tertiary = VioletTertiaryLight,
  onTertiary = Color.White,
  tertiaryContainer = VioletContainerLight,
  onTertiaryContainer = Color(0xFF2E1065),
  background = AlabasterBgLight,
  onBackground = TextPrimaryLight,
  surface = AlabasterSurfaceLight,
  onSurface = TextPrimaryLight,
  surfaceVariant = AlabasterSurfaceVariantLight,
  onSurfaceVariant = TextSecondaryLight,
  outline = AlabasterCardBorderLight,
  outlineVariant = AlabasterCardBorderLight,
  error = CrimsonErrorLight,
  onError = Color.White,
  errorContainer = CrimsonContainerLight,
  onErrorContainer = Color(0xFF881337)
)

val AppShapes = Shapes(
  small = RoundedCornerShape(10.dp),
  medium = RoundedCornerShape(16.dp),
  large = RoundedCornerShape(22.dp),
  extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun BotFactoryTheme(
  darkTheme: Boolean = true,
  content: @Composable () -> Unit
) {
  val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
  val view = LocalView.current
  if (!view.isInEditMode) {
    SideEffect {
      val window = (view.context as? Activity)?.window
      if (window != null) {
        WindowCompat.getInsetsController(window, view).apply {
          isAppearanceLightStatusBars = !darkTheme
          isAppearanceLightNavigationBars = !darkTheme
        }
      }
    }
  }

  MaterialTheme(
    colorScheme = colorScheme,
    typography = Typography,
    shapes = AppShapes,
    content = content
  )
}
