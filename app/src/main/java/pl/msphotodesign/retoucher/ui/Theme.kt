package pl.msphotodesign.retoucher.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object Palette {
    val Obsidian = Color(0xFF121214)
    val Card = Color(0xFF1A1A1E)
    val CardHigh = Color(0xFF232328)
    val Gold = Color(0xFFD4AF37)
    val Text = Color(0xFFF5F5F7)
    val TextDim = Color(0xFF9A9AA3)
    val Outline = Color(0xFF3A3A42)
}

private val Scheme = darkColorScheme(
    primary = Palette.Gold,
    onPrimary = Palette.Obsidian,
    secondary = Palette.Gold,
    onSecondary = Palette.Obsidian,
    background = Palette.Obsidian,
    onBackground = Palette.Text,
    surface = Palette.Card,
    onSurface = Palette.Text,
    surfaceVariant = Palette.CardHigh,
    onSurfaceVariant = Palette.TextDim,
    surfaceContainer = Palette.Card,
    surfaceContainerHigh = Palette.CardHigh,
    outline = Palette.Outline,
    outlineVariant = Palette.Outline
)

@Composable
fun RetouchTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Scheme, content = content)
}
