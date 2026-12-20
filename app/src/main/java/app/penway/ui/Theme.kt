package app.penway.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Vermilion = Color(0xFFFF5A36)
val Ink = Color(0xFF15151A)
val Paper = Color(0xFFF6F3EE)
val Graphite = Color(0xFF1C1C22)

private val LightColors = lightColorScheme(
    primary = Vermilion,
    onPrimary = Color.White,
    secondary = Ink,
    onSecondary = Color.White,
    background = Paper,
    onBackground = Ink,
    surface = Color.White,
    onSurface = Ink,
    surfaceVariant = Color(0xFFECE7E0),
    onSurfaceVariant = Color(0xFF55524D),
    outline = Color(0xFFD5CFC6),
)

private val DarkColors = darkColorScheme(
    primary = Vermilion,
    onPrimary = Color.White,
    secondary = Paper,
    onSecondary = Ink,
    background = Color(0xFF0F0F13),
    onBackground = Paper,
    surface = Graphite,
    onSurface = Paper,
    surfaceVariant = Color(0xFF26262D),
    onSurfaceVariant = Color(0xFFB9B4AC),
    outline = Color(0xFF3A3A42),
)

@Composable
fun PenwayTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (dark) DarkColors else LightColors, content = content)
}
