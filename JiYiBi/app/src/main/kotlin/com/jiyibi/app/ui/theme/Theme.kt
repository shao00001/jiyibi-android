package com.jiyibi.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DeepSeekColors = lightColorScheme(
  primary = Ds.primary,
  onPrimary = Color.White,
  primaryContainer = Ds.primaryTint,
  onPrimaryContainer = Ds.headlineNavy,
  secondary = Ds.headlineNavy,
  onSecondary = Color.White,
  background = Ds.canvas,
  onBackground = Ds.ink,
  surface = Ds.surface,
  onSurface = Ds.ink,
  surfaceVariant = Ds.glass,
  onSurfaceVariant = Ds.inkMuted,
  outline = Ds.hairline,
  outlineVariant = Ds.pillBorder,
)

@Composable
fun JiYiBiTheme(content: @Composable () -> Unit) {
  // DESIGN.md light canvas only; the sky gradient is painted by the UI itself.
  MaterialTheme(colorScheme = DeepSeekColors, content = content)
}
