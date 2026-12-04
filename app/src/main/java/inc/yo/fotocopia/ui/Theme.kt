package inc.yo.fotocopia.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** Paleta mínima: tinta sobre papel, un solo acento para lo que se está tocando. */
object Palette {
    val Ink = Color(0xFF111111)
    val Paper = Color(0xFFF7F7F5)
    val Card = Color(0xFFFFFFFF)
    val Line = Color(0xFFE3E3DF)
    val Muted = Color(0xFF75756F)
    val Chip = Color(0xFFECECE8)
    val Darkroom = Color(0xFF161616)
    val Accent = Color(0xFF2F6BFF)
}

@Composable
fun FotocopiaTheme(content: @Composable () -> Unit) {
    val colors = lightColorScheme(
        primary = Palette.Ink,
        onPrimary = Color.White,
        primaryContainer = Palette.Chip,
        onPrimaryContainer = Palette.Ink,
        secondaryContainer = Palette.Ink,
        onSecondaryContainer = Color.White,
        background = Palette.Paper,
        onBackground = Palette.Ink,
        surface = Palette.Paper,
        onSurface = Palette.Ink,
        surfaceVariant = Palette.Chip,
        onSurfaceVariant = Palette.Muted,
        surfaceContainerLowest = Palette.Card,
        surfaceContainerLow = Palette.Card,
        surfaceContainer = Palette.Card,
        surfaceContainerHigh = Palette.Card,
        surfaceContainerHighest = Palette.Chip,
        outline = Palette.Line,
        outlineVariant = Palette.Line,
    )
    MaterialTheme(colorScheme = colors, content = content)
}
